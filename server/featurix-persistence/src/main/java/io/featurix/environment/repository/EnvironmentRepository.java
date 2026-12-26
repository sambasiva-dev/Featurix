package io.featurix.environment.repository;

import java.util.UUID;

import io.featurix.environment.entity.EnvironmentEntity;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * R2DBC repository for environment rows. {@code save} inserts an entity whose version is zero and otherwise updates
 * it, failing with an optimistic locking error when the stored version differs.
 */
public interface EnvironmentRepository extends ReactiveCrudRepository<EnvironmentEntity, UUID> {

    /**
     * Returns all environments ordered by name ascending.
     *
     * @return ordered environment rows
     */
    Flux<EnvironmentEntity> findAllByOrderByNameAsc();

    /**
     * Deletes the row with this identifier in one statement.
     *
     * @param id environment identifier
     * @return number of deleted rows
     */
    Mono<Long> removeById(UUID id);

    /**
     * Deletes the row only when it still has the given version. Needed because {@code delete(entity)} ignores the
     * version in Spring Data R2DBC.
     *
     * @param id environment identifier
     * @param version required current version
     * @return number of deleted rows
     */
    Mono<Long> deleteByIdAndVersion(UUID id, long version);
}
