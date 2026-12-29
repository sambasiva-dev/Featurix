package io.featurix.role.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.featurix.common.Identifiers;
import io.featurix.common.Timestamps;
import io.featurix.core.environment.EnvironmentNotFoundException;
import io.featurix.core.exception.PreconditionFailedException;
import io.featurix.core.role.AdminRoleDeletionException;
import io.featurix.core.role.AdminRoleGrantRemovalException;
import io.featurix.core.role.AdminRoleNameLockedException;
import io.featurix.core.role.ConcurrentRoleUpdateException;
import io.featurix.core.role.DuplicateRoleNameException;
import io.featurix.core.role.Responsibility;
import io.featurix.core.role.Role;
import io.featurix.core.role.RoleGrant;
import io.featurix.core.role.RoleNotFoundException;
import io.featurix.core.role.RoleRules;
import io.featurix.core.role.UnknownResponsibilityException;
import io.featurix.environment.entity.EnvironmentEntity;
import io.featurix.environment.repository.EnvironmentRepository;
import io.featurix.http.IfMatchHeader;
import io.featurix.role.entity.RoleEntity;
import io.featurix.role.entity.RoleGrantRow;
import io.featurix.role.model.RoleRequest;
import io.featurix.role.repository.RoleGrantForeignKey;
import io.featurix.role.repository.RoleGrantInsert;
import io.featurix.role.repository.RoleGrantWriter;
import io.featurix.role.repository.RoleRepository;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

/**
 * Orchestrates role use cases. Reads are one joined statement, so a role, its version, its grants and the current
 * environment names come from one snapshot; the rows are folded into the framework-free core {@link Role}.
 */
@Service
public final class RoleService {

    /** Resource label used in precondition errors; it names no other resource. */
    private static final String RESOURCE = "role";

    private static final int MAX_UPDATE_RETRIES = 10;

    private final RoleRepository roleRepository;
    private final RoleGrantWriter roleGrantWriter;
    private final EnvironmentRepository environmentRepository;
    private final TransactionalOperator transactionalOperator;
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param roleRepository reactive role repository
     * @param roleGrantWriter writer of grant rows
     * @param environmentRepository environment repository, used to lock the environments a grant refers to
     * @param transactionalOperator transaction boundary for writes
     * @param clock clock used for create and update timestamps
     */
    public RoleService(RoleRepository roleRepository, RoleGrantWriter roleGrantWriter,
            EnvironmentRepository environmentRepository, TransactionalOperator transactionalOperator, Clock clock) {
        this.roleRepository = roleRepository;
        this.roleGrantWriter = roleGrantWriter;
        this.environmentRepository = environmentRepository;
        this.transactionalOperator = transactionalOperator;
        this.clock = clock;
    }

    /**
     * Lists every role ordered by name ignoring case, each with its grants.
     *
     * @return roles with their explicit grants
     */
    public Flux<Role> list() {
        return roleRepository.findAllJoined().collectList().flatMapMany(rows -> Flux.fromIterable(fold(rows)));
    }

    /**
     * Retrieves one role.
     *
     * @param roleId role identifier
     * @return the role with its explicit grants
     */
    public Mono<Role> get(UUID roleId) {
        return roleRepository.findJoinedById(roleId).collectList()
                .flatMap(rows -> rows.isEmpty()
                        ? Mono.<Role>error(new RoleNotFoundException(roleId))
                        : Mono.just(fold(rows).getFirst()));
    }

    /**
     * Creates a role at version one with the default view grants on every environment that exists. Inside one
     * transaction the role row is inserted first (a name taken ignoring case is refused by the unique index), then
     * every environment is locked in shared key mode so a concurrent environment delete cannot leave a default grant
     * behind, then the default grants are inserted.
     *
     * @param request validated create request
     * @return the created role with its default grants
     */
    public Mono<Role> create(RoleRequest request) {
        return Mono.defer(() -> {
            Instant now = Timestamps.nowMicros(clock);
            RoleEntity entity = new RoleEntity(Identifiers.newId(), request.name(), request.description(), now, now,
                    0L);
            return transactionalOperator.transactional(roleRepository.save(entity)
                    .onErrorMap(DuplicateKeyException.class, exception -> duplicate(request.name()))
                    .flatMap(saved -> environmentRepository.lockAll().collectList()
                            .flatMap(environments -> roleGrantWriter.insertAll(saved.id(),
                                    defaultGrants(environments)))
                            .then(Mono.defer(() -> get(saved.id())))));
        });
    }

