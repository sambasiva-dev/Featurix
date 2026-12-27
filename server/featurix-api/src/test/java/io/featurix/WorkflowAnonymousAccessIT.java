package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import org.junit.jupiter.api.Test;

/**
 * Workflow endpoints are open, as the environment endpoints are: no credentials are required and none are rejected.
 */
class WorkflowAnonymousAccessIT extends AbstractWorkflowIT {

    @Test
    void listWithoutCredentialsReturns200() {
        Response list = listWorkflows();

        assertEquals(200, list.status());
        assertNotEquals(401, list.status());
        assertNotEquals(403, list.status());
    }

    @Test
    void createWithoutCredentialsReturns201() {
        String dev = createEnvironment("Dev");
        String stage = createEnvironment("Stage");

        Response created = createWorkflow(workflowBody("Release path", "Main release route", dev, stage));

        assertEquals(201, created.status());
    }
}
