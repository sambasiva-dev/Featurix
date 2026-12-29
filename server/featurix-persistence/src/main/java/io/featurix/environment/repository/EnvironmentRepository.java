package io.featurix.environment.repository;

import java.util.Collection;
import java.util.UUID;

import io.featurix.environment.entity.EnvironmentEntity;
import org.springframework.data.r2dbc.repository.Query;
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

    /**
     * Locks the environment rows with these identifiers until the surrounding transaction ends. A concurrent delete
     * of one of them waits, and a concurrent delete that already committed is not returned. Rows come back in
     * identifier order, which gives every writer the same lock order.
     *
     * @param ids environment identifiers
     * @return locked rows that exist
     */
    @Query("SELECT * FROM environments WHERE id IN (:ids) ORDER BY id FOR KEY SHARE")
    Flux<EnvironmentEntity> lockAllByIdIn(Collection<UUID> ids);

    /**
     * Locks every environment row in shared key mode until the surrounding transaction ends. A concurrent delete of
     * an environment waits, and a delete that already committed is not returned. Rows come back in identifier order,
     * the same lock order {@link #lockAllByIdIn} uses.
     *
     * @return every locked environment row
     */
    @Query("SELECT * FROM environments ORDER BY id FOR KEY SHARE")
    Flux<EnvironmentEntity> lockAll();
}
