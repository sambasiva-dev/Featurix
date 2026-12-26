package io.featurix;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Starts PostgreSQL containers and points the application's database environment variables at them.
 */
final class PostgresSupport {

    private PostgresSupport() {
    }

    static PostgreSQLContainer start() {
        PostgreSQLContainer container = new PostgreSQLContainer("postgres:16-alpine")
                .withDatabaseName("featurix")
                .withUsername("featurix")
                .withPassword("featurix");
        container.start();
        return container;
    }

    static void register(DynamicPropertyRegistry registry, PostgreSQLContainer container) {
        registry.add("FEATURIX_DB_HOST", container::getHost);
        registry.add("FEATURIX_DB_PORT", () -> container.getMappedPort(5432));
        registry.add("FEATURIX_DB_NAME", container::getDatabaseName);
        registry.add("FEATURIX_DB_USER", container::getUsername);
        registry.add("FEATURIX_DB_PASSWORD", container::getPassword);
    }
}
