package io.featurix.environment.service;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import io.featurix.common.Identifiers;
import io.featurix.core.exception.PreconditionFailedException;
import io.featurix.common.Timestamps;
import io.featurix.core.environment.ConcurrentEnvironmentUpdateException;
import io.featurix.core.environment.DuplicateEnvironmentNameException;
import io.featurix.core.environment.Environment;
import io.featurix.core.environment.EnvironmentInUseException;
import io.featurix.environment.EnvironmentMapper;
import io.featurix.core.environment.EnvironmentNotFoundException;
import io.featurix.environment.entity.EnvironmentEntity;
import io.featurix.environment.model.EnvironmentRequest;
import io.featurix.environment.model.EnvironmentResponse;
import io.featurix.environment.repository.EnvironmentRepository;
import io.featurix.http.IfMatchHeader;
import io.featurix.featureflag.repository.FeatureFlagEnvironmentForeignKey;
import io.featurix.featureflag.service.FeatureFlagService;
import io.featurix.workflow.repository.WorkflowStepForeignKey;
import io.featurix.workflow.service.WorkflowService;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

/**
 * Orchestrates environment use cases, concurrency rules, and persistence interactions.
 */
@Service
public final class EnvironmentService {

    /** Resource label used in precondition errors. */
    private static final String RESOURCE = "environment";

    private static final int MAX_UPDATE_RETRIES = 10;
    private static final int MAX_DELETE_RETRIES = 10;

    private final EnvironmentRepository environmentRepository;
    private final Clock clock;
    private final EnvironmentMapper environmentMapper;
    private final WorkflowService workflowService;
    private final FeatureFlagService featureFlagService;

    /**
     * Creates the service.
     *
     * @param environmentRepository reactive environment repository
     * @param clock clock used for create and update timestamps
     * @param environmentMapper mapper between rows, domain records, and responses
     * @param workflowService workflow use cases, asked which workflows still use an environment before it is deleted
     * @param featureFlagService feature flag use cases, asked which flags still live in an environment
     */
    public EnvironmentService(EnvironmentRepository environmentRepository, Clock clock,
            EnvironmentMapper environmentMapper, WorkflowService workflowService,
            FeatureFlagService featureFlagService) {
        this.environmentRepository = environmentRepository;
        this.clock = clock;
        this.environmentMapper = environmentMapper;
        this.workflowService = workflowService;
        this.featureFlagService = featureFlagService;
    }

    /**
     * Lists all environments in repository order mapped to response models.
     *
     * @return ordered environment responses
     */
    public Flux<EnvironmentResponse> list() {
        return environmentRepository.findAllByOrderByNameAsc().map(environmentMapper::toResponse);
    }

    /**
     * Creates a new environment at version one using a single current clock instant.
     *
     * @param request validated create request
     * @return created domain environment including its version
     */
    public Mono<Environment> create(EnvironmentRequest request) {
        return Mono.defer(() -> {
            Instant now = Timestamps.nowMicros(clock);
            // Version zero marks the entity as new; it is stored as version one.
            EnvironmentEntity entity = new EnvironmentEntity(
                    Identifiers.newId(), request.name(), request.description(), now, now, 0L);
            return save(entity);
        });
    }

    /**
     * Retrieves an environment by identifier.
     *
     * @param environmentId environment identifier
     * @return domain environment including its version
     */
    public Mono<Environment> get(UUID environmentId) {
        return find(environmentId).map(environmentMapper::toDomain);
    }

    /**
     * Updates an environment, optionally enforcing an {@code If-Match} version precondition. Without the header, a
     * concurrent change makes the update re-read the row and try again.
     *
     * @param environmentId environment identifier
     * @param request validated update request
     * @param ifMatch optional exact quoted-decimal {@code If-Match} header
     * @return updated domain environment including its new version
     */
    public Mono<Environment> update(UUID environmentId, EnvironmentRequest request, @Nullable String ifMatch) {
        return Mono.defer(() -> {
            Long expectedVersion = IfMatchHeader.parseVersion(ifMatch, () -> new PreconditionFailedException(RESOURCE));
            // Deferred so every retry re-reads the row; the read must happen again on each attempt.
            Mono<Environment> attempt = Mono.defer(() -> find(environmentId)).flatMap(current -> {
                if (expectedVersion != null && expectedVersion != current.version()) {
                    return Mono.error(new PreconditionFailedException(RESOURCE));
                }
                return save(new EnvironmentEntity(environmentId, request.name(), request.description(),
                        current.createdAt(), Timestamps.nowMicros(clock), current.version()));
            });
            if (expectedVersion == null) {
                return attempt.retryWhen(Retry.max(MAX_UPDATE_RETRIES)
                        .filter(OptimisticLockingFailureException.class::isInstance)
                        .onRetryExhaustedThrow((spec, signal) ->
                                new ConcurrentEnvironmentUpdateException(environmentId, signal.failure())));
            }
            return attempt.onErrorResume(OptimisticLockingFailureException.class,
                    exception -> missingEnvironment(environmentId));
        });
    }

