package io.featurix.team;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import io.featurix.environment.LiquibaseTestSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Migration 008: shape, keys, the Admin check, the indexes, no data migration, rollback and the cascades. */
@Tag("integration")
class WorkspaceTeamMigrationIT {

    private static final String ADMIN = "fb7de667-1ce0-42a8-9cf3-1f6b48bde174";
    private static final String DEV = "01a2afa5-ac00-7000-9573-f3341b7b3b4e";
    private static final String TEST = "01a2afa5-ac00-7001-a92d-4138eb8e064e";
    private static final String USER = "00000000-0000-7000-8000-0000000000a1";
    private static final String USER_2 = "00000000-0000-7000-8000-0000000000a2";
    private static final String ROLE = "00000000-0000-7000-8000-0000000000b1";
    private static final String WORKSPACE = "00000000-0000-7000-8000-0000000000c1";
    private static final String WORKSPACE_2 = "00000000-0000-7000-8000-0000000000c2";
    private static final String SCRATCH = "00000000-0000-7000-8000-0000000000e1";
    private static final String NOW = "'2026-12-30T00:00:00Z'";

    private static PostgreSQLContainer container;

    @BeforeAll
    static void startDatabase() {
        container = LiquibaseTestSupport.startContainer();
    }

    @AfterAll
    static void stopDatabase() {
        if (container != null) {
            container.stop();
        }
    }

    @BeforeEach
    void freshDatabase() throws Exception {
        LiquibaseTestSupport.dropAll(container);
        LiquibaseTestSupport.migrate(container);
        execute("INSERT INTO users (id, identity, created_at, updated_at) VALUES ('" + USER + "', 'u1', " + NOW + ", "
                + NOW + "), ('" + USER_2 + "', 'u2', " + NOW + ", " + NOW + ")");
        execute("INSERT INTO environments (id, name, description, version, created_at, updated_at) VALUES ('" + SCRATCH
                + "', 'Scratch', 'd', 1, " + NOW + ", " + NOW + ")");
        execute("INSERT INTO roles (id, name, description, version, created_at, updated_at) VALUES ('" + ROLE
                + "', 'Developer2', 'd', 1, " + NOW + ", " + NOW + ")");
        execute("INSERT INTO workspaces (id, name, description, default_workflow_id, version, created_at, updated_at)"
                + " SELECT '" + WORKSPACE + "', 'Payments team', 'd', default_workflow_id, 1, " + NOW + ", " + NOW
                + " FROM workspaces WHERE name = 'Global'");
        execute("INSERT INTO workspaces (id, name, description, default_workflow_id, version, created_at, updated_at)"
                + " SELECT '" + WORKSPACE_2 + "', 'Search team', 'd', default_workflow_id, 1, " + NOW + ", " + NOW
                + " FROM workspaces WHERE name = 'Global'");
    }

    private static String team(String workspace, String user, String role, String environment) {
        return "INSERT INTO workspace_team_assignments (workspace_id, user_id, role_id, environment_id) VALUES ('"
                + workspace + "', '" + user + "', '" + role + "', '" + environment + "')";
    }

    @Test
    @DisplayName("WST-D-01 shape, composite key, foreign keys, Admin check, indexes, no data migrated")
    void shapeKeysAndChecks() throws Exception {
        assertEquals(List.of("workspace_id:uuid:NO", "user_id:uuid:NO", "role_id:uuid:NO", "environment_id:uuid:NO"),
                rows("SELECT column_name || ':' || data_type || ':' || is_nullable FROM information_schema.columns"
                        + " WHERE table_name = 'workspace_team_assignments' ORDER BY ordinal_position"));
        assertEquals(0L, number("SELECT count(*) FROM workspace_team_assignments"));

        execute(team(WORKSPACE, USER, ROLE, DEV));
        assertEquals("23505", sqlState(team(WORKSPACE, USER, ROLE, DEV)));
        execute(team(WORKSPACE_2, USER, ROLE, DEV));
        execute(team(WORKSPACE, USER_2, ROLE, DEV));
        execute(team(WORKSPACE, USER, ROLE, TEST));
        String unknown = "00000000-0000-7000-8000-0000000000ff";
        assertEquals("23503", sqlState(team(unknown, USER, ROLE, DEV)));
        assertEquals("23503", sqlState(team(WORKSPACE, unknown, ROLE, DEV)));
        assertEquals("23503", sqlState(team(WORKSPACE, USER, unknown, DEV)));
        assertEquals("23503", sqlState(team(WORKSPACE, USER, ROLE, unknown)));
        assertEquals("23514", sqlState(team(WORKSPACE, USER, ADMIN, DEV)));

        assertEquals(List.of("ix_workspace_team_assignments_environment", "ix_workspace_team_assignments_role",
                "ix_workspace_team_assignments_user"),
                rows("SELECT indexname FROM pg_indexes WHERE tablename = 'workspace_team_assignments'"
                        + " AND indexname LIKE 'ix_%' ORDER BY indexname"));
    }

