package io.featurix;

import java.sql.Connection;
import java.sql.DriverManager;

import liquibase.Liquibase;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Restores the seeded database of a container by running the production changelog again: Liquibase drops every
 * object, then applies all changesets. No seed SQL is copied, so the restored ids, timestamps and versions are the
 * migration's own.
 */
final class SeedReset {

    private static final String MASTER_CHANGELOG = "db/changelog/db.changelog-master.yaml";

    private SeedReset() {
    }

    /**
     * Drops the public schema's objects and migrates the production changelog again.
     *
     * @param container running PostgreSQL container
     */
    static void restore(PostgreSQLContainer container) {
        try (Connection connection = DriverManager.getConnection(
                container.getJdbcUrl(), container.getUsername(), container.getPassword())) {
            Database database = DatabaseFactory.getInstance()
                    .findCorrectDatabaseImplementation(new JdbcConnection(connection));
            try (Liquibase liquibase = new Liquibase(MASTER_CHANGELOG, new ClassLoaderResourceAccessor(), database)) {
                liquibase.dropAll();
                liquibase.update();
            }
        } catch (Exception e) {
            throw new IllegalStateException("could not restore the seeded database", e);
        }
    }
}