    /**
     * Deletes an environment, optionally enforcing an {@code If-Match} version precondition.
     *
     * @param environmentId environment identifier
     * @param ifMatch optional exact quoted-decimal {@code If-Match} header
     * @return completion signal when the environment was deleted
     */
    public Mono<Void> delete(UUID environmentId, @Nullable String ifMatch) {
        return Mono.defer(() -> {
            Long expectedVersion = IfMatchHeader.parseVersion(ifMatch, () -> new PreconditionFailedException(RESOURCE));
            return deleteOnce(environmentId, expectedVersion)
                    .retryWhen(Retry.max(MAX_DELETE_RETRIES)
                            .filter(ReleasedDuringDelete.class::isInstance)
                            .onRetryExhaustedThrow((spec, signal) ->
                                    new ConcurrentEnvironmentUpdateException(environmentId, signal.failure())));
        });
    }

    /**
     * One delete statement. The foreign keys from workflow steps and from feature flags make a delete of an in-use
     * environment fail; the failure is then translated into the names that block it. A zero-row delete is a missing environment
     * or a stale version.
     */
    private Mono<Void> deleteOnce(UUID environmentId, @Nullable Long expectedVersion) {
        Mono<Long> deletion = expectedVersion == null
                ? environmentRepository.removeById(environmentId)
                : environmentRepository.deleteByIdAndVersion(environmentId, expectedVersion);
        return deletion
                .onErrorResume(EnvironmentService::isBlockedByUse, exception -> usedBy(environmentId))
                .flatMap(deletedRows -> deletedRows > 0
                        ? Mono.<Void>empty()
                        : missingEnvironment(environmentId));
    }

    /** Tells whether a failed delete was refused by the workflow step key or by the feature flag key. */
    private static boolean isBlockedByUse(Throwable failure) {
        return WorkflowStepForeignKey.isViolatedBy(failure) || FeatureFlagEnvironmentForeignKey.isViolatedBy(failure);
    }

    /**
     * Names the workflows and the feature flags that block the delete. When neither list finds anything, the
     * environment was released between the failed delete and this lookup, so the delete is repeated.
     */
    private Mono<Long> usedBy(UUID environmentId) {
        return Mono.zip(workflowService.namesUsingEnvironment(environmentId),
                        featureFlagService.namesUsingEnvironment(environmentId))
                .flatMap(names -> names.getT1().isEmpty() && names.getT2().isEmpty()
                        ? Mono.<Long>error(new ReleasedDuringDelete())
                        : Mono.<Long>error(new EnvironmentInUseException(environmentId, names.getT1(),
                                names.getT2())));
    }

    /** Internal signal: a delete was refused but no workflow using the environment could be found. */
    private static final class ReleasedDuringDelete extends RuntimeException {

        private static final long serialVersionUID = 1L;

        ReleasedDuringDelete() {
            super("environment was released during delete");
        }
    }

    private Mono<EnvironmentEntity> find(UUID environmentId) {
        return environmentRepository.findById(environmentId)
                .switchIfEmpty(Mono.defer(() -> Mono.error(new EnvironmentNotFoundException(environmentId))));
    }

    private Mono<Environment> save(EnvironmentEntity entity) {
        return environmentRepository.save(entity)
                .onErrorMap(DuplicateKeyException.class,
                        exception -> new DuplicateEnvironmentNameException(entity.name()))
                .map(environmentMapper::toDomain);
    }

    private <T> Mono<T> missingEnvironment(UUID environmentId) {
        return environmentRepository.existsById(environmentId)
                .flatMap(exists -> exists
                        ? Mono.<T>error(new PreconditionFailedException(RESOURCE))
                        : Mono.<T>error(new EnvironmentNotFoundException(environmentId)));
    }
}
