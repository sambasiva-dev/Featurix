package io.featurix.featureflag.service;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import io.featurix.common.Identifiers;
import io.featurix.common.Timestamps;
import io.featurix.core.exception.PreconditionFailedException;
import io.featurix.core.featureflag.ConcurrentFeatureFlagUpdateException;
import io.featurix.core.featureflag.DuplicateFeatureFlagNameException;
import io.featurix.core.featureflag.FeatureFlag;
import io.featurix.core.featureflag.FeatureFlagEnvironmentChangeException;
import io.featurix.core.featureflag.FeatureFlagNameClashException;
import io.featurix.core.featureflag.FeatureFlagNotFoundException;
import io.featurix.core.featureflag.FeatureFlagSharingException;
import io.featurix.core.featureflag.FeatureFlagValidationException;
import io.featurix.core.featureflag.FieldViolation;
import io.featurix.core.featureflag.UnknownFeatureFlagEnvironmentException;
import io.featurix.core.featureflag.UnknownFeatureFlagWorkspaceException;
import io.featurix.core.featureflag.UnknownWorkspaceNameException;
import io.featurix.core.workspace.WorkspaceRules;
import io.featurix.featureflag.dto.FeatureFlagRequest;
import io.featurix.environment.entity.EnvironmentEntity;
import io.featurix.environment.repository.EnvironmentRepository;
import io.featurix.featureflag.repository.FeatureFlagEntity;
import io.featurix.featureflag.repository.FeatureFlagEnvironmentForeignKey;
import io.featurix.featureflag.repository.FeatureFlagRepository;
import io.featurix.featureflag.repository.FeatureFlagRow;
import io.featurix.featureflag.repository.FeatureFlagShareWriter;
import io.featurix.featureflag.repository.FlagUsage;
import io.featurix.featureflag.repository.VisibleFlag;
import io.featurix.http.IfMatchHeader;
import io.featurix.workspace.entity.WorkspaceEntity;
import io.featurix.workspace.repository.WorkspaceRepository;
import io.r2dbc.postgresql.codec.Json;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;
import tools.jackson.databind.JsonNode;

/**
 * Orchestrates feature flag use cases. A write locks the workspace rows whose view it changes, in ascending identifier
 * order, before it checks the workspaces, the sharing rules and the visible-name rule; the flag and its shares are then
 * written in one transaction.
 *
 * <p>Within one workspace's view each stored name appears once. The owned-name key is the database backstop; the
 * shared-in clash is checked here, under the locks.
 */
@Service
public final class FeatureFlagService {

    /** Resource label used in precondition errors; it names no other resource. */
    private static final String RESOURCE = "feature flag";

    private static final int MAX_UPDATE_RETRIES = 10;

    private final FeatureFlagRepository featureFlags;
    private final WorkspaceRepository workspaces;
    private final EnvironmentRepository environments;
    private final FeatureFlagShareWriter shareWriter;
    private final TransactionalOperator transactionalOperator;
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param featureFlags reactive feature flag repository
     * @param workspaces reactive workspace repository, used to lock and look up workspaces
     * @param environments reactive environment repository, used to lock the environment of a new flag
     * @param shareWriter writer for the share rows of one flag
     * @param transactionalOperator transaction boundary for writes
     * @param clock clock used for create and update timestamps
     */
    public FeatureFlagService(FeatureFlagRepository featureFlags, WorkspaceRepository workspaces,
            EnvironmentRepository environments, FeatureFlagShareWriter shareWriter, TransactionalOperator transactionalOperator, Clock clock) {
        this.featureFlags = featureFlags;
        this.workspaces = workspaces;
        this.environments = environments;
        this.shareWriter = shareWriter;
        this.transactionalOperator = transactionalOperator;
        this.clock = clock;
    }

