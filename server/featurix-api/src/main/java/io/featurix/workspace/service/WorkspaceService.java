package io.featurix.workspace.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import io.featurix.common.Identifiers;
import io.featurix.common.Timestamps;
import io.featurix.core.exception.PreconditionFailedException;
import io.featurix.http.IfMatchHeader;
import io.featurix.core.workspace.DefaultWorkflow;
import io.featurix.core.workspace.ConcurrentWorkspaceUpdateException;
import io.featurix.core.workspace.DuplicateWorkspaceNameException;
import io.featurix.core.workspace.GlobalWorkspaceDeletionException;
import io.featurix.core.workspace.GlobalWorkspaceNameLockedException;
import io.featurix.core.workspace.ReservedWorkspaceNameException;
import io.featurix.core.workspace.UnknownDefaultWorkflowException;
import io.featurix.core.workspace.Workspace;
import io.featurix.core.workspace.WorkspaceInUseException;
import io.featurix.core.workspace.WorkspaceNotFoundException;
import io.featurix.core.workspace.WorkspaceRules;
import io.featurix.featureflag.repository.FeatureFlagWorkspaceForeignKey;
import io.featurix.featureflag.service.FeatureFlagService;
import io.featurix.workflow.entity.WorkflowEntity;
import io.featurix.workflow.repository.WorkflowRepository;
import io.featurix.workspace.entity.WorkspaceEntity;
import io.featurix.workspace.entity.WorkspaceRow;
import io.featurix.workspace.model.WorkspaceRequest;
import io.featurix.workspace.repository.WorkspaceRepository;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

/**
 * Orchestrates workspace use cases. A save locks the default workflow in the same transaction, so a concurrent workflow
 * delete either waits for the save or is refused by it, and a workspace never points at a workflow that is gone. Reads
 * join the default workflow in one statement, so a workspace always reports the workflow's current name.
 */
@Service
public final class WorkspaceService {

    /** Resource label used in precondition errors; it names no other resource. */
    private static final String RESOURCE = "workspace";

    private static final int MAX_UPDATE_RETRIES = 10;

    private static final int MAX_DELETE_RETRIES = 10;

    private final WorkspaceRepository workspaceRepository;
    private final WorkflowRepository workflowRepository;
    private final TransactionalOperator transactionalOperator;
    private final Clock clock;
    private final FeatureFlagService featureFlagService;

    /**
     * Creates the service.
     *
     * @param workspaceRepository reactive workspace repository
     * @param workflowRepository reactive workflow repository, used to lock the default workflow
     * @param transactionalOperator transaction boundary for writes
     * @param clock clock used for create and update timestamps
     * @param featureFlagService feature flag lookup, used to name the flags that block a delete
     */
    public WorkspaceService(WorkspaceRepository workspaceRepository, WorkflowRepository workflowRepository,
            TransactionalOperator transactionalOperator, Clock clock, FeatureFlagService featureFlagService) {
        this.workspaceRepository = workspaceRepository;
        this.workflowRepository = workflowRepository;
        this.transactionalOperator = transactionalOperator;
        this.clock = clock;
        this.featureFlagService = featureFlagService;
    }

    /**
     * Lists every workspace ordered by name ignoring case.
     *
     * @return workspaces with their default workflow
     */
    public Flux<Workspace> list() {
        return workspaceRepository.findAllJoined().map(WorkspaceService::toWorkspace);
    }

    /**
     * Retrieves one workspace.
     *
     * @param workspaceId workspace identifier
     * @return workspace with its default workflow
     */
    public Mono<Workspace> get(UUID workspaceId) {
        return workspaceRepository.findJoinedById(workspaceId)
                .map(WorkspaceService::toWorkspace)
                .switchIfEmpty(Mono.defer(() -> Mono.error(new WorkspaceNotFoundException(workspaceId))));
    }

    /**
     * Creates a workspace at version one. The checks run in this order inside one transaction: the default workflow
     * must exist, then the name must not be the reserved name of Global.
     *
     * @param request validated create request
     * @return created workspace
     */
    public Mono<Workspace> create(WorkspaceRequest request) {
        return Mono.defer(() -> {
            UUID defaultWorkflowId = UUID.fromString(request.defaultWorkflowId());
            Instant now = Timestamps.nowMicros(clock);
            WorkspaceEntity entity = new WorkspaceEntity(Identifiers.newId(), request.name(),
                    request.description(), defaultWorkflowId, now, now, 0L);
            return transactionalOperator.transactional(persist(entity));
        });
    }

