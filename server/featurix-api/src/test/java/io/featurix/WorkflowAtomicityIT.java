package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * Proves a workflow is saved completely or not at all on real PostgreSQL: a trigger makes the second step insert fail,
 * after the workflow row and the first step are already written inside the same transaction.
 */
class WorkflowAtomicityIT extends AbstractWorkflowIT {

    private static final String FAIL_FUNCTION = "fail_step_position_one";
    private static final String FAIL_TRIGGER = "fail_step_position_one_trigger";

    @Test
    void partwayStepFailureSavesNothingOnCreateOrUpdate() {
        String dev = createEnvironment("Dev");
        String stage = createEnvironment("Stage");
        String production = createEnvironment("Production");
        String id = createWorkflow(workflowBody("Release path", "Main release route", dev, stage)).id();
        Response before = getWorkflow(id);
        var listBefore = listWorkflows().body();
        long workflowsBefore = scalar("SELECT count(*) FROM workflows");
        long stepsBefore = scalar("SELECT count(*) FROM workflow_steps");
        installStepFailure();
        try {
            Response created = createWorkflow(workflowBody("Atomic path", "Never stored", dev, production));
            assertEquals(500, created.status());
            assertEquals(listBefore, listWorkflows().body());
            assertEquals(workflowsBefore, scalar("SELECT count(*) FROM workflows"));
            assertEquals(stepsBefore, scalar("SELECT count(*) FROM workflow_steps"));

            Response updated = putWorkflow(id, workflowBody("Hotfix path", "Changed description", production, dev));
            assertEquals(500, updated.status());
            Response after = getWorkflow(id);
            assertEquals(before.body(), after.body());
            assertEquals(before.etag(), after.etag());
        } finally {
            execute("DROP TRIGGER IF EXISTS " + FAIL_TRIGGER + " ON workflow_steps");
            execute("DROP FUNCTION IF EXISTS " + FAIL_FUNCTION + "()");
        }
    }

    /** Makes the insert of the step at position 1 fail, so every write fails after its first row is written. */
    private void installStepFailure() {
        execute("CREATE OR REPLACE FUNCTION " + FAIL_FUNCTION + "() RETURNS trigger AS $$ BEGIN "
                + "IF NEW.position = 1 THEN RAISE EXCEPTION 'injected step failure'; END IF; RETURN NEW; END; $$ "
                + "LANGUAGE plpgsql");
        execute("CREATE TRIGGER " + FAIL_TRIGGER + " BEFORE INSERT ON workflow_steps FOR EACH ROW EXECUTE FUNCTION "
                + FAIL_FUNCTION + "()");
    }
}
