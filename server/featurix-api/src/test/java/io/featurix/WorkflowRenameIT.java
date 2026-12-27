package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * An environment rename shows in every workflow that uses it, without changing those workflows' version or timestamp.
 */
class WorkflowRenameIT extends AbstractWorkflowIT {

    @Test
    void environmentRenameShowsNewNameInSteps() {
        String dev = createEnvironment("Dev");
        String stage = createEnvironment("Stage");
        String id = createWorkflow(workflowBody("Release path", "Main release route", dev, stage)).id();

        assertEquals(200, putEnvironment("/" + stage, "{\"name\":\"Staging\"}").status());

        Response read = getWorkflow(id);
        assertEquals("Staging", read.body().get("steps").get(1).path("name").asString());
        assertEquals(stage, read.body().get("steps").get(1).path("environmentId").asString());
        assertEquals("Staging", listWorkflows().body().get(0).get("steps").get(1).path("name").asString());
    }

    @Test
    void environmentRenameLeavesEtagAndUpdatedAtUnchanged() {
        String dev = createEnvironment("Dev");
        String stage = createEnvironment("Stage");
        Response created = createWorkflow(workflowBody("Release path", "Main release route", dev, stage));
        String updatedAt = created.text("updatedAt");

        assertEquals(200, putEnvironment("/" + stage, "{\"name\":\"Staging\"}").status());

        Response read = getWorkflow(created.id());
        assertEquals("Staging", read.body().get("steps").get(1).path("name").asString());
        assertEquals("\"1\"", read.etag());
        assertEquals(updatedAt, read.text("updatedAt"));
    }

    @Test
    void ifMatchTakenBeforeRenameStillSucceeds() {
        String dev = createEnvironment("Dev");
        String stage = createEnvironment("Stage");
        String test = createEnvironment("Test");
        String id = createWorkflow(workflowBody("Release path", "Main release route", dev, stage)).id();
        assertEquals("\"1\"", getWorkflow(id).etag());
        assertEquals(200, putEnvironment("/" + stage, "{\"name\":\"Staging\"}").status());

        Response updated = putWorkflow(id, workflowBody("Release path", "Main release route", dev, test), "\"1\"");

        assertEquals(200, updated.status());
        assertEquals("\"2\"", updated.etag());
    }
}
