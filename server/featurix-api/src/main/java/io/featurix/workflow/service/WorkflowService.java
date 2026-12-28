package io.featurix.workflow.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import io.featurix.common.Identifiers;
import io.featurix.core.exception.PreconditionFailedException;
import io.featurix.common.Timestamps;
import io.featurix.environment.entity.EnvironmentEntity;
import io.featurix.environment.repository.EnvironmentRepository;
import io.featurix.http.IfMatchHeader;
import io.featurix.core.workflow.ConcurrentWorkflowUpdateException;
import io.featurix.core.workflow.DuplicateWorkflowNameException;
import io.featurix.core.workflow.InvalidWorkflowSequenceException;
import io.featurix.core.workflow.Workflow;
import io.featurix.core.workflow.WorkflowInUseException;
import io.featurix.core.workflow.WorkflowNotFoundException;
import io.featurix.core.workflow.WorkflowSequenceIssue;
import io.featurix.core.workflow.WorkflowStep;
import io.featurix.workflow.entity.WorkflowEntity;
import io.featurix.workflow.entity.WorkflowStepRow;
import io.featurix.workflow.model.WorkflowRequest;
import io.featurix.workflow.repository.WorkflowRepository;
import io.featurix.workflow.repository.WorkflowStepWriter;
import io.featurix.workspace.repository.WorkspaceDefaultWorkflowForeignKey;
import io.featurix.workspace.service.WorkspaceService;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

/**
 * Orchestrates workflow use cases. A workflow and its steps are written in one transaction, so a save is complete or
 * absent; environments are locked for the duration so a concurrent environment delete cannot slip between the check
 * and the insert.
 */
@Service
public final class WorkflowService {

    /** Resource label used in precondition errors; it names no other resource. */
    private static final String RESOURCE = "workflow";

    private static final int MAX_UPDATE_RETRIES = 10;

    private static final int MAX_DELETE_RETRIES = 10;

    private final WorkflowRepository workflowRepository;
    private final EnvironmentRepository environmentRepository;
    private final WorkflowStepWriter workflowStepWriter;
    private final TransactionalOperator transactionalOperator;
    private final Clock clock;
    private final WorkspaceService workspaceService;

    /**
     * Creates the service.
     *
     * @param workflowRepository reactive workflow repository
     * @param environmentRepository reactive environment repository, used to lock referenced environments
     * @param workflowStepWriter writer for all steps of one workflow in one statement
     * @param transactionalOperator transaction boundary for writes
     * @param clock clock used for create and update timestamps
     * @param workspaceService workspace lookup, used to name the workspaces that block a delete
     */
    public WorkflowService(WorkflowRepository workflowRepository, EnvironmentRepository environmentRepository,
            WorkflowStepWriter workflowStepWriter, TransactionalOperator transactionalOperator, Clock clock,
            WorkspaceService workspaceService) {
        this.workflowRepository = workflowRepository;
        this.environmentRepository = environmentRepository;
        this.workflowStepWriter = workflowStepWriter;
        this.transactionalOperator = transactionalOperator;
        this.clock = clock;
        this.workspaceService = workspaceService;
    }

    /**
     * Lists every workflow ordered by name ignoring case.
     *
     * @return workflows with their ordered steps
     */
    public Flux<Workflow> list() {
        return workflowRepository.findAllWithSteps()
                .collectList()
                .flatMapMany(rows -> Flux.fromIterable(toWorkflows(rows)));
    }

    /**
     * Retrieves one workflow.
     *
     * @param workflowId workflow identifier
     * @return workflow with its ordered steps
     */
    public Mono<Workflow> get(UUID workflowId) {
        return findWithSteps(workflowId);
    }

    /**
     * Names the workflows that include an environment, ordered by name ignoring case. An environment's deletion asks
     * this before it is refused, so the environment feature never reads workflow storage itself.
     *
     * @param environmentId environment identifier
     * @return workflow names, empty when no workflow includes the environment
     */
    public Mono<List<String>> namesUsingEnvironment(UUID environmentId) {
        return workflowRepository.findNamesUsingEnvironment(environmentId).collectList();
    }

    /**
     * Creates a workflow at version one.
     *
     * @param request validated create request
     * @return created workflow
     */
    public Mono<Workflow> create(WorkflowRequest request) {
        return Mono.defer(() -> {
            List<UUID> environmentIds = parseIds(request.environmentIds());
            Instant now = Timestamps.nowMicros(clock);
            WorkflowEntity entity = new WorkflowEntity(Identifiers.newId(), request.name(),
                    request.description(), now, now, 0L);
            return transactionalOperator.transactional(persist(entity, environmentIds));
        });
    }

