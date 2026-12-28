package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class WorkspaceWorkflowRenameIT extends AbstractWorkspaceIT {

    @Test
    void retrievedWorkspaceShowsTheRenamedWorkflowName() {
        String workflow = workflowFixture();
        Response created = createWorkspace(workspaceBody("Team alpha", "Main team", workflow));

        Response renamed = putWorkflow(workflow, workflowBody("Renamed path", "Main route",
                createEnvironment("Stage"), createEnvironment("Production")));
        assertEquals(200, renamed.status());

        assertEquals("Renamed path", getWorkspace(created.id()).body().path("defaultWorkflow").path("name").asString());
    }

    @Test
    void workflowRenameKeepsWorkspaceEtagAndUpdatedAt() {
        String workflow = workflowFixture();
        Response created = createWorkspace(workspaceBody("Team alpha", "Main team", workflow));
        Response before = getWorkspace(created.id());

        putWorkflow(workflow, workflowBody("Renamed path", "Main route", createEnvironment("Stage"),
                createEnvironment("Production")));

        Response after = getWorkspace(created.id());
        assertEquals(before.etag(), after.etag());
        assertEquals(before.text("updatedAt"), after.text("updatedAt"));
        assertEquals(1L, scalar("SELECT version FROM workspaces WHERE id = '" + created.id() + "'"));
    }

    @Test
    void ifMatchTakenBeforeAWorkflowRenameStillSucceeds() {
        String workflow = workflowFixture();
        Response created = createWorkspace(workspaceBody("Team alpha", "Main team", workflow));
        String tag = created.etag();

        putWorkflow(workflow, workflowBody("Renamed path", "Main route", createEnvironment("Stage"),
                createEnvironment("Production")));
        Response updated = putWorkspace(created.id(), workspaceBody("Team beta", "Main team", workflow), tag);

        assertEquals(200, updated.status());
        assertEquals("\"2\"", updated.etag());
    }
}