    /**
     * Creates a feature flag at version one with status {@code false} unless the body sets it. Every check runs after
     * the owner and the shares are locked, in this order: unknown workspace (400), unknown environment (400), sharing
     * rules (400), visible-name clash (409).
     *
     * @param body the parsed JSON request body
     * @return the stored feature flag
     */
    public Mono<StoredFeatureFlag> create(JsonNode body) {
        return Mono.defer(() -> {
            FeatureFlag flag = FeatureFlagRequest.parse(body).flag();
            List<UUID> targets = targetsOf(flag);
            UUID id = Identifiers.newId();
            Instant now = Timestamps.nowMicros(clock);
            return transactionalOperator.transactional(
                    lockAndCheckWorkspaces(flag)
                            .then(Mono.defer(() -> lockEnvironment(flag.environmentId())))
                            .flatMap(environment -> Mono.fromRunnable(() -> checkSharingRules(flag))
                                    .then(Mono.defer(() -> checkVisibleName(flag.name(), null,
                                            flag.environmentId(), targets)))
                                    .then(Mono.defer(() -> persistNew(id, flag, environment.name(), now)))));
        });
    }

    /**
     * Retrieves one feature flag with its shares, as flat rows for the mapper.
     *
     * @param id feature flag identifier
     * @return the flat rows of the flag, one per share or one with empty share columns
     */
    public Mono<List<FeatureFlagRow>> get(UUID id) {
        return Mono.defer(() -> findRows(id));
    }

    /**
     * Lists the feature flags a workspace sees, owned or shared in, ordered by name. Without a filter the workspace is
     * Global; with one it is found by name ignoring letter case.
     *
     * @param workspaceName workspace name filter, or {@code null} for Global
     * @return the flat rows of every visible flag, grouped by the mapper
     */
    public Mono<List<FeatureFlagRow>> list(@Nullable String workspaceName) {
        return resolveWorkspace(workspaceName)
                .flatMapMany(featureFlags::findFlagsUsingWorkspace)
                .collectList();
    }

    /**
     * Names the feature flags that use a workspace: the flags it owns and the flags shared into it, each qualified by the
     * name of its environment, such as {@code PAYMENTS-API (Dev)}, ordered by name. A
     * workspace's deletion asks this before it is refused, so the workspace feature never reads flag storage itself.
     *
     * @param workspaceId workspace identifier
     * @return flag names, empty when no flag owns or is shared into the workspace
     */
    public Mono<List<String>> namesUsingWorkspace(UUID workspaceId) {
        return featureFlags.findUsageOfWorkspace(workspaceId).map(FeatureFlagService::qualified).collectList();
    }

    /**
     * Names the feature flags that live in an environment, each qualified by the workspace that owns it, such as
     * {@code PAYMENTS-API (Payments team)}, ordered by name. An environment's deletion asks this before it is refused,
     * so the environment feature never reads flag storage itself.
     *
     * @param environmentId environment identifier
     * @return qualified flag names, empty when no flag lives in the environment
     */
    public Mono<List<String>> namesUsingEnvironment(UUID environmentId) {
        return featureFlags.findUsageOfEnvironment(environmentId).map(FeatureFlagService::qualified).collectList();
    }

    private static String qualified(FlagUsage usage) {
        return usage.name() + " (" + usage.qualifier() + ")";
    }

    /**
     * Replaces a feature flag's fields. Without {@code If-Match} a concurrent change makes the update re-read and try
     * again, each attempt in its own transaction, up to a fixed number of retries. An omitted {@code status} keeps the
     * stored status.
     *
     * @param id feature flag identifier
     * @param body the parsed JSON request body
     * @param ifMatch optional exact quoted-decimal {@code If-Match} header
     * @return the updated feature flag with its new version
     */
    public Mono<StoredFeatureFlag> update(UUID id, JsonNode body, @Nullable String ifMatch) {
        return Mono.defer(() -> {
            FeatureFlagRequest request = FeatureFlagRequest.parse(body);
            Long expectedVersion = IfMatchHeader.parseVersion(ifMatch, () -> new PreconditionFailedException(RESOURCE));
            Mono<StoredFeatureFlag> attempt = Mono.defer(() -> transactionalOperator.transactional(
                    attemptUpdate(id, request, expectedVersion)));
            if (expectedVersion == null) {
                return attempt.retryWhen(Retry.max(MAX_UPDATE_RETRIES)
                        .filter(OptimisticLockingFailureException.class::isInstance)
                        .onRetryExhaustedThrow((spec, signal) ->
                                new ConcurrentFeatureFlagUpdateException(id, signal.failure())));
            }
            return attempt.onErrorMap(OptimisticLockingFailureException.class,
                    exception -> new PreconditionFailedException(RESOURCE));
        });
    }