    /**
     * Replaces a role's name and description and leaves its grants alone. The checks run in this order: the identifier
     * must exist, a supplied {@code If-Match} must match the current version, the name of Admin must stay exactly
     * {@code Admin}, then the name must not be taken by another role. Without {@code If-Match} a concurrent change
     * makes the update re-read and try again, each attempt in its own transaction, up to a fixed number of retries.
     *
     * @param roleId role identifier
     * @param request validated update request
     * @param ifMatch optional exact quoted-decimal {@code If-Match} header
     * @return the updated role with its new version
     */
    public Mono<Role> update(UUID roleId, RoleRequest request, @Nullable String ifMatch) {
        return Mono.defer(() -> {
            Long expectedVersion = IfMatchHeader.parseVersion(ifMatch, () -> new PreconditionFailedException(RESOURCE));
            // The boundary is applied inside the deferred attempt, so a retry starts a new transaction.
            Mono<Role> attempt = Mono.defer(() -> transactionalOperator.transactional(
                    roleRepository.findById(roleId)
                            .switchIfEmpty(Mono.defer(() -> Mono.error(new RoleNotFoundException(roleId))))
                            .flatMap(current -> {
                                if (expectedVersion != null && expectedVersion != current.version()) {
                                    return Mono.error(new PreconditionFailedException(RESOURCE));
                                }
                                if (RoleRules.isAdmin(roleId) && !RoleRules.ADMIN_NAME.equals(request.name())) {
                                    return Mono.error(new AdminRoleNameLockedException());
                                }
                                return roleRepository.save(new RoleEntity(roleId, request.name(),
                                                request.description(), current.createdAt(), Timestamps.nowMicros(clock),
                                                current.version()))
                                        .onErrorMap(DuplicateKeyException.class,
                                                exception -> duplicate(request.name()))
                                        .then(Mono.defer(() -> get(roleId)));
                            })));
            if (expectedVersion == null) {
                return attempt.retryWhen(Retry.max(MAX_UPDATE_RETRIES)
                        .filter(OptimisticLockingFailureException.class::isInstance)
                        .onRetryExhaustedThrow((spec, signal) ->
                                new ConcurrentRoleUpdateException(roleId, signal.failure())));
            }
            return attempt.onErrorResume(OptimisticLockingFailureException.class,
                    exception -> missingOrStale(roleId));
        });
    }

    /**
     * Adds one explicit grant in one transaction. The locks are taken in a fixed order: the role row, then the
     * environment row in shared key mode, then the grant row is written. The checks run in this order: the role must
     * exist, the responsibility must be one of the eight names (exact case), the environment must exist, then a
     * supplied {@code If-Match} must match the locked row. Adding a grant the role already holds changes nothing; a new
     * grant saves the role with a new update time, which moves its version.
     *
     * @param roleId role identifier
     * @param responsibilityName responsibility name as submitted
     * @param environmentId environment identifier
     * @param ifMatch optional exact quoted-decimal {@code If-Match} header
     * @return the role with its current grants
     */
    public Mono<Role> addGrant(UUID roleId, String responsibilityName, UUID environmentId, @Nullable String ifMatch) {
        return Mono.defer(() -> {
            Long expectedVersion = IfMatchHeader.parseVersion(ifMatch, () -> new PreconditionFailedException(RESOURCE));
            return transactionalOperator.transactional(lockRole(roleId).flatMap(locked -> {
                Responsibility responsibility = Responsibility.fromName(responsibilityName)
                        .orElseThrow(UnknownResponsibilityException::new);
                return lockEnvironment(environmentId)
                        .then(Mono.defer(() -> {
                            if (expectedVersion != null && expectedVersion != locked.version()) {
                                return Mono.<Role>error(new PreconditionFailedException(RESOURCE));
                            }
                            return roleGrantWriter.insert(roleId, responsibility.wireName(), environmentId)
                                    .onErrorMap(RoleGrantForeignKey::isViolatedBy,
                                            exception -> new EnvironmentNotFoundException(environmentId))
                                    .flatMap(rows -> rows > 0 ? touch(locked) : Mono.<RoleEntity>empty())
                                    .then(Mono.defer(() -> get(roleId)));
                        }));
            }));
        });
    }

