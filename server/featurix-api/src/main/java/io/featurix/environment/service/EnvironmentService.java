package io.featurix.environment.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.uuid.Generators;
import com.fasterxml.uuid.NoArgGenerator;
import io.featurix.environment.ConcurrentEnvironmentUpdateException;
import io.featurix.environment.DuplicateEnvironmentNameException;
import io.featurix.environment.Environment;
import io.featurix.environment.EnvironmentMapper;
import io.featurix.environment.EnvironmentNotFoundException;
import io.featurix.environment.PreconditionFailedException;
import io.featurix.environment.entity.EnvironmentEntity;
import io.featurix.environment.model.EnvironmentRequest;
import io.featurix.environment.model.EnvironmentResponse;
import io.featurix.environment.repository.EnvironmentRepository;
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

    private static final Pattern IF_MATCH_PATTERN = Pattern.compile("^\"([0-9]+)\"$");

    /** Time-ordered UUIDv7 identifiers; thread-safe and increasing within this instance. */
    private static final NoArgGenerator ID_GENERATOR = Generators.timeBasedEpochGenerator();

    private static final int MAX_UPDATE_RETRIES = 10;

    private final EnvironmentRepository environmentRepository;
    private final Clock clock;
    private final EnvironmentMapper environmentMapper;

    /**
     * Creates the service.
     *
     * @param environmentRepository reactive environment repository
     * @param clock clock used for create and update timestamps
     * @param environmentMapper mapper between rows, domain records, and responses
     */
    public EnvironmentService(EnvironmentRepository environmentRepository, Clock clock,
            EnvironmentMapper environmentMapper) {
        this.environmentRepository = environmentRepository;
        this.clock = clock;
        this.environmentMapper = environmentMapper;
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
            Instant now = now();
            // Version zero marks the entity as new; it is stored as version one.
            EnvironmentEntity entity = new EnvironmentEntity(
                    ID_GENERATOR.generate(), request.name(), request.description(), now, now, 0L);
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
            Long expectedVersion = parseIfMatch(ifMatch);
            Mono<Environment> attempt = Mono.defer(() -> find(environmentId)).flatMap(current -> {
                if (expectedVersion != null && expectedVersion != current.version()) {
                    return Mono.error(new PreconditionFailedException());
                }
                return save(new EnvironmentEntity(environmentId, request.name(), request.description(),
                        current.createdAt(), now(), current.version()));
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
            Long expectedVersion = parseIfMatch(ifMatch);
            Mono<Long> deletion = expectedVersion == null
                    ? environmentRepository.removeById(environmentId)
                    : environmentRepository.deleteByIdAndVersion(environmentId, expectedVersion);
            return deletion.flatMap(deletedRows -> deletedRows > 0
                    ? Mono.<Void>empty()
                    : missingEnvironment(environmentId));
        });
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

    /** Current time at the database's microsecond precision, so responses match later reads. */
    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private <T> Mono<T> missingEnvironment(UUID environmentId) {
        return environmentRepository.existsById(environmentId)
                .flatMap(exists -> exists
                        ? Mono.<T>error(new PreconditionFailedException())
                        : Mono.<T>error(new EnvironmentNotFoundException(environmentId)));
    }

    @Nullable
    private static Long parseIfMatch(@Nullable String ifMatch) {
        if (ifMatch == null) {
            return null;
        }
        Matcher matcher = IF_MATCH_PATTERN.matcher(ifMatch);
        if (!matcher.matches()) {
            throw new PreconditionFailedException();
        }
        try {
            return Long.parseLong(matcher.group(1));
        } catch (NumberFormatException exception) {
            throw new PreconditionFailedException();
        }
    }
}
