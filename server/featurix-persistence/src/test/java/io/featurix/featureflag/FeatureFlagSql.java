package io.featurix.featureflag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import io.featurix.environment.LiquibaseTestSupport;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Raw JDBC helpers for the feature flag persistence tests. Each statement runs on its own connection against the given
 * container. Nothing here is mocked: the statements reach the migrated PostgreSQL schema directly.
 */
final class FeatureFlagSql {

    /** The seeded Standard Release workflow, used as the default workflow of fixture workspaces. */
    static final String STANDARD_RELEASE_ID = "01a2b0c4-5b00-7fd4-b857-804c0e29542d";

    /** The Global workspace identifier, seeded by the migration. */
    static final String GLOBAL_ID = "01a2b0c4-5b00-7001-9c42-2b6e8d14f0a7";

    /** The seeded Dev environment, the default environment of fixture flags. */
    static final String DEV_ID = "01a2afa5-ac00-7000-9573-f3341b7b3b4e";

    /** A valid BOOLEAN value. */
    static final String BOOLEAN_JSON = "{\"enabled\": true}";

    private final PostgreSQLContainer container;

    FeatureFlagSql(PostgreSQLContainer container) {
        this.container = container;
    }

    /**
     * Inserts a user workspace with the seeded Standard Release as its default workflow.
     *
     * @param name workspace name, valid under the workspace rules
     * @return the new workspace identifier
     * @throws SQLException when the insert fails
     */
    UUID insertWorkspace(String name) throws SQLException {
        UUID id = UUID.randomUUID();
        try (Connection connection = LiquibaseTestSupport.connection(container);
                PreparedStatement statement = connection.prepareStatement("""
                        INSERT INTO workspaces (id, name, description, default_workflow_id, version, created_at,
                                                updated_at)
                        VALUES (?, ?, 'Fixture team', ?, 1, now(), now())
                        """)) {
            statement.setObject(1, id);
            statement.setString(2, name);
            statement.setObject(3, UUID.fromString(STANDARD_RELEASE_ID));
            statement.executeUpdate();
        }
        return id;
    }

    /**
     * Inserts one feature flag row in the Dev environment (created when a test emptied the environments), with the
     * database defaults for status and version.
     *
     * @param id flag identifier
     * @param workspace owning workspace
     * @param name stored name
     * @param description stored description
     * @param type stored type name
     * @param json stored value text, cast to jsonb
     * @throws SQLException when the insert fails
     */
    void insertFlag(UUID id, UUID workspace, String name, String description, String type, String json)
            throws SQLException {
        ensureDev();
        insertFlagIn(id, workspace, UUID.fromString(DEV_ID), name, description, type, json);
    }

    /**
     * Makes sure the seeded Dev environment exists, for tests that emptied the environments table.
     *
     * @throws SQLException when the insert fails
     */
    void ensureDev() throws SQLException {
        execute("INSERT INTO environments (id, name, description, version, created_at, updated_at) VALUES ('"
                + DEV_ID + "', 'Dev', 'Fixture', 1, now(), now()) ON CONFLICT DO NOTHING");
    }

    /**
     * Inserts one feature flag row in a given environment, with the database defaults for status and version.
     *
     * @param id flag identifier
     * @param workspace owning workspace
     * @param environment environment of the flag
     * @param name stored name
     * @param description stored description
     * @param type stored type name
     * @param json stored value text, cast to jsonb
     * @throws SQLException when the insert fails
     */
    void insertFlagIn(UUID id, UUID workspace, UUID environment, String name, String description, String type,
            String json) throws SQLException {
        try (Connection connection = LiquibaseTestSupport.connection(container);
                PreparedStatement statement = connection.prepareStatement("""
                        INSERT INTO feature_flags (id, workspace_id, environment_id, name, description, type, value,
                                                   created_at, updated_at)
                        VALUES (?, ?, ?, ?, ?, ?, CAST(? AS jsonb), now(), now())
                        """)) {
            statement.setObject(1, id);
            statement.setObject(2, workspace);
            statement.setObject(3, environment);
            statement.setString(4, name);
            statement.setString(5, description);
            statement.setString(6, type);
            statement.setString(7, json);
            statement.executeUpdate();
        }
    }

    /**
     * Inserts an environment with a fresh identifier.
     *
     * @param name environment name
     * @return the new environment identifier
     * @throws SQLException when the insert fails
     */
    UUID insertEnvironment(String name) throws SQLException {
        UUID id = UUID.randomUUID();
        execute("INSERT INTO environments (id, name, description, version, created_at, updated_at) VALUES ('" + id
                + "', '" + name + "', 'Fixture', 1, now(), now())");
        return id;
    }

    /**
     * Inserts one share row.
     *
     * @param flag shared flag identifier
     * @param workspace workspace the flag is shared into
     * @param position zero-based position in the share list
     * @throws SQLException when the insert fails
     */
    void insertShare(UUID flag, UUID workspace, int position) throws SQLException {
        try (Connection connection = LiquibaseTestSupport.connection(container);
                PreparedStatement statement = connection.prepareStatement("""
                        INSERT INTO feature_flag_shares (feature_flag_id, workspace_id, position)
                        VALUES (?, ?, ?)
                        """)) {
            statement.setObject(1, flag);
            statement.setObject(2, workspace);
            statement.setInt(3, position);
            statement.executeUpdate();
        }
    }

    /**
     * Runs one statement that changes data.
     *
     * @param sql statement text, with literal values only
     * @throws SQLException when the statement fails
     */
    void execute(String sql) throws SQLException {
        try (Connection connection = LiquibaseTestSupport.connection(container);
                Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        }
    }

    /**
     * Reads the first column of each row of a query.
     *
     * @param sql query text, with literal values only
     * @return the first column as text, one entry per row
     * @throws SQLException when the query fails
     */
    List<String> rows(String sql) throws SQLException {
        List<String> values = new ArrayList<>();
        try (Connection connection = LiquibaseTestSupport.connection(container);
                Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery(sql)) {
            while (result.next()) {
                values.add(result.getString(1));
            }
        }
        return values;
    }

    /**
     * Returns the count of rows a query yields as a single number.
     *
     * @param sql query text returning one count
     * @return the count
     * @throws SQLException when the query fails
     */
    long count(String sql) throws SQLException {
        return Long.parseLong(rows(sql).get(0));
    }

    /**
     * Asserts that a failure carries the expected SQLSTATE and names the expected constraint.
     *
     * @param failure the database failure
     * @param sqlState expected SQLSTATE
     * @param constraint expected constraint name in the message
     */
    static void assertFailure(SQLException failure, String sqlState, String constraint) {
        assertEquals(sqlState, failure.getSQLState());
        assertTrue(failure.getMessage().contains(constraint), failure.getMessage());
    }
}
