package io.featurix.featureflag;

import static io.featurix.featureflag.FeatureFlagSql.BOOLEAN_JSON;
import static io.featurix.featureflag.FeatureFlagSql.DEV_ID;
import static io.featurix.featureflag.FeatureFlagSql.assertFailure;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

import io.featurix.environment.LiquibaseTestSupport;
import liquibase.exception.LiquibaseException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Migration 007 (changeset 017): existing flags move to the seeded Dev environment, the precondition stops the
 * migration when they would have no home, the owned-name key gains the environment, and the rollback restores the
 * old key. Every test starts from an empty database.
 */
@Tag("integration")
class FeatureFlagEnvironmentMigrationIT {

    /** Changesets up to and including 016: everything before the flag environment migration. */
    private static final int BEFORE_FLAG_ENVIRONMENT = 16;

    private static PostgreSQLContainer container;
    private FeatureFlagSql sql;

    @BeforeAll
    static void startDatabase() {
        container = LiquibaseTestSupport.startContainer();
    }

    @AfterAll
    static void stopDatabase() {
        container.stop();
    }

    @BeforeEach
    void freshDatabase() throws Exception {
        LiquibaseTestSupport.dropAll(container);
        LiquibaseTestSupport.migrateTo(container, BEFORE_FLAG_ENVIRONMENT);
        sql = new FeatureFlagSql(container);
    }

    /** Removes Dev although the seeded workflow still uses it, as an operator with full rights could. */
    private void removeDev() throws SQLException {
        sql.execute("SET session_replication_role = replica; DELETE FROM environments WHERE id = '" + DEV_ID + "'");
    }

    private UUID insertOldFlag(String name) throws SQLException {
        UUID workspace = sql.insertWorkspace("Payments team");
        UUID flag = UUID.randomUUID();
        sql.execute("INSERT INTO feature_flags (id, workspace_id, name, description, type, value, version,"
                + " created_at, updated_at) VALUES ('" + flag + "', '" + workspace + "', '" + name
                + "', 'Old flag', 'BOOLEAN', '{\"enabled\": true}', 3, '2026-01-02T03:04:05Z',"
                + " '2026-02-03T04:05:06Z')");
        return flag;
    }

