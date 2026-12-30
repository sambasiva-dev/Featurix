package io.featurix.user;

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
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Runs the production changelog against PostgreSQL and checks the user migration: the table shapes, the identity
 * rules, the primary key and foreign keys of assignments, the cascades, and the rollback. Every test starts from an
 * empty database.
 */
@Tag("integration")
class UserMigrationIT {

    private static final String DEV = "01a2afa5-ac00-7000-9573-f3341b7b3b4e";
    private static final String TEST = "01a2afa5-ac00-7001-a92d-4138eb8e064e";
    private static final String USER = "00000000-0000-7000-8000-0000000000a1";
    private static final String OTHER_USER = "00000000-0000-7000-8000-0000000000a2";
    private static final String NOW = "'2026-12-30T00:00:00Z'";

    /** Changesets 001 to 014: everything before the user migration. */
    private static final int BEFORE_USERS = 14;

    /** Changesets 015 and 016: the user migration. */
    private static final int USER_CHANGESETS = 2 + 1 + 1;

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
    }

    /** UAC-D-01: shape of users, blank and over-long identity refused, exact-match uniqueness. */
    @Test
    void usersTableHasTheDesignedShapeAndRefusesBadIdentities() throws Exception {
        LiquibaseTestSupport.migrate(container);

        assertEquals(List.of("id:uuid:NO", "identity:text:NO", "created_at:timestamp with time zone:NO",
                "updated_at:timestamp with time zone:NO"),
                rows("SELECT column_name || ':' || data_type || ':' || is_nullable FROM information_schema.columns"
                        + " WHERE table_name = 'users' ORDER BY ordinal_position"));
        assertEquals(0L, number("SELECT count(*) FROM information_schema.columns"
                + " WHERE table_name = 'users' AND column_name = 'version'"));

        assertEquals("23514", sqlState(insertUser(USER, "")));
        assertEquals("23514", sqlState(insertUser(USER, "   ")));
        assertEquals("23514", sqlState(insertUser(USER, "x".repeat(256))));
        execute(insertUser(USER, "x".repeat(255)));
        execute(insertUser(OTHER_USER, "  padded  "));
        assertEquals(List.of("  padded  "), rows("SELECT identity FROM users WHERE id = '" + OTHER_USER + "'"));

        assertEquals("23505", sqlState(insertUser("00000000-0000-7000-8000-0000000000a3", "x".repeat(255))));
        execute(insertUser("00000000-0000-7000-8000-0000000000a4", "X".repeat(255)));
        execute(insertUser("00000000-0000-7000-8000-0000000000a5", "padded"));
        assertEquals(4L, number("SELECT count(*) FROM users"));
    }

    /** UAC-D-02: triple primary key, foreign keys to user, role and environment. */
    @Test
    void assignmentsHaveATriplePrimaryKeyAndForeignKeys() throws Exception {
        LiquibaseTestSupport.migrate(container);
        execute(insertUser(USER, "u-1"));
        String developer = number("SELECT count(*) FROM roles") == 6L
                ? text("SELECT id::text FROM roles WHERE name = 'Developer'") : null;

        execute(assign(USER, developer, DEV));
        assertEquals("23505", sqlState(assign(USER, developer, DEV)));
        execute(assign(USER, developer, TEST));
        assertEquals("23503", sqlState(assign("00000000-0000-7000-8000-0000000000ff", developer, DEV)));
        assertEquals("23503", sqlState(assign(USER, "00000000-0000-7000-8000-0000000000fe", DEV)));
        assertEquals("23503", sqlState(assign(USER, developer, "00000000-0000-7000-8000-0000000000fd")));
        assertEquals(2L, number("SELECT count(*) FROM user_role_assignments"));
        assertEquals(List.of("user_id", "role_id", "environment_id"),
                rows("SELECT a.attname FROM pg_index i JOIN pg_attribute a ON a.attrelid = i.indrelid"
                        + " AND a.attnum = ANY (i.indkey) WHERE i.indrelid = 'user_role_assignments'::regclass"
                        + " AND i.indisprimary ORDER BY array_position(i.indkey::int[], a.attnum::int)"));
        assertEquals(List.of("ix_user_role_assignments_environment", "ix_user_role_assignments_role"),
                rows("SELECT indexname FROM pg_indexes WHERE tablename = 'user_role_assignments'"
                        + " AND indexname LIKE 'ix_%' ORDER BY indexname"));
    }

    /** UAC-D-03: each parent delete cascades its assignments only. */
    @Test
    void deletingAUserRoleOrEnvironmentCascadesItsAssignmentsOnly() throws Exception {
        LiquibaseTestSupport.migrate(container);
        execute(insertUser(USER, "u-1"));
        execute(insertUser(OTHER_USER, "u-2"));
        String developer = text("SELECT id::text FROM roles WHERE name = 'Developer'");
        String tester = text("SELECT id::text FROM roles WHERE name = 'Tester'");
        execute(assign(USER, developer, DEV));
        execute(assign(USER, tester, TEST));
        execute(assign(OTHER_USER, developer, DEV));
        execute(assign(OTHER_USER, developer, TEST));

        execute("DELETE FROM users WHERE id = '" + USER + "'");
        assertEquals(2L, number("SELECT count(*) FROM user_role_assignments"));
        assertEquals(2L, number("SELECT count(*) FROM user_role_assignments WHERE user_id = '" + OTHER_USER + "'"));

        execute("DELETE FROM workflow_steps WHERE environment_id = '" + TEST + "'");
        execute("DELETE FROM role_grants WHERE environment_id = '" + TEST + "'");
        execute("DELETE FROM environments WHERE id = '" + TEST + "'");
        assertEquals(List.of(DEV), rows("SELECT environment_id::text FROM user_role_assignments"));

        execute("DELETE FROM roles WHERE id = '" + developer + "'");
        assertEquals(0L, number("SELECT count(*) FROM user_role_assignments"));
        assertEquals(1L, number("SELECT count(*) FROM users"));
    }

    /** UAC-D-09: rolling back 016 then 015 drops both tables and leaves the earlier schema alone. */
    @Test
    void rollbackDropsAssignmentsThenUsers() throws Exception {
        LiquibaseTestSupport.migrate(container);
        execute(insertUser(USER, "u-1"));

        LiquibaseTestSupport.rollback(container, USER_CHANGESETS);

        assertEquals(0L, number("SELECT count(*) FROM information_schema.tables"
                + " WHERE table_name IN ('users', 'user_role_assignments')"));
        assertEquals(BEFORE_USERS + 0L, number("SELECT count(*) FROM databasechangelog"));
        assertEquals(6L, number("SELECT count(*) FROM roles"));
        assertEquals(4L, number("SELECT count(*) FROM environments"));
    }

    private static String insertUser(String id, String identity) {
        return "INSERT INTO users (id, identity, created_at, updated_at) VALUES ('" + id + "', '" + identity + "', "
                + NOW + ", " + NOW + ")";
    }

    private static String assign(String user, String role, String environment) {
        return "INSERT INTO user_role_assignments (user_id, role_id, environment_id) VALUES ('" + user + "', '" + role
                + "', '" + environment + "')";
    }

    private static String sqlState(String sql) {
        SQLException failure = assertThrows(SQLException.class, () -> execute(sql));
        return failure.getSQLState();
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
