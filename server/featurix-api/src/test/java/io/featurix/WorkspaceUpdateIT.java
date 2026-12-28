package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.time.Instant;

import org.junit.jupiter.api.Test;

class WorkspaceUpdateIT extends AbstractWorkspaceIT {

    @Test
    void updateReplacesNameDescriptionAndDefaultWorkflow() {
        String first = workflowFixture();
        String second = createWorkflow(workflowBody("Second route", "Other", createEnvironment("Stage"),
                createEnvironment("Production"))).id();
        Response created = createWorkspace(workspaceBody("Team alpha", "Main team", first));
        Instant createdAt = Instant.parse(created.body().path("createdAt").asString());

        Response updated = putWorkspace(created.id(), workspaceBody("Team beta", "Second team", second),
                created.etag());

        assertEquals(200, updated.status());
        assertEquals("\"2\"", updated.etag());
        assertEquals("Team beta", updated.text("name"));
        assertEquals("Second team", updated.text("description"));
        assertEquals(second, updated.body().path("defaultWorkflow").path("id").asString());
        assertEquals("Second route", updated.body().path("defaultWorkflow").path("name").asString());
        assertEquals(createdAt, Instant.parse(updated.body().path("createdAt").asString()));
        assertFalse(Instant.parse(updated.body().path("updatedAt").asString()).isBefore(createdAt));
    }

    @Test
    void updateChangesTheDefaultWorkflow() {
        String first = workflowFixture();
        String second = createWorkflow(workflowBody("Second route", "Other", createEnvironment("Stage"),
                createEnvironment("Production"))).id();
        String id = createWorkspace(workspaceBody("Team alpha", "Main team", first)).id();

        Response updated = putWorkspace(id, workspaceBody("Team alpha", "Main team", second));

        assertEquals(200, updated.status());
        assertEquals(second, updated.body().path("defaultWorkflow").path("id").asString());
    }

    @Test
    void updateWithUnknownDefaultWorkflowChangesNothing() {
        String workflow = workflowFixture();
        Response created = createWorkspace(workspaceBody("Team alpha", "Main team", workflow));

        Response refused = putWorkspace(created.id(), workspaceBody("Team beta", "Second team",
                "99999999-9999-9999-9999-999999999999"));

        assertEquals(400, refused.status());
        assertEquals("UNKNOWN_WORKFLOW", refused.body().path("errors").get(0).path("code").asString());
        assertUnchanged(created);
    }

    @Test
    void rejectedUpdateChangesNothing() {
        String workflow = workflowFixture();
        Response created = createWorkspace(workspaceBody("Team alpha", "Main team", workflow));

        Response stale = putWorkspace(created.id(), workspaceBody("Team beta", "Second team", workflow), "\"9\"");
        Response unknownWorkflow = putWorkspace(created.id(), workspaceBody("Team beta", "Second team",
                "99999999-9999-9999-9999-999999999999"), created.etag());

        assertEquals(412, stale.status());
        assertEquals(400, unknownWorkflow.status());
        assertUnchanged(created);
    }

    private void assertUnchanged(Response created) {
        Response current = getWorkspace(created.id());
        assertEquals(created.etag(), current.etag());
        assertEquals("Team alpha", current.text("name"));
        assertEquals("Main team", current.text("description"));
        assertEquals(created.body().path("defaultWorkflow").path("id").asString(),
                current.body().path("defaultWorkflow").path("id").asString());
    }
}
