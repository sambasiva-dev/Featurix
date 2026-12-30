package io.featurix.workspace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import io.featurix.core.workspace.WorkspaceRules;
import io.featurix.environment.LiquibaseTestSupport;
import liquibase.exception.LiquibaseException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Runs the production changelog against PostgreSQL and checks the workspace migration: its seed, its halt
 * preconditions, its rollback, and the guards it installs. Every test starts from an empty database.
 */
@Tag("integration")
class WorkspaceMigrationIT {

    private static final String STANDARD_RELEASE_ID = "01a2b0c4-5b00-7fd4-b857-804c0e29542d";
    private static final String DEV = "01a2afa5-ac00-7000-9573-f3341b7b3b4e";
    private static final String TEST = "01a2afa5-ac00-7001-a92d-4138eb8e064e";
    private static final String STAGE = "01a2afa5-ac00-7002-b05d-01cc00614e28";
    private static final String PRODUCTION = "01a2afa5-ac00-7003-84c3-8b15867ab5b4";

    /** Changesets 001, 002 and 003: everything before the workspace migration. */
    private static final int BEFORE_WORKSPACES = 3;

    /** Changesets 004 to 007: the workspace migration. */
    private static final int WORKSPACE_CHANGESETS = 4;

    /**
     * Changesets applied after the workspace migration: 008 and 009 (the feature flag tables) and 010 to 014 (the
     * role tables, seeds and guard) and 015 and 016 (the user tables). Rollback runs newest first, so a rollback that targets the workspace changesets
     * must roll these back first.
     */
    private static final int CHANGESETS_AFTER_WORKSPACES = 7 + 2 + 1 + 1;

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
    }

    @Test
    void freshMigrationSeedsStandardReleaseWithFourOrderedSteps() throws Exception {
        assertEquals("Standard Release", text("SELECT name FROM workflows WHERE id = '" + STANDARD_RELEASE_ID + "'"));
        assertEquals(1L, number("SELECT version FROM workflows WHERE id = '" + STANDARD_RELEASE_ID + "'"));
        assertEquals(List.of(
                        "0:" + DEV,
                        "1:" + TEST,
                        "2:" + STAGE,
                        "3:" + PRODUCTION),
                rows("SELECT position || ':' || environment_id FROM workflow_steps WHERE workflow_id = '"
                        + STANDARD_RELEASE_ID + "' ORDER BY position"));
    }

    @Test
    void freshMigrationSeedsGlobalPointingAtStandardRelease() throws Exception {
        assertEquals(WorkspaceRules.GLOBAL_ID.toString(), text("SELECT id FROM workspaces WHERE name = 'Global'"));
        assertEquals(STANDARD_RELEASE_ID, text("SELECT default_workflow_id FROM workspaces WHERE name = 'Global'"));
        assertEquals(1L, number("SELECT version FROM workspaces WHERE name = 'Global'"));
        assertEquals(1L, number("SELECT count(*) FROM workspaces"));
    }

    @Test
    void migrationHaltsWhenAWorkflowNamedStandardReleaseAlreadyExists() throws Exception {
        LiquibaseTestSupport.dropAll(container);
        LiquibaseTestSupport.migrateTo(container, BEFORE_WORKSPACES);
        insertWorkflow(UUID.randomUUID(), "Standard Release");

        assertThrows(LiquibaseException.class, () -> LiquibaseTestSupport.migrate(container));

        assertEquals(0L, number("SELECT count(*) FROM workspaces WHERE name = 'Global'"));
    }

    @Test
    void migrationHaltsWhenAWorkflowNamedInAnotherLetterCaseAlreadyExists() throws Exception {
        LiquibaseTestSupport.dropAll(container);
        LiquibaseTestSupport.migrateTo(container, BEFORE_WORKSPACES);
        insertWorkflow(UUID.randomUUID(), "STANDARD release");

        assertThrows(LiquibaseException.class, () -> LiquibaseTestSupport.migrate(container));

        assertEquals(0L, number("SELECT count(*) FROM workspaces WHERE name = 'Global'"));
    }

    @Test
    void migrationHaltsWhenASeededEnvironmentIsMissing() throws Exception {
        LiquibaseTestSupport.dropAll(container);
        LiquibaseTestSupport.migrateTo(container, BEFORE_WORKSPACES);
        execute("DELETE FROM environments WHERE id = '" + TEST + "'");

        assertThrows(LiquibaseException.class, () -> LiquibaseTestSupport.migrate(container));

        assertEquals(0L, number("SELECT count(*) FROM workflows WHERE name = 'Standard Release'"));
    }

    @Test
    void migrationResumesAfterTheOperatorFixesTheData() throws Exception {
        LiquibaseTestSupport.dropAll(container);
        LiquibaseTestSupport.migrateTo(container, BEFORE_WORKSPACES);
        UUID conflicting = UUID.randomUUID();
        insertWorkflow(conflicting, "Standard Release");
        assertThrows(LiquibaseException.class, () -> LiquibaseTestSupport.migrate(container));

        execute("UPDATE workflows SET name = 'Release path' WHERE id = '" + conflicting + "'");
        LiquibaseTestSupport.migrate(container);

        assertEquals("Standard Release", text("SELECT name FROM workflows WHERE id = '" + STANDARD_RELEASE_ID + "'"));
        assertEquals(1L, number("SELECT count(*) FROM workspaces WHERE name = 'Global'"));
    }

    @Test
    void renamedSeededEnvironmentDoesNotHaltTheMigration() throws Exception {
        LiquibaseTestSupport.dropAll(container);
        LiquibaseTestSupport.migrateTo(container, BEFORE_WORKSPACES);
        execute("UPDATE environments SET name = 'Testing' WHERE id = '" + TEST + "'");

        LiquibaseTestSupport.migrate(container);

        assertEquals("Testing", text("SELECT name FROM environments WHERE id = '" + TEST + "'"));
        assertEquals(1L, number("SELECT count(*) FROM workspaces WHERE name = 'Global'"));
    }

    @Test
    void workspacesTableHasTheDesignedShapeAndGuards() throws Exception {
        assertEquals("NO", text("SELECT is_nullable FROM information_schema.columns WHERE table_name = 'workspaces'"
                + " AND column_name = 'default_workflow_id'"));
        assertEquals("1", text("SELECT column_default FROM information_schema.columns WHERE table_name = 'workspaces'"
                + " AND column_name = 'version'"));
        assertEquals("NO ACTION", text("SELECT delete_rule FROM information_schema.referential_constraints"
                + " WHERE constraint_name = 'fk_workspaces_default_workflow'"));
        assertEquals(1L, number("SELECT count(*) FROM pg_indexes WHERE indexname = 'ux_workspaces_name_lower'"));
        assertEquals(1L, number("SELECT count(*) FROM pg_indexes WHERE indexname = 'ix_workspaces_default_workflow'"));
        for (String check : List.of("ck_workspaces_name", "ck_workspaces_description", "ck_workspaces_global_name")) {
            assertEquals(1L, number("SELECT count(*) FROM pg_constraint WHERE conname = '" + check + "'"));
        }
        assertEquals(1L, number("SELECT count(*) FROM pg_trigger WHERE tgname = 'trg_workspaces_guard_global'"
                + " AND NOT tgisinternal"));
    }

    @Test
    void changesetsRunInTheDocumentedOrderEachInItsOwnTransaction() throws Exception {
        assertEquals(List.of(
                        "001-create-environments",
                        "002-seed-environments",
                        "003-create-workflows",
                        "004-create-workspaces",
                        "005-seed-standard-release-workflow",
                        "006-seed-global-workspace",
                        "007-guard-global-workspace",
                        "008-create-feature-flags",
                        "009-create-feature-flag-shares",
                        "010-create-roles",
                        "011-create-role-grants",
                        "012-seed-roles",
                        "013-seed-role-grants",
                        "014-guard-admin-role",
                        "015-create-users",
                        "016-create-user-role-assignments",
                        "017-place-feature-flags-in-environments",
                        "018-create-workspace-team-assignments"),
                rows("SELECT id FROM databasechangelog ORDER BY orderexecuted"));
    }

    @Test
    void rollbackOfTheWorkspaceChangesetsRemovesOnlyWhatTheMigrationAdded() throws Exception {
        LiquibaseTestSupport.rollback(container, WORKSPACE_CHANGESETS + CHANGESETS_AFTER_WORKSPACES);

        assertEquals(0L, number("SELECT count(*) FROM information_schema.tables WHERE table_name = 'workspaces'"));
        assertEquals(0L, number("SELECT count(*) FROM pg_proc WHERE proname = 'guard_global_workspace'"));
        assertEquals(0L, number("SELECT count(*) FROM workflows WHERE name = 'Standard Release'"));
        assertEquals(4L, number("SELECT count(*) FROM environments"));
        assertEquals(1L, number("SELECT count(*) FROM information_schema.tables WHERE table_name = 'workflows'"));
    }

    @Test
    void rollbackIsRefusedWhileAUserWorkspaceStillUsesStandardRelease() throws Exception {
        insertWorkspace(UUID.randomUUID(), "Team alpha", STANDARD_RELEASE_ID);

        LiquibaseException refusal = assertThrows(LiquibaseException.class,
                () -> LiquibaseTestSupport.rollback(container,
                        WORKSPACE_CHANGESETS + CHANGESETS_AFTER_WORKSPACES));

        assertTrue(refusal.getMessage().contains("fk_workspaces_default_workflow"), refusal.getMessage());
        // Observed state after the refusal: the per-changeset transactions committed the steps before 005, so Global
        // is already gone. The plan marks that transaction behaviour as unverified; this pins what actually happened.
        assertEquals(1L, number("SELECT count(*) FROM workflows WHERE name = 'Standard Release'"));
        assertEquals(1L, number("SELECT count(*) FROM workspaces WHERE name = 'Team alpha'"));
        assertEquals(0L, number("SELECT count(*) FROM workspaces WHERE name = 'Global'"));
    }

    @Test
    void migrateAfterRollbackRestoresTheIdenticalSeed() throws Exception {
        List<String> before = seedSnapshot();

        LiquibaseTestSupport.rollback(container, WORKSPACE_CHANGESETS + CHANGESETS_AFTER_WORKSPACES);
        LiquibaseTestSupport.migrate(container);

        assertEquals(before, seedSnapshot());
    }

    private static List<String> seedSnapshot() throws SQLException {
        List<String> snapshot = new ArrayList<>();
        snapshot.addAll(rows("SELECT id || '|' || name || '|' || description || '|' || version FROM workflows"
                + " ORDER BY id"));
        snapshot.addAll(rows("SELECT workflow_id || '|' || position || '|' || environment_id FROM workflow_steps"
                + " ORDER BY workflow_id, position"));
        snapshot.addAll(rows("SELECT id || '|' || name || '|' || default_workflow_id || '|' || version FROM workspaces"
                + " ORDER BY id"));
        return snapshot;
    }

    private static void insertWorkflow(UUID id, String name) throws SQLException {
        execute("INSERT INTO workflows (id, name, description, version, created_at, updated_at) VALUES ('" + id
                + "', '" + name + "', 'Fixture route', 1, now(), now())");
    }

    private static void insertWorkspace(UUID id, String name, String workflowId) throws SQLException {
        execute("INSERT INTO workspaces (id, name, description, default_workflow_id, version, created_at, updated_at)"
                + " VALUES ('" + id + "', '" + name + "', 'Fixture team', '" + workflowId + "', 1, now(), now())");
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