    /**
     * Replaces a workflow's name, description and sequence. Without {@code If-Match} a concurrent change makes the
     * update re-read and try again, each attempt in its own transaction.
     *
     * @param workflowId workflow identifier
     * @param request validated update request
     * @param ifMatch optional exact quoted-decimal {@code If-Match} header
     * @return updated workflow with its new version
     */
    public Mono<Workflow> update(UUID workflowId, WorkflowRequest request, @Nullable String ifMatch) {
        return Mono.defer(() -> {
            Long expectedVersion = IfMatchHeader.parseVersion(ifMatch, () -> new PreconditionFailedException(RESOURCE));
            List<UUID> environmentIds = parseIds(request.environmentIds());
            // Each attempt is its own transaction: the boundary is applied inside the deferred attempt, so a retry
            // starts a new transaction rather than resubscribing to a finished one.
            Mono<Workflow> attempt = Mono.defer(() -> transactionalOperator.transactional(
                    workflowRepository.findById(workflowId)
                            .switchIfEmpty(Mono.defer(() -> Mono.error(new WorkflowNotFoundException(workflowId))))
                            .flatMap(current -> {
                                if (expectedVersion != null && expectedVersion != current.version()) {
                                    return Mono.error(new PreconditionFailedException(RESOURCE));
                                }
                                return persist(new WorkflowEntity(workflowId, request.name(), request.description(),
                                        current.createdAt(), Timestamps.nowMicros(clock), current.version()),
                                        environmentIds);
                            })));
            if (expectedVersion == null) {
                return attempt.retryWhen(Retry.max(MAX_UPDATE_RETRIES)
                        .filter(OptimisticLockingFailureException.class::isInstance)
                        .onRetryExhaustedThrow((spec, signal) ->
                                new ConcurrentWorkflowUpdateException(workflowId, signal.failure())));
            }
            return attempt.onErrorResume(OptimisticLockingFailureException.class,
                    exception -> missingOrStale(workflowId));
        });
    }

    /**
     * Deletes a workflow. Its steps are removed with it; environments are not touched. A workflow that is the default
     * of a workspace is refused with the names of those workspaces. A refusal that finds no workspace any more means
     * the workspace went away during the delete, so the delete is repeated, up to a fixed number of times.
     *
     * @param workflowId workflow identifier
     * @param ifMatch optional exact quoted-decimal {@code If-Match} header
     * @return completion signal when the workflow was deleted
     */
    public Mono<Void> delete(UUID workflowId, @Nullable String ifMatch) {
        return Mono.defer(() -> {
            Long expectedVersion = IfMatchHeader.parseVersion(ifMatch, () -> new PreconditionFailedException(RESOURCE));
            return deleteOnce(workflowId, expectedVersion)
                    .retryWhen(Retry.max(MAX_DELETE_RETRIES)
                            .filter(ReleasedDuringDelete.class::isInstance)
                            .onRetryExhaustedThrow((spec, signal) ->
                                    new ConcurrentWorkflowUpdateException(workflowId, signal.failure())));
        });
    }

    /**
     * One delete statement. The foreign key from workspaces makes a delete of an in-use workflow fail; the failure is
     * then translated into the workspace names that block it. A zero-row delete is a missing workflow or a stale
     * version.
     */
    private Mono<Void> deleteOnce(UUID workflowId, @Nullable Long expectedVersion) {
        Mono<Long> deletion = expectedVersion == null
                ? workflowRepository.removeById(workflowId)
                : workflowRepository.deleteByIdAndVersion(workflowId, expectedVersion);
        return deletion
                .onErrorResume(WorkspaceDefaultWorkflowForeignKey::isViolatedBy, exception -> usedByWorkspaces(workflowId))
                .flatMap(deletedRows -> deletedRows > 0
                        ? Mono.<Void>empty()
                        : missingOrStale(workflowId));
    }

    private Mono<Long> usedByWorkspaces(UUID workflowId) {
        return workspaceService.namesUsingWorkflow(workflowId)
                .flatMap(names -> names.isEmpty()
                        ? Mono.<Long>error(new ReleasedDuringDelete())
                        : Mono.<Long>error(new WorkflowInUseException(workflowId, names)));
    }

    /** Internal signal: the blocking workspace was gone when it was looked up, so the delete is worth repeating. */
    private static final class ReleasedDuringDelete extends RuntimeException {

