package io.featurix.user.repository;

import java.util.UUID;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * Writes {@code user_role_assignments} rows. The table has a composite key and no R2DBC entity, so assignments are
 * written with explicit statements, as role grants are. Every method returns the number of rows the statement
 * touched, which is the signal the caller uses to tell a change from a no-op. Statements run in the caller's
 * transaction.
 */
@Component
public class AssignmentWriter {

    private final DatabaseClient databaseClient;

    /**
     * Creates the writer.
     *
     * @param databaseClient reactive database client used for the statements
     */
    public AssignmentWriter(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    /**
     * Inserts one assignment unless the user already holds it.
     *
     * @param userId user identifier
     * @param roleId role identifier
     * @param environmentId environment identifier
     * @return 1 when the assignment was added, 0 when the user already held it
     */
    public Mono<Long> insert(UUID userId, UUID roleId, UUID environmentId) {
        return databaseClient.sql("""
                INSERT INTO user_role_assignments (user_id, role_id, environment_id)
                VALUES (:userId, :roleId, :environmentId)
                ON CONFLICT DO NOTHING
                """)
                .bind("userId", userId)
                .bind("roleId", roleId)
                .bind("environmentId", environmentId)
                .fetch()
                .rowsUpdated();
    }

    /**
     * Deletes one assignment.
     *
     * @param userId user identifier
     * @param roleId role identifier
     * @param environmentId environment identifier
     * @return 1 when the assignment was removed, 0 when the user did not hold it
     */
    public Mono<Long> delete(UUID userId, UUID roleId, UUID environmentId) {
        return databaseClient.sql("""
                DELETE FROM user_role_assignments
                WHERE user_id = :userId AND role_id = :roleId AND environment_id = :environmentId
                """)
                .bind("userId", userId)
                .bind("roleId", roleId)
                .bind("environmentId", environmentId)
                .fetch()
                .rowsUpdated();
    }
}
