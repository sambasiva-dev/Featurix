package io.featurix.environment;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

import liquibase.Contexts;
import liquibase.Liquibase;
import liquibase.LabelExpression;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Test support that runs the production Liquibase changelog against a Testcontainers PostgreSQL instance.
 *
 * <p>The helpers that apply or roll back a fixed number of changesets operate on the production master changelog, so
 * a test can stop the migration at a chosen changeset and resume it later.
 */
public final class LiquibaseTestSupport {

    public static final String POSTGRES_IMAGE = "postgres:16-alpine";
    public static final String MASTER_CHANGELOG = "db/changelog/db.changelog-master.yaml";

    private LiquibaseTestSupport() {
    }

    public static PostgreSQLContainer startContainer() {
        PostgreSQLContainer container = new PostgreSQLContainer(POSTGRES_IMAGE)
                .withDatabaseName("featurix")
                .withUsername("featurix")
                .withPassword("featurix");
        container.start();
        return container;
    }

    /**
     * Applies every pending changeset of the production changelog.
     *
     * @param container running PostgreSQL container
     * @throws Exception when Liquibase fails
     */
    public static void migrate(PostgreSQLContainer container) throws Exception {
        try (Connection connection = connection(container);
                Liquibase liquibase = new Liquibase(MASTER_CHANGELOG, new ClassLoaderResourceAccessor(),
                        database(connection))) {
            liquibase.update();
        }
    }

    /**
     * Applies the first pending changesets of the production changelog, up to the given count.
     *
     * @param container running PostgreSQL container
     * @param changeSetCount number of changesets to apply in changelog order, counted from the first
     * @throws Exception when Liquibase fails
     */
    public static void migrateTo(PostgreSQLContainer container, int changeSetCount) throws Exception {
        try (Connection connection = connection(container);
                Liquibase liquibase = new Liquibase(MASTER_CHANGELOG, new ClassLoaderResourceAccessor(),
                        database(connection))) {
            liquibase.update(changeSetCount, new Contexts(), new LabelExpression());
        }
    }

    /**
     * Rolls back the most recently applied changesets, newest first.
     *
     * @param container running PostgreSQL container
     * @param count number of applied changesets to roll back
     * @throws Exception when Liquibase fails
     */
    public static void rollback(PostgreSQLContainer container, int count) throws Exception {
        try (Connection connection = connection(container);
                Liquibase liquibase = new Liquibase(MASTER_CHANGELOG, new ClassLoaderResourceAccessor(),
                        database(connection))) {
            liquibase.rollback(count, new Contexts(), new LabelExpression());
        }
    }

    /**
     * Drops every object in the public schema, including the Liquibase tracking tables, so the next migration starts
     * from an empty database.
     *
     * @param container running PostgreSQL container
     * @throws Exception when Liquibase fails
     */
    public static void dropAll(PostgreSQLContainer container) throws Exception {
        try (Connection connection = connection(container);
                Liquibase liquibase = new Liquibase(MASTER_CHANGELOG, new ClassLoaderResourceAccessor(),
                        database(connection))) {
            liquibase.dropAll();
        }
    }

    /**
     * Empties the application tables (roles, workspaces, workflows, environments; role grants and workflow steps go
     * through the foreign keys) in one statement, without re-seeding them. {@code TRUNCATE} bypasses the Admin row
     * trigger.
     *
     * @param container running PostgreSQL container
     * @throws SQLException when the statement fails
     */
    public static void truncateAll(PostgreSQLContainer container) throws SQLException {
        try (Connection connection = connection(container);
                Statement statement = connection.createStatement()) {
            statement.execute("TRUNCATE TABLE users, roles, workspaces, workflows, environments CASCADE");
        }
    }

    public static Connection connection(PostgreSQLContainer container) throws SQLException {
        return DriverManager.getConnection(container.getJdbcUrl(), container.getUsername(), container.getPassword());
    }

    private static Database database(Connection connection) throws Exception {
        return DatabaseFactory.getInstance()
                .findCorrectDatabaseImplementation(new JdbcConnection(connection));
    }
}
