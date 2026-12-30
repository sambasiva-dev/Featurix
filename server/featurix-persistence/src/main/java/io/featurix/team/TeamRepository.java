package io.featurix.team;

import java.util.UUID;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

/**
 * Reads one workspace's team in a single statement. No rule lives here: the rows are facts, and the caller decides
 * what an empty result or a single all-null row means.
 */
@Component
public class TeamRepository {

    private final DatabaseClient databaseClient;

    /**
     * Creates the repository.
     *
     * @param databaseClient reactive database client used for the read
     */
    public TeamRepository(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    /**
     * Reads the workspace and its team assignments with the current user identity, role name and environment name.
     * Rows are ordered by identity (binary order, ignoring case), user id, role name (same ordering) and environment
     * name.
     *
     * @param workspaceId workspace identifier
     * @return no row for an unknown workspace, one all-null row for an empty team, otherwise one row per assignment
     */
    public Flux<TeamRow> findByWorkspaceId(UUID workspaceId) {
        return databaseClient.sql("""
                SELECT w.id AS workspace_id, u.id AS user_id, u.identity, r.id AS role_id, r.name AS role_name,
                       e.id AS environment_id, e.name AS environment_name
                FROM workspaces w
                LEFT JOIN workspace_team_assignments t ON t.workspace_id = w.id
                LEFT JOIN users u ON u.id = t.user_id
                LEFT JOIN roles r ON r.id = t.role_id
                LEFT JOIN environments e ON e.id = t.environment_id
                WHERE w.id = :workspaceId
                ORDER BY lower(u.identity COLLATE "C"), u.id, lower(r.name COLLATE "C"), e.name
                """)
                .bind("workspaceId", workspaceId)
                .map((row, metadata) -> new TeamRow(
                        row.get("workspace_id", UUID.class),
                        row.get("user_id", UUID.class),
                        row.get("identity", String.class),
                        row.get("role_id", UUID.class),
                        row.get("role_name", String.class),
                        row.get("environment_id", UUID.class),
                        row.get("environment_name", String.class)))
                .all();
    }
}
