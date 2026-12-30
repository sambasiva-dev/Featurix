package io.featurix.team;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import io.featurix.PersistenceTestApplication;
import io.featurix.environment.LiquibaseTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Shared harness of the team persistence tests: a migrated PostgreSQL, empty tables and row fixtures. */
@SpringBootTest(classes = PersistenceTestApplication.class)
abstract class TeamFixtureBase {

    /** One container for every subclass: Spring caches the context, whose URL names this container. */
    protected static final PostgreSQLContainer POSTGRES = LiquibaseTestSupport.startContainer();

    static {
        try {
            LiquibaseTestSupport.migrate(POSTGRES);
        } catch (Exception failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }

    @DynamicPropertySource
    static void r2dbcProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.r2dbc.url", () -> "r2dbc:postgresql://" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(5432) + "/" + POSTGRES.getDatabaseName());
        registry.add("spring.r2dbc.username", POSTGRES::getUsername);
        registry.add("spring.r2dbc.password", POSTGRES::getPassword);
    }

    @BeforeEach
    void emptyTables() throws SQLException {
        LiquibaseTestSupport.truncateAll(POSTGRES);
    }

    protected static UUID insertUser(String identity) throws SQLException {
        UUID id = UUID.randomUUID();
        execute("INSERT INTO users (id, identity, created_at, updated_at) VALUES ('" + id + "', '" + identity
                + "', now(), now())");
        return id;
    }

    protected static UUID insertRole(String name) throws SQLException {
        UUID id = UUID.randomUUID();
        execute("INSERT INTO roles (id, name, description, version, created_at, updated_at) VALUES ('" + id + "', '"
                + name + "', 'Fixture role', 1, now(), now())");
        return id;
    }

    protected static UUID insertEnvironment(String name) throws SQLException {
        UUID id = UUID.randomUUID();
        execute("INSERT INTO environments (id, name, description, version, created_at, updated_at) VALUES ('" + id
                + "', '" + name + "', 'Fixture', 1, now(), now())");
        return id;
    }

    protected static UUID insertWorkspace(String name) throws SQLException {
        UUID workflow = UUID.randomUUID();
        execute("INSERT INTO workflows (id, name, description, version, created_at, updated_at) VALUES ('" + workflow
                + "', 'Path " + workflow.toString().substring(24) + "', 'd', 1, now(), now())");
        UUID id = UUID.randomUUID();
        execute("INSERT INTO workspaces (id, name, description, default_workflow_id, version, created_at, updated_at)"
                + " VALUES ('" + id + "', '" + name + "', 'd', '" + workflow + "', 1, now(), now())");
        return id;
    }

    protected static void execute(String sql) throws SQLException {
        try (Connection connection = LiquibaseTestSupport.connection(POSTGRES);
                Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        }
    }

    protected static long count(String sql) throws SQLException {
        try (Connection connection = LiquibaseTestSupport.connection(POSTGRES);
                Statement statement = connection.createStatement();
                java.sql.ResultSet rs = statement.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }
}