    /** UAC-FLG-45: a flag written before the migration ends in Dev with everything else unchanged. */
    @Test
    void anExistingFlagMovesToDevAndNothingElseChanges() throws Exception {
        UUID flag = insertOldFlag("PAYMENTS-API");

        LiquibaseTestSupport.migrate(container);

        assertEquals(List.of(DEV_ID), sql.rows("SELECT environment_id::text FROM feature_flags WHERE id = '" + flag
                + "'"));
        assertEquals(List.of("3|PAYMENTS-API|2026-01-02T03:04:05Z|2026-02-03T04:05:06Z|{\"enabled\": true}"),
                sql.rows("SELECT version || '|' || name || '|' || to_char(created_at AT TIME ZONE 'UTC',"
                        + " 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"') || '|' || to_char(updated_at AT TIME ZONE 'UTC',"
                        + " 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"') || '|' || value::text FROM feature_flags"));
    }

    /** UAC-D-05: flags exist and Dev is gone, so the migration stops and changes nothing. */
    @Test
    void flagsWithoutDevHaltTheMigrationAndChangeNothing() throws Exception {
        UUID flag = insertOldFlag("PAYMENTS-API");
        removeDev();

        LiquibaseException halt = assertThrows(LiquibaseException.class,
                () -> LiquibaseTestSupport.migrate(container));

        String message = halt.getMessage();
        assertTrue(message.contains("Dev"), message);
        assertTrue(message.contains("Nothing was changed"), message);
        assertEquals(1L, sql.count("SELECT count(*) FROM pg_indexes WHERE indexname = 'ux_feature_flags_workspace_name'"));
        assertEquals(0L, sql.count("SELECT count(*) FROM information_schema.columns WHERE table_name = 'feature_flags'"
                + " AND column_name = 'environment_id'"));
        assertEquals(List.of(flag.toString()), sql.rows("SELECT id FROM feature_flags"));
    }

    /** UAC-D-06: no flags and no Dev is fine. */
    @Test
    void noFlagsAndNoDevMigratesCleanly() throws Exception {
        removeDev();

        LiquibaseTestSupport.migrate(container);

        assertEquals(0L, sql.count("SELECT count(*) FROM feature_flags"));
        assertEquals(1L, sql.count("SELECT count(*) FROM pg_indexes WHERE indexname = 'ix_feature_flags_environment'"));
    }

    /** UAC-D-07: the old key is gone, the new key and the foreign key are in force, and the column is required. */
    @Test
    void theNewKeyTheForeignKeyAndNotNullAreInForce() throws Exception {
        LiquibaseTestSupport.migrate(container);
        UUID workspace = sql.insertWorkspace("Search team");
        UUID test = sql.insertEnvironment("Staging");
        UUID dev = UUID.fromString(DEV_ID);
        sql.insertFlagIn(UUID.randomUUID(), workspace, dev, "PAYMENTS-API", "In Dev", "BOOLEAN", BOOLEAN_JSON);

        sql.insertFlagIn(UUID.randomUUID(), workspace, test, "PAYMENTS-API", "In Staging", "BOOLEAN", BOOLEAN_JSON);
        assertFailure(assertThrows(SQLException.class, () -> sql.insertFlagIn(UUID.randomUUID(), workspace, dev,
                "PAYMENTS-API", "Again in Dev", "BOOLEAN", BOOLEAN_JSON)), "23505",
                "ux_feature_flags_workspace_env_name");
        assertEquals(0L, sql.count("SELECT count(*) FROM pg_indexes WHERE indexname = 'ux_feature_flags_workspace_name'"));
        assertFailure(assertThrows(SQLException.class, () -> sql.execute("DELETE FROM environments WHERE id = '" + test
                + "'")), "23503", "fk_feature_flags_environment");
        assertEquals("NO", sql.rows("SELECT is_nullable FROM information_schema.columns"
                + " WHERE table_name = 'feature_flags' AND column_name = 'environment_id'").get(0));
    }

    /** UAC-D-08: the rollback is clean, or the database refuses it and the schema stays as it was. */
    @Test
    void rollbackRestoresTheOldKeyOrIsRefusedWithTheSchemaUnchanged() throws Exception {
        LiquibaseTestSupport.migrate(container);
        UUID workspace = sql.insertWorkspace("Search team");
        UUID staging = sql.insertEnvironment("Staging");
        sql.insertFlagIn(UUID.randomUUID(), workspace, UUID.fromString(DEV_ID), "PAYMENTS-API", "Dev", "BOOLEAN",
                BOOLEAN_JSON);

        LiquibaseTestSupport.rollback(container, 2);

        assertEquals(1L, sql.count("SELECT count(*) FROM pg_indexes WHERE indexname = 'ux_feature_flags_workspace_name'"));
        assertEquals(0L, sql.count("SELECT count(*) FROM information_schema.columns WHERE table_name = 'feature_flags'"
                + " AND column_name = 'environment_id'"));
        assertEquals(1L, sql.count("SELECT count(*) FROM feature_flags"));

        LiquibaseTestSupport.migrate(container);
        sql.insertFlagIn(UUID.randomUUID(), workspace, staging, "PAYMENTS-API", "Staging", "BOOLEAN", BOOLEAN_JSON);

        assertThrows(Exception.class, () -> LiquibaseTestSupport.rollback(container, 2));
        assertEquals(1L, sql.count("SELECT count(*) FROM information_schema.columns WHERE table_name = 'feature_flags'"
                + " AND column_name = 'environment_id'"));
        assertEquals(1L, sql.count("SELECT count(*) FROM pg_indexes WHERE indexname = 'ux_feature_flags_workspace_env_name'"));
        assertEquals(2L, sql.count("SELECT count(*) FROM feature_flags"));
    }
}