    /**
     * Removes one explicit grant in one transaction. The checks run in the published order: the role must exist, the
     * responsibility must be one of the eight names (exact case), the environment must exist, a supplied
     * {@code If-Match} must match the locked row, and only then is Admin refused, whether or not Admin holds the
     * grant, without a delete statement. Removing a grant the role does not hold changes nothing; removing a held grant
     * saves the role with a new update time, which moves its version. Other grants, including ones the removed
     * responsibility implies, stay.
     *
     * @param roleId role identifier
     * @param responsibilityName responsibility name as submitted
     * @param environmentId environment identifier
     * @param ifMatch optional exact quoted-decimal {@code If-Match} header
     * @return the role with its current grants
     */
    public Mono<Role> removeGrant(UUID roleId, String responsibilityName, UUID environmentId,
            @Nullable String ifMatch) {
        return Mono.defer(() -> {
            Long expectedVersion = IfMatchHeader.parseVersion(ifMatch, () -> new PreconditionFailedException(RESOURCE));
            return transactionalOperator.transactional(lockRole(roleId).flatMap(locked -> {
                Responsibility responsibility = Responsibility.fromName(responsibilityName)
                        .orElseThrow(UnknownResponsibilityException::new);
                return environmentRepository.existsById(environmentId).flatMap(exists -> {
                    if (!exists) {
                        return Mono.<Role>error(new EnvironmentNotFoundException(environmentId));
                    }
                    if (expectedVersion != null && expectedVersion != locked.version()) {
                        return Mono.<Role>error(new PreconditionFailedException(RESOURCE));
                    }
                    if (RoleRules.isAdmin(roleId)) {
                        return Mono.<Role>error(new AdminRoleGrantRemovalException());
                    }
                    return roleGrantWriter.delete(roleId, responsibility.wireName(), environmentId)
                            .flatMap(rows -> rows > 0 ? touch(locked) : Mono.<RoleEntity>empty())
                            .then(Mono.defer(() -> get(roleId)));
                });
            }));
        });
    }

    /** Locks the role row until the surrounding transaction ends; an unknown role is refused here. */
    private Mono<RoleEntity> lockRole(UUID roleId) {
        return roleRepository.lockById(roleId)
                .switchIfEmpty(Mono.defer(() -> Mono.error(new RoleNotFoundException(roleId))));
    }

    /** Locks the environment row in shared key mode; an unknown environment is refused here. */
    private Mono<EnvironmentEntity> lockEnvironment(UUID environmentId) {
        return environmentRepository.lockAllByIdIn(List.of(environmentId)).next()
                .switchIfEmpty(Mono.defer(() -> Mono.error(new EnvironmentNotFoundException(environmentId))));
    }

    /** Saves the locked role with a new update time, which increments its version in the same transaction. */
    private Mono<RoleEntity> touch(RoleEntity locked) {
        return roleRepository.save(new RoleEntity(locked.id(), locked.name(), locked.description(),
                locked.createdAt(), Timestamps.nowMicros(clock), locked.version()));
    }

