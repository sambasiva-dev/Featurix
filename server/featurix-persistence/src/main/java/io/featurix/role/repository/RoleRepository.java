package io.featurix.role.repository;

import java.util.UUID;

import io.featurix.role.entity.RoleEntity;
import io.featurix.role.entity.RoleGrantRow;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * R2DBC repository for roles. Reads join the grants and the environments in one statement, so a role, its version and
 * the current environment names come from one snapshot. No SQL here enforces business rules; the database constraints
 * and the service do.
 */
public interface RoleRepository extends ReactiveCrudRepository<RoleEntity, UUID> {

    /** Shared projection: one row per grant, one row with null grant columns for a role without grants. */
    String JOINED_SELECT = """
            SELECT r.id AS role_id, r.name, r.description, r.created_at, r.updated_at, r.version,
                   g.responsibility, g.environment_id, e.name AS environment_name
            FROM roles r
            LEFT JOIN role_grants g ON g.role_id = r.id
            LEFT JOIN environments e ON e.id = g.environment_id
            """;

    /**
     * Returns every role with its grants, ordered by role name ignoring case, then identifier.
     *
     * @return one row per grant, or one row per role without grants
     */
    @Query(JOINED_SELECT + """
            ORDER BY lower(r.name COLLATE "C"), r.id
            """)
    Flux<RoleGrantRow> findAllJoined();

    /**
     * Returns one role with its grants.
     *
     * @param roleId role identifier
     * @return one row per grant, empty when the role does not exist
     */
    @Query(JOINED_SELECT + """
            WHERE r.id = :roleId
            ORDER BY lower(r.name COLLATE "C"), r.id
            """)
    Flux<RoleGrantRow> findJoinedById(UUID roleId);

    /**
     * Locks one role row until the surrounding transaction ends. Another writer of the same role, and a delete of it,
     * waits. A foreign key check from a grant row takes the weaker key-share lock, which this lock does not block.
     *
     * @param id role identifier
     * @return the locked row, empty when the role does not exist
     */
    @Query("SELECT * FROM roles WHERE id = :id FOR NO KEY UPDATE")
    Mono<RoleEntity> lockById(UUID id);

    /**
     * Locks one role row in shared key mode until the surrounding transaction ends. It blocks a delete of the role and
     * lets other shared locks and non-key updates through, so assignments of one role can be added concurrently.
     *
     * @param id role identifier
     * @return the locked row, empty when the role does not exist
     */
    @Query("SELECT * FROM roles WHERE id = :id FOR KEY SHARE")
    Mono<RoleEntity> lockSharedById(UUID id);

    /**
     * Deletes the role row in one statement. The grants of the role go with it through the foreign key cascade.
     *
     * @param id role identifier
     * @return number of deleted rows
     */
    Mono<Long> removeById(UUID id);

    /**
     * Deletes the role only when it still has the given version. Needed because {@code delete(entity)} ignores the
     * version in Spring Data R2DBC.
     *
     * @param id role identifier
     * @param version required current version
     * @return number of deleted rows
     */
    Mono<Long> deleteByIdAndVersion(UUID id, long version);
}
