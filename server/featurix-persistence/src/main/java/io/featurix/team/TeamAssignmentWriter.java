package io.featurix.team;

import java.util.UUID;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * Writes {@code workspace_team_assignments} rows with explicit statements, as user assignments are written. Every
 * method returns the number of rows touched, which is how the caller tells a change from a no-op. Statements run in
 * the caller's transaction.
 */
@Component
public class TeamAssignmentWriter {

    private final DatabaseClient databaseClient;

    /**
     * Creates the writer.
     *
     * @param databaseClient reactive database client used for the statements
     */
    public TeamAssignmentWriter(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    /**
     * Inserts one team assignment unless the workspace's team already holds it.
     *
     * @param workspaceId workspace identifier
     * @param userId user identifier
     * @param roleId role identifier
     * @param environmentId environment identifier
     * @return 1 when the assignment was added, 0 when the team already held it
     */
    public Mono<Long> insert(UUID workspaceId, UUID userId, UUID roleId, UUID environmentId) {
        return databaseClient.sql("""
                INSERT INTO workspace_team_assignments (workspace_id, user_id, role_id, environment_id)
                VALUES (:workspaceId, :userId, :roleId, :environmentId)
                ON CONFLICT DO NOTHING
                """)
                .bind("workspaceId", workspaceId)
                .bind("userId", userId)
                .bind("roleId", roleId)
                .bind("environmentId", environmentId)
                .fetch()
                .rowsUpdated();
    }

    /**
     * Deletes one team assignment.
     *
     * @param workspaceId workspace identifier
     * @param userId user identifier
     * @param roleId role identifier
     * @param environmentId environment identifier
     * @return 1 when the assignment was removed, 0 when the team did not hold it
     */
    public Mono<Long> delete(UUID workspaceId, UUID userId, UUID roleId, UUID environmentId) {
        return databaseClient.sql("""
                DELETE FROM workspace_team_assignments
                WHERE workspace_id = :workspaceId AND user_id = :userId AND role_id = :roleId
                  AND environment_id = :environmentId
                """)
                .bind("workspaceId", workspaceId)
                .bind("userId", userId)
                .bind("roleId", roleId)
                .bind("environmentId", environmentId)
                .fetch()
                .rowsUpdated();
    }
}