    /**
     * Deletes a role; the database removes its grants in the same statement. A malformed {@code If-Match} is reported
     * first. Admin is refused without a delete statement, after the same existence and version checks an ordinary
     * delete makes. A zero-row delete is resolved to 404 when the role is gone and 412 when it is only stale.
     *
     * @param roleId role identifier
     * @param ifMatch optional exact quoted-decimal {@code If-Match} header
     * @return completion signal when the role was deleted
     */
    public Mono<Void> delete(UUID roleId, @Nullable String ifMatch) {
        return Mono.defer(() -> {
            Long expectedVersion = IfMatchHeader.parseVersion(ifMatch, () -> new PreconditionFailedException(RESOURCE));
            if (RoleRules.isAdmin(roleId)) {
                return refuseAdminDeletion(roleId, expectedVersion);
            }
            Mono<Long> deleted = expectedVersion == null
                    ? roleRepository.removeById(roleId)
                    : roleRepository.deleteByIdAndVersion(roleId, expectedVersion);
            return deleted.flatMap(rows -> rows > 0 ? Mono.<Void>empty() : missingOrStale(roleId));
        });
    }

    /**
     * Refuses a delete of Admin without issuing a delete statement. The checks mirror an ordinary delete: the role
     * must exist, a supplied {@code If-Match} must match, and only then is the refusal given.
     */
    private Mono<Void> refuseAdminDeletion(UUID roleId, @Nullable Long expectedVersion) {
        return roleRepository.findById(roleId)
                .switchIfEmpty(Mono.defer(() -> Mono.error(new RoleNotFoundException(roleId))))
                .<Void>flatMap(current -> {
                    if (expectedVersion != null && expectedVersion != current.version()) {
                        return Mono.error(new PreconditionFailedException(RESOURCE));
                    }
                    return Mono.error(new AdminRoleDeletionException());
                });
    }

    /** Distinguishes a role deleted under a precondition from one that is only stale. */
    private <T> Mono<T> missingOrStale(UUID roleId) {
        return roleRepository.existsById(roleId)
                .flatMap(exists -> exists
                        ? Mono.<T>error(new PreconditionFailedException(RESOURCE))
                        : Mono.<T>error(new RoleNotFoundException(roleId)));
    }

    /** The unique index on the lower-cased name refused the row: another role has the name, ignoring case. */
    private static DuplicateRoleNameException duplicate(String name) {
        return new DuplicateRoleNameException(name);
    }

    private static List<RoleGrantInsert> defaultGrants(List<EnvironmentEntity> environments) {
        List<RoleGrantInsert> grants = new ArrayList<>(environments.size() * RoleRules.DEFAULT_RESPONSIBILITIES.size());
        for (EnvironmentEntity environment : environments) {
            for (Responsibility responsibility : RoleRules.DEFAULT_RESPONSIBILITIES) {
                grants.add(new RoleGrantInsert(responsibility.wireName(), environment.id()));
            }
        }
        return grants;
    }

    /**
     * Folds flattened rows into roles, keeping the order in which each role first appears. A row whose grant columns
     * are null is a role without grants.
     */
    private static List<Role> fold(List<RoleGrantRow> rows) {
        Map<UUID, List<RoleGrantRow>> byRole = new LinkedHashMap<>();
        for (RoleGrantRow row : rows) {
            byRole.computeIfAbsent(row.roleId(), id -> new ArrayList<>()).add(row);
        }
        List<Role> roles = new ArrayList<>(byRole.size());
        for (List<RoleGrantRow> roleRows : byRole.values()) {
            RoleGrantRow first = roleRows.getFirst();
            List<RoleGrant> grants = new ArrayList<>();
            for (RoleGrantRow row : roleRows) {
                if (row.responsibility() != null) {
                    grants.add(toGrant(row));
                }
            }
            roles.add(new Role(first.roleId(), first.name(), first.description(), grants, first.createdAt(),
                    first.updatedAt(), first.version()));
        }
        return roles;
    }

    private static RoleGrant toGrant(RoleGrantRow row) {
        Responsibility responsibility = Responsibility.fromName(row.responsibility()).orElseThrow(
                () -> new IllegalStateException("Stored grant has an unknown responsibility"));
        return new RoleGrant(responsibility, row.environmentId(), row.environmentName());
    }
}