        private static final long serialVersionUID = 1L;

        ReleasedDuringDelete() {
            super(null, null, false, false);
        }
    }

    private Mono<Workflow> persist(WorkflowEntity entity, List<UUID> environmentIds) {
        return lockEnvironments(environmentIds).flatMap(names ->
                workflowRepository.save(entity)
                        .onErrorMap(DuplicateKeyException.class,
                                exception -> new DuplicateWorkflowNameException(entity.name()))
                        .flatMap(saved -> workflowRepository.deleteSteps(saved.id())
                                .then(workflowStepWriter.insertAll(saved.id(), environmentIds))
                                .thenReturn(toWorkflow(saved, environmentIds, names))));
    }

    /**
     * Locks the referenced environments and checks the sequence against them. Every offending entry is reported:
     * the first occurrence of an unknown environment is {@code UNKNOWN_ENVIRONMENT}, and any later occurrence of an
     * identifier already seen is {@code DUPLICATE}.
     */
    private Mono<Map<UUID, String>> lockEnvironments(List<UUID> environmentIds) {
        return environmentRepository.lockAllByIdIn(environmentIds)
                .collectMap(EnvironmentEntity::id, EnvironmentEntity::name)
                .flatMap(known -> {
                    List<WorkflowSequenceIssue> issues = sequenceIssues(environmentIds, known);
                    return issues.isEmpty()
                            ? Mono.just(known)
                            : Mono.error(new InvalidWorkflowSequenceException(issues));
                });
    }

    private static List<WorkflowSequenceIssue> sequenceIssues(List<UUID> environmentIds, Map<UUID, String> known) {
        List<WorkflowSequenceIssue> issues = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        for (int index = 0; index < environmentIds.size(); index++) {
            UUID environmentId = environmentIds.get(index);
            if (!seen.add(environmentId)) {
                issues.add(new WorkflowSequenceIssue(index, WorkflowSequenceIssue.Code.DUPLICATE));
            } else if (!known.containsKey(environmentId)) {
                issues.add(new WorkflowSequenceIssue(index, WorkflowSequenceIssue.Code.UNKNOWN_ENVIRONMENT));
            }
        }
        return issues;
    }

    private Mono<Workflow> findWithSteps(UUID workflowId) {
        return workflowRepository.findWithSteps(workflowId)
                .collectList()
                .filter(rows -> !rows.isEmpty())
                .switchIfEmpty(Mono.defer(() -> Mono.error(new WorkflowNotFoundException(workflowId))))
                .map(rows -> toWorkflow(rows));
    }

    /**
     * Distinguishes a workflow deleted or stale under a precondition from one that never existed.
     */
    private <T> Mono<T> missingOrStale(UUID workflowId) {
        return workflowRepository.existsById(workflowId)
                .flatMap(exists -> exists
                        ? Mono.<T>error(new PreconditionFailedException(RESOURCE))
                        : Mono.<T>error(new WorkflowNotFoundException(workflowId)));
    }

    /** Groups step rows by workflow, keeping the repository's order of workflows and steps. */
    private static List<Workflow> toWorkflows(List<WorkflowStepRow> rows) {
        Map<UUID, List<WorkflowStepRow>> byWorkflow = new LinkedHashMap<>();
        rows.forEach(row -> byWorkflow.computeIfAbsent(row.workflowId(), id -> new ArrayList<>()).add(row));
        return byWorkflow.values().stream().map(group -> toWorkflow(group)).toList();
    }

    /** Each step carries its environment's current name, read by the join in the same statement as the body. */
    private static Workflow toWorkflow(List<WorkflowStepRow> rows) {
        WorkflowStepRow first = rows.get(0);
        List<WorkflowStep> steps = rows.stream()
                .map(row -> new WorkflowStep(row.environmentId(), row.environmentName()))
                .toList();
        return new Workflow(first.workflowId(), first.name(), first.description(), steps, first.createdAt(),
                first.updatedAt(), first.version());
    }

    private static Workflow toWorkflow(WorkflowEntity saved, List<UUID> environmentIds, Map<UUID, String> names) {
        List<WorkflowStep> steps = environmentIds.stream()
                .map(environmentId -> new WorkflowStep(environmentId, names.get(environmentId)))
                .toList();
        return new Workflow(saved.id(), saved.name(), saved.description(), steps, saved.createdAt(),
                saved.updatedAt(), saved.version());
    }

    private static List<UUID> parseIds(List<String> environmentIds) {
        return environmentIds.stream().map(UUID::fromString).toList();
    }
}
