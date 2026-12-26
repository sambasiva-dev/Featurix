package io.featurix.environment;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

import liquibase.Liquibase;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Test support that runs the production Liquibase changelog against a Testcontainers PostgreSQL instance.
 */
final class LiquibaseTestSupport {

    static final String POSTGRES_IMAGE = "postgres:16-alpine";
    static final String MASTER_CHANGELOG = "db/changelog/db.changelog-master.yaml";

    private LiquibaseTestSupport() {
    }

    static PostgreSQLContainer startContainer() {
        PostgreSQLContainer container = new PostgreSQLContainer(POSTGRES_IMAGE)
                .withDatabaseName("featurix")
                .withUsername("featurix")
                .withPassword("featurix");
        container.start();
        return container;
    }

    static void migrate(PostgreSQLContainer container) throws Exception {
        try (Connection connection = connection(container);
                Liquibase liquibase = new Liquibase(MASTER_CHANGELOG, new ClassLoaderResourceAccessor(),
                        database(connection))) {
            liquibase.update();
        }
    }

    static Connection connection(PostgreSQLContainer container) throws SQLException {
        return DriverManager.getConnection(container.getJdbcUrl(), container.getUsername(), container.getPassword());
    }

    private static Database database(Connection connection) throws Exception {
        return DatabaseFactory.getInstance()
                .findCorrectDatabaseImplementation(new JdbcConnection(connection));
    }
}