    /**
     * Replaces a workspace's name, description and default workflow. The checks run in this order: the identifier must
     * exist, a supplied {@code If-Match} must match the current version, then the default workflow must exist. Without
     * {@code If-Match} a concurrent change makes the update re-read and try again, each attempt in its own transaction.
     *
     * @param workspaceId workspace identifier
     * @param request validated update request
     * @param ifMatch optional exact quoted-decimal {@code If-Match} header
     * @return updated workspace with its new version
     */
    public Mono<Workspace> update(UUID workspaceId, WorkspaceRequest request, @Nullable String ifMatch) {
        return Mono.defer(() -> {
            Long expectedVersion = IfMatchHeader.parseVersion(ifMatch, () -> new PreconditionFailedException(RESOURCE));
            UUID defaultWorkflowId = UUID.fromString(request.defaultWorkflowId());
            // The boundary is applied inside the deferred attempt, so a retry starts a new transaction.
            Mono<Workspace> attempt = Mono.defer(() -> transactionalOperator.transactional(
                    workspaceRepository.findById(workspaceId)
                            .switchIfEmpty(Mono.defer(() -> Mono.error(new WorkspaceNotFoundException(workspaceId))))
                            .flatMap(current -> {
                                if (expectedVersion != null && expectedVersion != current.version()) {
                                    return Mono.error(new PreconditionFailedException(RESOURCE));
                                }
                                return lockDefaultWorkflow(defaultWorkflowId).flatMap(workflow -> {
                                    if (WorkspaceRules.isGlobal(workspaceId)
                                            && !WorkspaceRules.GLOBAL_NAME.equals(request.name())) {
                                        return Mono.error(new GlobalWorkspaceNameLockedException());
                                    }
                                    if (!WorkspaceRules.isGlobal(workspaceId)
                                            && WorkspaceRules.isReservedName(request.name())) {
                                        return Mono.error(new ReservedWorkspaceNameException());
                                    }
                                    return workspaceRepository.save(new WorkspaceEntity(workspaceId, request.name(),
                                                        request.description(), defaultWorkflowId, current.createdAt(),
                                                        Timestamps.nowMicros(clock), current.version()))
                                                .onErrorMap(DuplicateKeyException.class,
                                                        exception -> duplicate(request.name()))
                                                .map(saved -> toWorkspace(saved, workflow));
                                });
                            })));
            if (expectedVersion == null) {
                return attempt.retryWhen(Retry.max(MAX_UPDATE_RETRIES)
                        .filter(OptimisticLockingFailureException.class::isInstance)
                        .onRetryExhaustedThrow((spec, signal) ->
                                new ConcurrentWorkspaceUpdateException(workspaceId, signal.failure())));
            }
            return attempt.onErrorResume(OptimisticLockingFailureException.class,
                    exception -> missingOrStale(workspaceId));
        });
    }

    /**
     * Deletes a workspace. Its default workflow is not touched. A malformed {@code If-Match} is reported first; a
     * zero-row delete is then resolved to 404 when the workspace is gone and 412 when it is only stale. A workspace
     * that a feature flag still owns or is shared into is refused with the names of those flags. A refusal finding no
     * flag any more means the blocker was removed during the delete, so the delete is repeated, up to a fixed number of
     * times.
     *
     * @param workspaceId workspace identifier
     * @param ifMatch optional exact quoted-decimal {@code If-Match} header
     * @return completion signal when the workspace was deleted
     */
    public Mono<Void> delete(UUID workspaceId, @Nullable String ifMatch) {
        return Mono.defer(() -> {
            Long expectedVersion = IfMatchHeader.parseVersion(ifMatch, () -> new PreconditionFailedException(RESOURCE));
            if (WorkspaceRules.isGlobal(workspaceId)) {
                return refuseGlobalDeletion(workspaceId, expectedVersion);
            }
            return deleteOnce(workspaceId, expectedVersion)
                    .retryWhen(Retry.max(MAX_DELETE_RETRIES)
                            .filter(ReleasedDuringDelete.class::isInstance)
                            .onRetryExhaustedThrow((spec, signal) ->
                                    new ConcurrentWorkspaceUpdateException(workspaceId, signal.failure())));
        });
    }