    /**
     * One update attempt, in the order of design D7: lookup, stale tag, locks, re-read of the version, sharing rules,
     * visible-name rule, then the versioned save and the share rows.
     */
    private Mono<StoredFeatureFlag> attemptUpdate(UUID id, FeatureFlagRequest request, @Nullable Long expectedVersion) {
        return findRows(id)
                .map(Current::of)
                .flatMap(current -> {
                    if (expectedVersion != null && expectedVersion != current.version()) {
                        return Mono.<StoredFeatureFlag>error(new PreconditionFailedException(RESOURCE));
                    }
                    FeatureFlag flag = effective(request, current);
                    if (!flag.environmentId().equals(current.environmentId())) {
                        return Mono.<StoredFeatureFlag>error(new FeatureFlagEnvironmentChangeException());
                    }
                    return lockAndCheckUpdate(flag, current)
                            .then(Mono.defer(() -> checkStillVersion(id, current)))
                            .then(Mono.fromRunnable(() -> checkSharingRules(flag)))
                            .then(Mono.defer(() -> checkVisibleNameForUpdate(id, flag, current)))
                            .then(Mono.defer(() -> persistUpdate(id, flag, current)));
                });
    }

    private Mono<List<FeatureFlagRow>> findRows(UUID id) {
        return featureFlags.findFlagRowsById(id).collectList()
                .flatMap(rows -> rows.isEmpty()
                        ? Mono.<List<FeatureFlagRow>>error(new FeatureFlagNotFoundException(id))
                        : Mono.just(rows));
    }

    /** Locks the environment row in shared key mode, so a concurrent delete of it waits; an absent one is a 400. */
    private Mono<EnvironmentEntity> lockEnvironment(UUID environmentId) {
        return environments.lockAllByIdIn(List.of(environmentId)).next()
                .switchIfEmpty(Mono.error(new UnknownFeatureFlagEnvironmentException()));
    }

    private Mono<UUID> resolveWorkspace(@Nullable String workspaceName) {
        return Mono.defer(() -> {
            if (workspaceName == null) {
                return Mono.just(WorkspaceRules.GLOBAL_ID);
            }
            if (workspaceName.isEmpty()) {
                return Mono.<UUID>error(new FeatureFlagValidationException(List.of(new FieldViolation(
                        "workspaceName", FieldViolation.INVALID, "Workspace name must not be empty."))));
            }
            return workspaces.findByNameLower(workspaceName)
                    .map(WorkspaceEntity::id)
                    .switchIfEmpty(Mono.<UUID>error(new UnknownWorkspaceNameException(workspaceName)));
        });
    }

    /**
     * Locks the owner and every submitted share, then reports the first unknown workspace: the owner first, then the
     * shares in submitted order.
     */
    private Mono<Void> lockAndCheckWorkspaces(FeatureFlag flag) {
        return Mono.defer(() -> workspaces.lockAllByIdIn(targetsOf(flag))
                .map(WorkspaceEntity::id)
                .collect(Collectors.toSet())
                .flatMap(known -> checkKnown(flag, known)));
    }

    private static Mono<Void> checkKnown(FeatureFlag flag, Set<UUID> known) {
        return Mono.defer(() -> {
            if (!known.contains(flag.workspaceId())) {
                return Mono.<Void>error(new UnknownFeatureFlagWorkspaceException("workspaceId"));
            }
            List<UUID> shares = flag.sharedWorkspaces();
            for (int index = 0; index < shares.size(); index++) {
                if (!known.contains(shares.get(index))) {
                    return Mono.<Void>error(new UnknownFeatureFlagWorkspaceException("sharedWorkspaces", index));
                }
            }
            return Mono.empty();
        });
    }

    /**
     * Locks the workspace rows an update's changes touch (design D4) and reports unknown workspaces among the
     * submitted ones that are checked. An owner change locks the old owner, the new owner and every submitted share; a
     * name change locks the owner and every submitted share; a share-only change locks the added shares. Other updates
     * lock nothing.
     */
    private Mono<Void> lockAndCheckUpdate(FeatureFlag flag, Current current) {
        return Mono.defer(() -> {
            boolean ownerChanged = !flag.workspaceId().equals(current.owner());
            boolean nameChanged = !flag.name().equals(current.name());
            boolean allShares = ownerChanged || nameChanged;
            Set<UUID> lockSet = new LinkedHashSet<>();
            if (ownerChanged) {
                lockSet.add(current.owner());
                lockSet.add(flag.workspaceId());
                lockSet.addAll(flag.sharedWorkspaces());
            } else if (nameChanged) {
                lockSet.add(flag.workspaceId());
                lockSet.addAll(flag.sharedWorkspaces());
            } else {
                lockSet.addAll(addedShares(flag, current));
            }
            if (lockSet.isEmpty()) {
                return Mono.empty();
            }
            return workspaces.lockAllByIdIn(List.copyOf(lockSet))
                    .map(WorkspaceEntity::id)
                    .collect(Collectors.toSet())
                    .flatMap(known -> checkKnownForUpdate(flag, current, known, ownerChanged, allShares));
        });
    }