    @Test
    @DisplayName("WST-D-02 each parent delete removes exactly its team rows")
    void parentDeletesCascade() throws Exception {
        seedFour();
        execute("DELETE FROM workspaces WHERE id = '" + WORKSPACE_2 + "'");
        assertEquals(3L, number("SELECT count(*) FROM workspace_team_assignments"));
        execute("DELETE FROM users WHERE id = '" + USER_2 + "'");
        assertEquals(2L, number("SELECT count(*) FROM workspace_team_assignments"));
        execute("DELETE FROM environments WHERE id = '" + SCRATCH + "'");
        assertEquals(1L, number("SELECT count(*) FROM workspace_team_assignments"));
        execute("DELETE FROM roles WHERE id = '" + ROLE + "'");
        assertEquals(0L, number("SELECT count(*) FROM workspace_team_assignments"));
    }

    @Test
    @DisplayName("WST-D-02 a refused environment delete keeps the team rows and names a feature_flags key")
    void refusedDeleteKeepsRows() throws Exception {
        execute(team(WORKSPACE, USER, ROLE, DEV));
        execute("INSERT INTO feature_flags (id, name, description, workspace_id, environment_id, type, value, status,"
                + " version, created_at, updated_at) VALUES ('00000000-0000-7000-8000-0000000000d1', 'F-ONE', 'd', '"
                + WORKSPACE + "', '" + DEV + "', 'BOOLEAN', '{\"enabled\":true}'::jsonb, false, 1, " + NOW + ", " + NOW
                + ")");

        String state = sqlState("DELETE FROM environments WHERE id = '" + DEV + "'");

        assertEquals("23503", state);
        assertEquals(1L, number("SELECT count(*) FROM workspace_team_assignments"));
        assertEquals("23503", sqlState("DELETE FROM workspaces WHERE id = '" + WORKSPACE + "'"));
        assertEquals(1L, number("SELECT count(*) FROM workspace_team_assignments"));
    }

    @Test
    @DisplayName("WST-D-03 rollback drops the table, migrate runs again, ids continue 017 to 018")
    void rollbackAndRemigrate() throws Exception {
        execute(team(WORKSPACE, USER, ROLE, DEV));

        LiquibaseTestSupport.rollback(container, 1);

        assertEquals(0L, number("SELECT count(*) FROM information_schema.tables WHERE table_name ="
                + " 'workspace_team_assignments'"));
        assertEquals("017-place-feature-flags-in-environments",
                text("SELECT id FROM databasechangelog ORDER BY orderexecuted DESC LIMIT 1"));
        LiquibaseTestSupport.migrate(container);
        assertEquals("018-create-workspace-team-assignments",
                text("SELECT id FROM databasechangelog ORDER BY orderexecuted DESC LIMIT 1"));
        assertEquals(0L, number("SELECT count(*) FROM workspace_team_assignments"));
    }

    private void seedFour() throws Exception {
        execute(team(WORKSPACE, USER, ROLE, DEV));
        execute(team(WORKSPACE_2, USER, ROLE, DEV));
        execute(team(WORKSPACE, USER_2, ROLE, DEV));
        execute(team(WORKSPACE, USER, ROLE, SCRATCH));
    }

    private static String sqlState(String sql) {
        assertThrows(SQLException.class, () -> execute(sql));
        try {
            execute(sql);
            return "none";
        } catch (SQLException e) {
            return e.getSQLState();
        }
    }

    private static void execute(String sql) throws SQLException {
        try (Connection connection = LiquibaseTestSupport.connection(container);
                Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        }
    }

    private static long number(String sql) throws SQLException {
        return Long.parseLong(text(sql));
    }

    private static String text(String sql) throws SQLException {
        List<String> values = rows(sql);
        assertFalse(values.isEmpty(), "no row for: " + sql);
        return values.get(0);
    }

    private static List<String> rows(String sql) throws SQLException {
        List<String> values = new ArrayList<>();
        try (Connection connection = LiquibaseTestSupport.connection(container);
                PreparedStatement statement = connection.prepareStatement(sql);
                ResultSet resultSet = statement.executeQuery()) {
            while (resultSet.next()) {
                values.add(resultSet.getString(1));
            }
        }
        return values;
    }
}
