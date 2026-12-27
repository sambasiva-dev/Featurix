package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class WorkflowUpdateIT extends AbstractWorkflowIT {

    @Test
    void updateReplacesSequenceAndAdvancesVersion() {
        String dev = createEnvironment("Dev");
        String stage = createEnvironment("Stage");
        String test = createEnvironment("Test");
        String production = createEnvironment("Production");
        Response created = createWorkflow(workflowBody("Release path", "Main release route", dev, stage));
        assertEquals("\"1\"", created.etag());

        // Same name and description: only the sequence changes, and the version must still advance.
        Response updated = putWorkflow(created.id(),
                workflowBody("Release path", "Main release route", test, production));

        assertEquals(200, updated.status());
        assertEquals("\"2\"", updated.etag());
        assertEquals(created.text("createdAt"), updated.text("createdAt"));
        assertFalse(Instant.parse(updated.text("updatedAt")).isBefore(Instant.parse(created.text("updatedAt"))));
        assertEquals(2, updated.body().get("steps").size());
        assertEquals("Test", updated.body().get("steps").get(0).path("name").asString());
        assertEquals("Production", updated.body().get("steps").get(1).path("name").asString());

        Response read = getWorkflow(created.id());
        assertEquals(updated.body(), read.body());
        assertEquals("\"2\"", read.etag());
    }

    @Test
    void badEnvironmentWinsOverDuplicateName() {
        String dev = createEnvironment("Dev");
        String stage = createEnvironment("Stage");
        String test = createEnvironment("Test");
        createWorkflow(workflowBody("Release path", "Main release route", dev, stage));
        String hotfixId = createWorkflow(workflowBody("Hotfix path", "Emergency route", dev, test)).id();

        Response update = putWorkflow(hotfixId,
                workflowBody("Release path", "Emergency route", dev, "99999999-9999-9999-9999-999999999999"));

        assertEquals(400, update.status());
        assertEquals("environmentIds[1]", update.body().path("errors").get(0).path("field").asString());
        assertEquals("UNKNOWN_ENVIRONMENT", update.body().path("errors").get(0).path("code").asString());
    }

    @Test
    void rejectedUpdateChangesNothing() {
        String dev = createEnvironment("Dev");
        String stage = createEnvironment("Stage");
        String test = createEnvironment("Test");
        String id = createWorkflow(workflowBody("Release path", "Main release route", dev, stage)).id();
        Response before = getWorkflow(id);

        Response rejected = putWorkflow(id, workflowBody("Changed name", "Changed description", test,
                "99999999-9999-9999-9999-999999999999"));

        assertEquals(400, rejected.status());
        Response after = getWorkflow(id);
        assertEquals(before.body(), after.body());
        assertEquals("\"1\"", after.etag());
    }

    @Test
    void validUpdateOfUnknownWorkflowReturns404() {
        String dev = createEnvironment("Dev");
        String stage = createEnvironment("Stage");
        String path = WORKFLOWS + "/" + UUID.fromString("99999999-9999-9999-9999-999999999999");

        assertProblem(putWorkflow("99999999-9999-9999-9999-999999999999",
                workflowBody("Release path", "Main release route", dev, stage)), 404, path);
        assertEquals("[]", listWorkflows().body().toString());
    }
}