    private static Mono<Void> checkKnownForUpdate(FeatureFlag flag, Current current, Set<UUID> known,
            boolean ownerChanged, boolean allShares) {
        return Mono.defer(() -> {
            if (ownerChanged && !known.contains(flag.workspaceId())) {
                return Mono.<Void>error(new UnknownFeatureFlagWorkspaceException("workspaceId"));
            }
            List<UUID> shares = flag.sharedWorkspaces();
            for (int index = 0; index < shares.size(); index++) {
                UUID share = shares.get(index);
                boolean checked = allShares || !current.shares().contains(share);
                if (checked && !known.contains(share)) {
                    return Mono.<Void>error(new UnknownFeatureFlagWorkspaceException("sharedWorkspaces", index));
                }
            }
            return Mono.empty();
        });
    }

    /** Re-reads the version after the locks; a change since the first read is a stale tag. */
    private Mono<Void> checkStillVersion(UUID id, Current current) {
        return findRows(id).flatMap(rows -> rows.get(0).version() == current.version()
                ? Mono.<Void>empty()
                : Mono.<Void>error(new OptimisticLockingFailureException("Feature flag " + id + " changed")));
    }

    /**
     * Applies the sharing rules in category order: the owner named in the list, then a repeated workspace, then Global.
     * Within each category the first offending entry is reported.
     */
    private static void checkSharingRules(FeatureFlag flag) {
        List<UUID> shares = flag.sharedWorkspaces();
        for (int index = 0; index < shares.size(); index++) {
            if (shares.get(index).equals(flag.workspaceId())) {
                throw new FeatureFlagSharingException(index, FeatureFlagSharingException.Code.SHARED_WITH_OWNER);
            }
        }
        Set<UUID> seen = new HashSet<>();
        for (int index = 0; index < shares.size(); index++) {
            if (!seen.add(shares.get(index))) {
                throw new FeatureFlagSharingException(index, FeatureFlagSharingException.Code.DUPLICATE);
            }
        }
        for (int index = 0; index < shares.size(); index++) {
            if (WorkspaceRules.GLOBAL_ID.equals(shares.get(index))) {
                throw new FeatureFlagSharingException(index, FeatureFlagSharingException.Code.GLOBAL_NOT_SHAREABLE);
            }
        }
    }

    /** The visible-name rule for an update: every target of an owner or name change, or only the added shares. */
    private Mono<Void> checkVisibleNameForUpdate(UUID id, FeatureFlag flag, Current current) {
        boolean ownerOrNameChanged = !flag.workspaceId().equals(current.owner())
                || !flag.name().equals(current.name());
        List<UUID> targets = ownerOrNameChanged ? targetsOf(flag) : addedShares(flag, current);
        if (targets.isEmpty()) {
            return Mono.empty();
        }
        return checkVisibleName(flag.name(), id, flag.environmentId(), targets);
    }

    /**
     * Refuses the write when any target already sees a different flag with the same stored name in the same environment. The clash names the
     * first target, in target order, whose view holds the name.
     */
    private Mono<Void> checkVisibleName(String name, @Nullable UUID excludedId, UUID environmentId,
            List<UUID> targets) {
        return Mono.defer(() -> featureFlags.findVisibleNameHolders(name, excludedId, environmentId, targets)
                .collectList()
                .flatMap(holders -> holders.isEmpty()
                        ? Mono.<Void>empty()
                        : Mono.<Void>error(new FeatureFlagNameClashException(name,
                                clashingWorkspace(holders, targets)))));
    }

