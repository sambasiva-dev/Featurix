package io.featurix.featureflag;

import static io.featurix.featureflag.FeatureFlagSql.BOOLEAN_JSON;
import static io.featurix.featureflag.FeatureFlagSql.GLOBAL_ID;
import static io.featurix.featureflag.FeatureFlagSql.assertFailure;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

import io.featurix.environment.LiquibaseTestSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Runs the production changelog against PostgreSQL and checks the feature flag tables: their columns and defaults,
 * their check constraints, the owned-name key, the share key and checks, and the workspace and cascade foreign keys.
 * Every test starts from an empty database.
 */
@Tag("integration")
class FeatureFlagMigrationIT {

    /**
     * Changesets 008 to 017 rolled back newest first: the flag environment changeset (017), the two user changesets (015 and 016) and the five role
     * changesets (010 to 014) come after the two feature flag changesets (008 and 009), so they are rolled back first.
     */
    private static final int FEATURE_FLAG_CHANGESETS = 2 + 5 + 2 + 1 + 1;

    private static PostgreSQLContainer container;
    private FeatureFlagSql sql;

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
        sql = new FeatureFlagSql(container);
    }

    /** PIT-MIG-01: both tables exist with the documented columns, defaults and share primary key. */
    @Test
    void freshMigrationCreatesBothTablesWithDocumentedColumnsDefaultsAndKeys() throws Exception {
        assertEquals(List.of(
                        "id:uuid:NO:-",
                        "workspace_id:uuid:NO:-",
                        "name:character varying:NO:-",
                        "description:character varying:NO:-",
                        "type:character varying:NO:-",
                        "value:jsonb:NO:-",
                        "status:boolean:NO:false",
                        "version:bigint:NO:1",
                        "created_at:timestamp with time zone:NO:-",
                        "updated_at:timestamp with time zone:NO:-",
                        "environment_id:uuid:NO:-"),
                sql.rows("""
                        SELECT column_name || ':' || data_type || ':' || is_nullable || ':'
                               || coalesce(column_default, '-')
                        FROM information_schema.columns
                        WHERE table_schema = 'public' AND table_name = 'feature_flags'
                        ORDER BY ordinal_position
                        """));
        assertEquals(1L, sql.count("SELECT count(*) FROM information_schema.tables"
                + " WHERE table_schema = 'public' AND table_name = 'feature_flag_shares'"));
        // Postgres quotes "position" in the definition because it is a keyword; the key columns are the point here.
        assertEquals(List.of("PRIMARY KEY (feature_flag_id, \"position\")"), sql.rows(
                "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'pk_feature_flag_shares'"));

        UUID workspace = sql.insertWorkspace("Payments team");
        UUID flag = UUID.randomUUID();
        sql.insertFlag(flag, workspace, "PAYMENTS-API", "Payments API toggle", "BOOLEAN", BOOLEAN_JSON);

        assertEquals(List.of("false:1"), sql.rows("SELECT CAST(status AS text) || ':' || CAST(version AS text)"
                + " FROM feature_flags WHERE id = '" + flag + "'"));
    }

    /** PIT-MIG-02: the stored name is uppercase, 3 to 64 characters, with no leading or trailing hyphen. */
    @Test
    void nameCheckRefusesLowercaseTooShortAndLeadingHyphen() throws Exception {
        UUID workspace = sql.insertWorkspace("Payments team");

        assertFailure(assertThrows(SQLException.class, () -> sql.insertFlag(UUID.randomUUID(), workspace,
                "payments-api", "Payments API toggle", "BOOLEAN", BOOLEAN_JSON)), "23514", "ck_feature_flags_name");
        assertFailure(assertThrows(SQLException.class, () -> sql.insertFlag(UUID.randomUUID(), workspace, "AB",
                "Payments API toggle", "BOOLEAN", BOOLEAN_JSON)), "23514", "ck_feature_flags_name");
        assertFailure(assertThrows(SQLException.class, () -> sql.insertFlag(UUID.randomUUID(), workspace, "-AB",
                "Payments API toggle", "BOOLEAN", BOOLEAN_JSON)), "23514", "ck_feature_flags_name");
        assertEquals(0L, sql.count("SELECT count(*) FROM feature_flags"));
    }

    /** PIT-MIG-03: the type must be one of the seven names. */
    @Test
    void typeCheckRefusesAnUnknownTypeName() throws Exception {
        UUID workspace = sql.insertWorkspace("Payments team");

        assertFailure(assertThrows(SQLException.class, () -> sql.insertFlag(UUID.randomUUID(), workspace,
                "PAYMENTS-API", "Payments API toggle", "boolean", BOOLEAN_JSON)), "23514", "ck_feature_flags_type");
        assertEquals(0L, sql.count("SELECT count(*) FROM feature_flags"));
    }

    /** PIT-MIG-04: the value must be a JSON object. */
    @Test
    void valueCheckRefusesArraysAndScalars() throws Exception {
        UUID workspace = sql.insertWorkspace("Payments team");

        assertFailure(assertThrows(SQLException.class, () -> sql.insertFlag(UUID.randomUUID(), workspace,
                "PAYMENTS-API", "Payments API toggle", "BOOLEAN", "[]")), "23514", "ck_feature_flags_value");
        assertFailure(assertThrows(SQLException.class, () -> sql.insertFlag(UUID.randomUUID(), workspace,
                "PAYMENTS-API", "Payments API toggle", "BOOLEAN", "\"x\"")), "23514", "ck_feature_flags_value");
        assertEquals(0L, sql.count("SELECT count(*) FROM feature_flags"));
    }

    /** PIT-MIG-05: a description must contain at least one non-space character. */
    @Test
    void descriptionCheckRefusesWhitespaceOnly() throws Exception {
        UUID workspace = sql.insertWorkspace("Payments team");

        assertFailure(assertThrows(SQLException.class, () -> sql.insertFlag(UUID.randomUUID(), workspace,
                "PAYMENTS-API", "   ", "BOOLEAN", BOOLEAN_JSON)), "23514", "ck_feature_flags_description");
        assertEquals(0L, sql.count("SELECT count(*) FROM feature_flags"));
    }

    /**
     * PIT-MIG-06: the database refuses two owned flags with one name, and accepts the same name under another owner.
     */
    @Test
    void ownedNameKeyRefusesDuplicatesInOneWorkspaceOnly() throws Exception {
        UUID payments = sql.insertWorkspace("Payments team");
        UUID search = sql.insertWorkspace("Search team");
        sql.insertFlag(UUID.randomUUID(), payments, "PAYMENTS-API", "Payments API toggle", "BOOLEAN", BOOLEAN_JSON);

        assertFailure(assertThrows(SQLException.class, () -> sql.insertFlag(UUID.randomUUID(), payments,
                "PAYMENTS-API", "Second copy", "BOOLEAN", BOOLEAN_JSON)), "23505", "ux_feature_flags_workspace_env_name");

        sql.insertFlag(UUID.randomUUID(), search, "PAYMENTS-API", "Search copy", "BOOLEAN", BOOLEAN_JSON);
        assertEquals(2L, sql.count("SELECT count(*) FROM feature_flags"));
    }

    /** PIT-MIG-07: a workspace that owns a flag cannot be deleted, and the flag remains. */
    @Test
    void workspaceForeignKeyRefusesDeletingAnOwningWorkspace() throws Exception {
        UUID payments = sql.insertWorkspace("Payments team");
        UUID flag = UUID.randomUUID();
        sql.insertFlag(flag, payments, "PAYMENTS-API", "Payments API toggle", "BOOLEAN", BOOLEAN_JSON);

        SQLException failure = assertThrows(SQLException.class, () ->
                sql.execute("DELETE FROM workspaces WHERE id = '" + payments + "'"));

        assertFailure(failure, "23503", "fk_feature_flags_workspace");
        assertEquals(List.of(flag.toString()), sql.rows("SELECT id FROM feature_flags"));
    }

    /** PIT-MIG-08: a workspace that a flag is shared into cannot be deleted, and the share remains. */
    @Test
    void shareWorkspaceForeignKeyRefusesDeletingASharedWorkspace() throws Exception {
        UUID payments = sql.insertWorkspace("Payments team");
        UUID search = sql.insertWorkspace("Search team");
        UUID flag = UUID.randomUUID();
        sql.insertFlag(flag, payments, "PAYMENTS-API", "Payments API toggle", "BOOLEAN", BOOLEAN_JSON);
        sql.insertShare(flag, search, 0);

        SQLException failure = assertThrows(SQLException.class, () ->
                sql.execute("DELETE FROM workspaces WHERE id = '" + search + "'"));

        assertFailure(failure, "23503", "fk_feature_flag_shares_workspace");
        assertEquals(1L, sql.count("SELECT count(*) FROM feature_flag_shares"));
    }

    /** PIT-MIG-09: Global is never a sharing target. */
    @Test
    void shareCheckRefusesGlobalAsATarget() throws Exception {
        UUID payments = sql.insertWorkspace("Payments team");
        UUID flag = UUID.randomUUID();
        sql.insertFlag(flag, payments, "PAYMENTS-API", "Payments API toggle", "BOOLEAN", BOOLEAN_JSON);

        assertFailure(assertThrows(SQLException.class, () -> sql.insertShare(flag, UUID.fromString(GLOBAL_ID), 0)),
                "23514", "ck_feature_flag_shares_not_global");
        assertEquals(0L, sql.count("SELECT count(*) FROM feature_flag_shares"));
    }

    /** PIT-MIG-10: one flag is shared into one workspace at most once. */
    @Test
    void shareKeyRefusesTheSameWorkspaceTwiceForOneFlag() throws Exception {
        UUID payments = sql.insertWorkspace("Payments team");
        UUID search = sql.insertWorkspace("Search team");
        UUID flag = UUID.randomUUID();
        sql.insertFlag(flag, payments, "PAYMENTS-API", "Payments API toggle", "BOOLEAN", BOOLEAN_JSON);
        sql.insertShare(flag, search, 0);

        assertFailure(assertThrows(SQLException.class, () -> sql.insertShare(flag, search, 1)), "23505",
                "ux_feature_flag_shares_flag_workspace");
        assertEquals(1L, sql.count("SELECT count(*) FROM feature_flag_shares"));
    }

    /** PIT-MIG-11: a share position is zero or more. */
    @Test
    void sharePositionCheckRefusesNegativePositions() throws Exception {
        UUID payments = sql.insertWorkspace("Payments team");
        UUID search = sql.insertWorkspace("Search team");
        UUID flag = UUID.randomUUID();
        sql.insertFlag(flag, payments, "PAYMENTS-API", "Payments API toggle", "BOOLEAN", BOOLEAN_JSON);

        assertFailure(assertThrows(SQLException.class, () -> sql.insertShare(flag, search, -1)), "23514",
                "ck_feature_flag_shares_position");
        assertEquals(0L, sql.count("SELECT count(*) FROM feature_flag_shares"));
    }

    /** PIT-MIG-12: deleting a flag removes its shares. */
    @Test
    void deletingAFlagCascadesToItsShares() throws Exception {
        UUID payments = sql.insertWorkspace("Payments team");
        UUID search = sql.insertWorkspace("Search team");
        UUID billing = sql.insertWorkspace("Billing team");
        UUID flag = UUID.randomUUID();
        sql.insertFlag(flag, payments, "PAYMENTS-API", "Payments API toggle", "BOOLEAN", BOOLEAN_JSON);
        sql.insertShare(flag, search, 0);
        sql.insertShare(flag, billing, 1);

        sql.execute("DELETE FROM feature_flags WHERE id = '" + flag + "'");

        assertEquals(0L, sql.count("SELECT count(*) FROM feature_flag_shares"));
        assertEquals(0L, sql.count("SELECT count(*) FROM feature_flags"));
    }

    /** PIT-MIG-14: the two keys the design names exist as indexes. */
    @Test
    void namedIndexesExistForTheOwnedKeyAndTheSharedWorkspaceLookup() throws Exception {
        assertEquals(1L, sql.count("SELECT count(*) FROM pg_indexes WHERE indexname = 'ux_feature_flags_workspace_env_name'"));
        assertEquals(0L, sql.count("SELECT count(*) FROM pg_indexes WHERE indexname = 'ux_feature_flags_workspace_name'"));
        assertEquals(1L, sql.count("SELECT count(*) FROM pg_indexes WHERE indexname = 'ix_feature_flag_shares_workspace'"));
    }

    /**
     * PIT-MIG-13: migrate, insert, roll back 009 then 008, migrate again. Rollback drops both tables, so this runs in a
     * disposable container that is stopped afterwards; the shared container is untouched.
     */
    @Test
    void rollbackOfBothFlagChangesetsThenMigrateAgainSucceeds() throws Exception {
        PostgreSQLContainer disposable = LiquibaseTestSupport.startContainer();
        try {
            LiquibaseTestSupport.migrate(disposable);
            FeatureFlagSql disposableSql = new FeatureFlagSql(disposable);
            UUID payments = disposableSql.insertWorkspace("Payments team");
            UUID search = disposableSql.insertWorkspace("Search team");
            UUID flag = UUID.randomUUID();
            disposableSql.insertFlag(flag, payments, "PAYMENTS-API", "Payments API toggle", "BOOLEAN", BOOLEAN_JSON);
            disposableSql.insertShare(flag, search, 0);

            LiquibaseTestSupport.rollback(disposable, FEATURE_FLAG_CHANGESETS);

            assertEquals(0L, disposableSql.count("SELECT count(*) FROM information_schema.tables"
                    + " WHERE table_schema = 'public' AND table_name IN ('feature_flags', 'feature_flag_shares')"));
            assertEquals(1L, disposableSql.count("SELECT count(*) FROM workspaces WHERE name = 'Payments team'"));

            LiquibaseTestSupport.migrate(disposable);

            assertEquals(2L, disposableSql.count("SELECT count(*) FROM information_schema.tables"
                    + " WHERE table_schema = 'public' AND table_name IN ('feature_flags', 'feature_flag_shares')"));
            assertEquals(0L, disposableSql.count("SELECT count(*) FROM feature_flags"));
            UUID again = UUID.randomUUID();
            disposableSql.insertFlag(again, payments, "PAYMENTS-API", "Payments API toggle", "BOOLEAN", BOOLEAN_JSON);
            assertEquals(1L, disposableSql.count("SELECT count(*) FROM feature_flags"));
        } finally {
            disposable.stop();
        }
    }
}
