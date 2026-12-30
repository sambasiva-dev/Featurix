package io.featurix.user.repository;

import java.util.UUID;

import io.featurix.user.entity.AccessRow;
import io.featurix.user.entity.UserAssignmentRow;
import io.featurix.user.entity.UserEntity;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * R2DBC repository for users. Reads join assignments, role and environment names and the role's grants on the
 * assigned environment in one statement, so a user body comes from one snapshot. No SQL here enforces business rules;
 * the database constraints and the service do. The grants are joined on the assignment's own environment, so a role's
 * grants on any other environment never appear.
 */
public interface UserRepository extends ReactiveCrudRepository<UserEntity, UUID> {

    /** Shared projection: one row per grant, one row with null assignment columns for a user without assignments. */
    String JOINED_SELECT = """
            SELECT u.id AS user_id, u.identity, u.created_at, u.updated_at,
                   a.role_id, r.name AS role_name, a.environment_id, e.name AS environment_name, g.responsibility
            FROM users u
            LEFT JOIN user_role_assignments a ON a.user_id = u.id
            LEFT JOIN roles r ON r.id = a.role_id
            LEFT JOIN environments e ON e.id = a.environment_id
            LEFT JOIN role_grants g ON g.role_id = a.role_id AND g.environment_id = a.environment_id
            """;

    /**
     * Returns every user with its assignments, ordered by identity ignoring case, then identifier.
     *
     * @return one row per assigned grant, or one row per user without assignments
     */
    @Query(JOINED_SELECT + """
            ORDER BY lower(u.identity COLLATE "C"), u.id
            """)
    Flux<UserAssignmentRow> findAllJoined();

    /**
     * Returns one user with its assignments.
     *
     * @param userId user identifier
     * @return one row per assigned grant, empty when the user does not exist
     */
    @Query(JOINED_SELECT + """
            WHERE u.id = :userId
            ORDER BY lower(u.identity COLLATE "C"), u.id
            """)
    Flux<UserAssignmentRow> findJoinedById(UUID userId);

    /**
     * Finds what one identity may do: its user row, direct assignments and the assignments it holds through workspace
     * teams (rows carrying a workspace id), with the grants of the assigned roles on the assigned
     * environments. The identity is compared exactly, including letter case. An unknown identity returns no row.
     *
     * @param identity the token claim value, passed through unchanged
     * @return access rows, empty when no user has exactly that identity
     */
    @Query("""
            SELECT u.id AS user_id, a.role_id, a.environment_id, g.responsibility, NULL::uuid AS workspace_id
            FROM users u
            LEFT JOIN user_role_assignments a ON a.user_id = u.id
            LEFT JOIN role_grants g ON g.role_id = a.role_id AND g.environment_id = a.environment_id
            WHERE u.identity = :identity
            UNION ALL
            SELECT u.id AS user_id, t.role_id, t.environment_id, g.responsibility, t.workspace_id
            FROM users u
            JOIN workspace_team_assignments t ON t.user_id = u.id
            LEFT JOIN role_grants g ON g.role_id = t.role_id AND g.environment_id = t.environment_id
            WHERE u.identity = :identity
            """)
    Flux<AccessRow> findAccessRows(String identity);

    /**
     * Locks one user row until the surrounding transaction ends. Another writer of the same user waits; a foreign key
     * check from an assignment row takes the weaker key-share lock, which this lock does not block.
     *
     * @param id user identifier
     * @return the locked row, empty when the user does not exist
     */
    @Query("SELECT * FROM users WHERE id = :id FOR NO KEY UPDATE")
    Mono<UserEntity> lockById(UUID id);

    /**
     * Locks one user row in {@code FOR KEY SHARE} mode until the surrounding transaction ends. A team writer takes it
     * so a concurrent delete of the user waits, without blocking the user's own writers.
     *
     * @param id user identifier
     * @return the locked row, empty when the user does not exist
     */
    @Query("SELECT * FROM users WHERE id = :id FOR KEY SHARE")
    Mono<UserEntity> lockSharedById(UUID id);

    /**
     * Deletes the user row in one statement. Its assignments go with it through the foreign key cascade.
     *
     * @param id user identifier
     * @return number of deleted rows
     */
    Mono<Long> removeById(UUID id);
}
