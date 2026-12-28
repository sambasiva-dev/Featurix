package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import io.featurix.core.workspace.WorkspaceRules;
import io.r2dbc.spi.Connection;
import io.r2dbc.spi.R2dbcException;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

/**
 * Proves the workspace rules hold in the database itself, against statements that bypass the API: the CHECK
 * constraints, the unique index, the foreign key, and the trigger that guards the Global row.
 *
 * <p>The shared fixture empties every table before each test, so each test creates the workflow and, when it needs
 * one, the Global row it exercises.
 */
class WorkspaceDatabaseRulesIT extends AbstractWorkflowIT {

    private static final String GLOBAL = WorkspaceRules.GLOBAL_ID.toString();

    /** Database rules: every refusal names the SQLSTATE and the constraint or trigger that refuses it. */
    @Test
    void databaseRefusesRowsThatBreakTheWorkspaceRules() {
        String workflow = workflowId();

        expectRefusal(insertSql(UUID.randomUUID(), "abcd", "Team", workflow), "23514", "ck_workspaces_name");
        expectRefusal(insertSql(UUID.randomUUID(), "Team alpha", "   ", workflow), "23514",
                "ck_workspaces_description");
    }

    @Test
    void databaseRefusesNamesOutsideTheRules() {
        String workflow = workflowId();

        // The column type varchar(35) refuses the 36th character before the CHECK is evaluated.
        expectRefusal(insertSql(UUID.randomUUID(), "a".repeat(36), "Team", workflow), "22001",
                "character varying(35)");
        expectRefusal(insertSql(UUID.randomUUID(), "abc_def", "Team", workflow), "23514", "ck_workspaces_name");
        expectRefusal(insertSql(UUID.randomUUID(), " abcde", "Team", workflow), "23514", "ck_workspaces_name");
    }

    @Test
    void databaseRefusesAReservedNameOnAnotherRow() {
        String workflow = workflowId();

        expectRefusal(insertSql(UUID.randomUUID(), "global", "Team", workflow), "23514",
                "ck_workspaces_global_name");
        expectRefusal(insertSql(UUID.randomUUID(), "GLOBAL", "Team", workflow), "23514",
                "ck_workspaces_global_name");
    }

    @Test
    void databaseRefusesGlobalUnderAnyOtherName() {
        String workflow = workflowId();

        expectRefusal(insertSql(WorkspaceRules.GLOBAL_ID, "Team alpha", "Team", workflow), "23514",
                "ck_workspaces_global_name");
    }

    @Test
    void databaseRefusesRenamingTheGlobalRow() {
        String workflow = workflowId();
        seedGlobal(workflow);

        expectRefusal("UPDATE workspaces SET name = 'Renamed' WHERE id = '" + GLOBAL + "'", "23514",
                "ck_workspaces_global_name");
    }

    @Test
    void triggerRefusesDeletingTheGlobalRow() {
        seedGlobal(workflowId());

        expectRefusal("DELETE FROM workspaces WHERE id = '" + GLOBAL + "'", "23001", "Global workspace");
        assertEquals(1L, scalar("SELECT count(*) FROM workspaces WHERE id = '" + GLOBAL + "'"));
    }

    @Test
    void triggerRefusesChangingTheGlobalId() {
        seedGlobal(workflowId());

        expectRefusal("UPDATE workspaces SET id = gen_random_uuid() WHERE id = '" + GLOBAL + "'", "23001",
                "Global workspace");
        // Control: the description and the workflow of Global may change, so the trigger is not over-broad.
        execute("UPDATE workspaces SET description = 'Changed' WHERE id = '" + GLOBAL + "'");
        assertEquals(1L, scalar("SELECT count(*) FROM workspaces WHERE id = '" + GLOBAL
                + "' AND description = 'Changed'"));
    }

    @Test
    void databaseRefusesAMissingOrUnknownDefaultWorkflow() {
        expectRefusal(insertSql(UUID.randomUUID(), "Team alpha", "Team", UUID.randomUUID().toString()), "23503",
                "fk_workspaces_default_workflow");
        expectRefusal("INSERT INTO workspaces (id, name, description, default_workflow_id, version, created_at,"
                + " updated_at) VALUES ('" + UUID.randomUUID() + "', 'Team alpha', 'Team', NULL, 1, now(), now())",
                "23502", "default_workflow_id");
    }

    @Test
    void databaseRefusesDeletingAWorkflowThatAWorkspaceUses() {
        String workflow = workflowId();
        execute(insertSql(UUID.randomUUID(), "Team alpha", "Team", workflow));

        expectRefusal("DELETE FROM workflows WHERE id = '" + workflow + "'", "23503",
                "fk_workspaces_default_workflow");
    }

    @Test
    void databaseRefusesTwoNamesEqualIgnoringCase() {
        String workflow = workflowId();
        execute(insertSql(UUID.randomUUID(), "Team Alpha", "Team", workflow));

        expectRefusal(insertSql(UUID.randomUUID(), "team alpha", "Team", workflow), "23505",
                "ux_workspaces_name_lower");
    }

    @Test
    void truncateIsTheOnlyWayToResetAndBypassesTheTrigger() {
        seedGlobal(workflowId());

        // CASCADE is needed once feature_flags refers to workspaces; it truncates those referencing tables too.
        execute("TRUNCATE TABLE workspaces CASCADE");

        assertEquals(0L, scalar("SELECT count(*) FROM workspaces"));
    }

    @Test
    void databaseAcceptsARowThatMeetsTheRules() {
        String workflow = workflowId();

        execute(insertSql(UUID.randomUUID(), "Team alpha", "Team", workflow));

        assertEquals(1L, scalar("SELECT count(*) FROM workspaces WHERE name = 'Team alpha'"));
    }

    /** Creates a two-step workflow through the API and returns its identifier. */
    private String workflowId() {
        String dev = createEnvironment("Dev");
        String test = createEnvironment("Test");
        return createWorkflow(workflowBody("Route " + UUID.randomUUID().toString().substring(0, 8), "Route",
                dev, test)).id();
    }

    /** Inserts the Global row exactly as the migration does, pointing at the given workflow. */
    private void seedGlobal(String workflow) {
        execute(insertSql(WorkspaceRules.GLOBAL_ID, "Global", "Shared by the whole organization", workflow));
    }

    private static String insertSql(UUID id, String name, String description, String workflow) {
        return "INSERT INTO workspaces (id, name, description, default_workflow_id, version, created_at, updated_at)"
                + " VALUES ('" + id + "', '" + name + "', '" + description + "', '" + workflow
                + "', 1, now(), now())";
    }

    /**
     * Runs a statement that must be refused and checks the SQLSTATE and that the refusal names the expected
     * constraint or trigger.
     */
    private void expectRefusal(String sql, String sqlState, String constraint) {
        R2dbcException refusal = failureOf(sql);
        assertEquals(sqlState, refusal.getSqlState(), refusal.getMessage());
        assertTrue(refusal.getMessage().contains(constraint), refusal.getMessage());
    }

    private R2dbcException failureOf(String sql) {
        Connection connection = Mono.from(connectionFactory.create()).block();
        try {
            return assertThrows(R2dbcException.class, () -> Mono.from(connection.createStatement(sql).execute())
                    .flatMap(result -> Mono.from(result.getRowsUpdated()))
                    .block());
        } finally {
            Mono.from(connection.close()).block();
        }
    }
}