    /**
     * One delete statement. The foreign keys from feature flags make a delete of a workspace in use fail; the failure
     * is then translated into the flag names that block it. A zero-row delete is a missing workspace or a stale
     * version. The statement is built inside the deferred attempt, so each retry issues a new delete.
     */
    private Mono<Void> deleteOnce(UUID workspaceId, @Nullable Long expectedVersion) {
        return Mono.defer(() -> expectedVersion == null
                        ? workspaceRepository.removeById(workspaceId)
                        : workspaceRepository.deleteByIdAndVersion(workspaceId, expectedVersion))
                .onErrorResume(FeatureFlagWorkspaceForeignKey::isViolatedBy,
                        exception -> usedByFeatureFlags(workspaceId))
                .flatMap(deletedRows -> deletedRows > 0
                        ? Mono.<Void>empty()
                        : missingOrStale(workspaceId));
    }

    private Mono<Long> usedByFeatureFlags(UUID workspaceId) {
        return featureFlagService.namesUsingWorkspace(workspaceId)
                .flatMap(names -> names.isEmpty()
                        ? Mono.<Long>error(new ReleasedDuringDelete())
                        : Mono.<Long>error(new WorkspaceInUseException(workspaceId.toString(), names)));
    }

    /** Internal signal: the blocking flags were gone when looked up, so the delete is worth repeating. */
    private static final class ReleasedDuringDelete extends RuntimeException {

        private static final long serialVersionUID = 1L;

        ReleasedDuringDelete() {
            super(null, null, false, false);
        }
    }

    /**
     * Refuses a delete of the Global workspace without issuing a delete statement. The checks mirror an ordinary delete:
     * the workspace must exist, a supplied {@code If-Match} must match, and only then is the refusal given.
     */
    private Mono<Void> refuseGlobalDeletion(UUID workspaceId, @Nullable Long expectedVersion) {
        return workspaceRepository.findById(workspaceId)
                .switchIfEmpty(Mono.defer(() -> Mono.error(new WorkspaceNotFoundException(workspaceId))))
                .<Void>flatMap(current -> {
                    if (expectedVersion != null && expectedVersion != current.version()) {
                        return Mono.error(new PreconditionFailedException(RESOURCE));
                    }
                    return Mono.error(new GlobalWorkspaceDeletionException());
                });
    }

    /**
     * Names the workspaces that use a workflow as their default, ordered by name ignoring case. A workflow's deletion
     * asks this before it is refused, so the workflow feature never reads workspace storage itself.
     *
     * @param workflowId workflow identifier
     * @return workspace names, empty when no workspace uses the workflow
     */
    public Mono<List<String>> namesUsingWorkflow(UUID workflowId) {
        return workspaceRepository.findNamesUsingWorkflow(workflowId).collectList();
    }

    private Mono<Workspace> persist(WorkspaceEntity entity) {
        return lockDefaultWorkflow(entity.defaultWorkflowId()).flatMap(workflow -> {
            if (WorkspaceRules.isReservedName(entity.name())) {
                return Mono.error(new ReservedWorkspaceNameException());
            }
            return workspaceRepository.save(entity)
                    .onErrorMap(DuplicateKeyException.class, exception -> duplicate(entity.name()))
                    .map(saved -> toWorkspace(saved, workflow));
        });
    }

    /**
     * Distinguishes a workspace deleted under a precondition from one that is only stale.
     */
    private <T> Mono<T> missingOrStale(UUID workspaceId) {
        return workspaceRepository.existsById(workspaceId)
                .flatMap(exists -> exists
                        ? Mono.<T>error(new PreconditionFailedException(RESOURCE))
                        : Mono.<T>error(new WorkspaceNotFoundException(workspaceId)));
    }

    /** The unique index on the lower-cased name refused the row: another workspace has the name, ignoring case. */
    private static DuplicateWorkspaceNameException duplicate(String name) {
        return new DuplicateWorkspaceNameException(name);
    }

    /**
     * Locks the default workflow row until the surrounding transaction ends. An unknown workflow is refused here, so a
     * workspace is never stored with a default that does not exist.
     */
    private Mono<WorkflowEntity> lockDefaultWorkflow(UUID workflowId) {
        return workflowRepository.lockById(workflowId)
                .switchIfEmpty(Mono.defer(() -> Mono.error(new UnknownDefaultWorkflowException(workflowId))));
    }

    private static Workspace toWorkspace(WorkspaceRow row) {
        return new Workspace(row.id(), row.name(), row.description(),
                new DefaultWorkflow(row.defaultWorkflowId(), row.defaultWorkflowName()),
                row.createdAt(), row.updatedAt(), row.version());
    }

    private static Workspace toWorkspace(WorkspaceEntity saved, WorkflowEntity workflow) {
        return new Workspace(saved.id(), saved.name(), saved.description(),
                new DefaultWorkflow(workflow.id(), workflow.name()),
                saved.createdAt(), saved.updatedAt(), saved.version());
    }
}