    private static UUID clashingWorkspace(List<VisibleFlag> holders, List<UUID> targets) {
        for (UUID target : targets) {
            for (VisibleFlag holder : holders) {
                if (target.equals(holder.visibleWorkspaceId())) {
                    return target;
                }
            }
        }
        return targets.get(0);
    }

    private Mono<StoredFeatureFlag> persistNew(UUID id, FeatureFlag flag, String environmentName, Instant now) {
        FeatureFlagEntity entity = new FeatureFlagEntity(id, flag.workspaceId(), flag.environmentId(), flag.name(),
                flag.description(),
                flag.type().wireName(), Json.of(flag.value().toJson()), flag.status(), now, now, 0L);
        return saveFlag(entity)
                .flatMap(saved -> replaceShares(id, flag.sharedWorkspaces(), true)
                        .thenReturn(new StoredFeatureFlag(id, flag, environmentName, saved.version(), now, now)));
    }

    private Mono<StoredFeatureFlag> persistUpdate(UUID id, FeatureFlag flag, Current current) {
        Instant now = Timestamps.nowMicros(clock);
        FeatureFlagEntity entity = new FeatureFlagEntity(id, flag.workspaceId(), flag.environmentId(), flag.name(),
                flag.description(), flag.type().wireName(), Json.of(flag.value().toJson()), flag.status(),
                current.createdAt(), now, current.version());
        return saveFlag(entity)
                .flatMap(saved -> replaceShares(id, flag.sharedWorkspaces(), false)
                        .thenReturn(new StoredFeatureFlag(id, flag, current.environmentName(), saved.version(),
                                current.createdAt(), now)));
    }

    /** A duplicate of the owned-name key is reported as a name conflict, never as a server failure. */
    private Mono<FeatureFlagEntity> saveFlag(FeatureFlagEntity entity) {
        return featureFlags.save(entity)
                .onErrorMap(FeatureFlagEnvironmentForeignKey::isViolatedBy,
                        exception -> new UnknownFeatureFlagEnvironmentException())
                .onErrorMap(DuplicateKeyException.class,
                        exception -> new DuplicateFeatureFlagNameException(entity.name()));
    }

    /**
     * Replaces the share rows. A create with no shares has no rows to replace, so the write is skipped; an update
     * always replaces, because an empty list removes the existing shares.
     */
    private Mono<Void> replaceShares(UUID id, List<UUID> shares, boolean skipWhenEmpty) {
        if (skipWhenEmpty && shares.isEmpty()) {
            return Mono.empty();
        }
        return shareWriter.replace(id, shares);
    }

    /** The flag as it will be stored: an omitted status keeps the stored status, which core would otherwise reset. */
    private static FeatureFlag effective(FeatureFlagRequest request, Current current) {
        FeatureFlag flag = request.flag();
        if (request.statusSubmitted()) {
            return flag;
        }
        return new FeatureFlag(flag.name(), flag.description(), flag.workspaceId(), flag.environmentId(),
                flag.sharedWorkspaces(),
                flag.type(), flag.value(), current.status());
    }

    private static List<UUID> addedShares(FeatureFlag flag, Current current) {
        return flag.sharedWorkspaces().stream()
                .filter(share -> !current.shares().contains(share))
                .distinct()
                .toList();
    }

    /** The owner followed by every submitted share, without repeats: the workspaces whose views a write checks. */
    private static List<UUID> targetsOf(FeatureFlag flag) {
        Set<UUID> targets = new LinkedHashSet<>();
        targets.add(flag.workspaceId());
        targets.addAll(flag.sharedWorkspaces());
        return List.copyOf(targets);
    }

    /** The stored state an update decides against: owner, name, status, version, creation time and shares in order. */
    private record Current(UUID owner, UUID environmentId, String environmentName, String name, boolean status,
            long version, Instant createdAt, List<UUID> shares) {

        static Current of(List<FeatureFlagRow> rows) {
            FeatureFlagRow first = rows.get(0);
            List<UUID> shares = rows.stream()
                    .filter(row -> row.sharedWorkspaceId() != null)
                    .sorted(Comparator.comparing(FeatureFlagRow::sharePosition))
                    .map(FeatureFlagRow::sharedWorkspaceId)
                    .toList();
            return new Current(first.workspaceId(), first.environmentId(), first.environmentName(), first.name(),
                    first.status(), first.version(), first.createdAt(), shares);
        }
    }
}
