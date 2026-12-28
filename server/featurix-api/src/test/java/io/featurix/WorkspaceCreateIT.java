package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class WorkspaceCreateIT extends AbstractWorkspaceIT {

    @Test
    void createReturns201WithLocationEtagOneAndJoinedWorkflowName() {
        String workflow = workflowFixture();

        Response created = createWorkspace(workspaceBody("Team alpha", "Main team", workflow));

        assertEquals(201, created.status());
        assertEquals(WORKSPACES + "/" + created.id(), created.headers().getLocation().getPath());
        assertEquals("\"1\"", created.etag());
        assertEquals("Release path", created.body().path("defaultWorkflow").path("name").asString());
        assertEquals(workflow, created.body().path("defaultWorkflow").path("id").asString());
    }

    @Test
    void twoWorkspacesMayShareOneDefaultWorkflow() {
        String workflow = workflowFixture();

        assertEquals(201, createWorkspace(workspaceBody("Team alpha", "Main team", workflow)).status());
        assertEquals(201, createWorkspace(workspaceBody("Team beta", "Second team", workflow)).status());
        assertEquals(2, listWorkspaces().body().size());
    }

    @Test
    void createWithUnknownWorkflowStoresNothing() {
        Response refused = createWorkspace(workspaceBody("Team alpha", "Main team",
                "99999999-9999-9999-9999-999999999999"));

        assertEquals(400, refused.status());
        assertEquals("UNKNOWN_WORKFLOW", refused.body().path("errors").get(0).path("code").asString());
        assertEquals("[]", listWorkspaces().body().toString());
    }

    @Test
    void boundaryLengthsAndRepeatedSeparatorsAreStoredAsSent() {
        String workflow = workflowFixture();

        Response longName = createWorkspace(workspaceBody("a".repeat(35), "Main team", workflow));
        Response separators = createWorkspace(workspaceBody("Dev  --  Prod", "Main team", workflow));

        assertEquals(201, longName.status());
        assertEquals("a".repeat(35), longName.text("name"));
        assertEquals(201, separators.status());
        assertEquals("Dev  --  Prod", separators.text("name"));
    }

    @Test
    void descriptionOfMaximumLengthIsStoredAsSent() {
        String workflow = workflowFixture();
        String description = "d".repeat(255);

        Response created = createWorkspace(workspaceBody("Team alpha", description, workflow));

        assertEquals(201, created.status());
        assertEquals(description, created.text("description"));
    }

    @Test
    void supplementaryCharactersInDescriptionCountAsTwo() {
        String workflow = workflowFixture();
        String emoji = "\uD83D\uDE00";

        Response atLimit = createWorkspace(workspaceBody("Team alpha", emoji.repeat(127), workflow));
        Response overLimit = createWorkspace(workspaceBody("Team beta", emoji.repeat(128), workflow));

        assertEquals(201, atLimit.status());
        assertEquals(400, overLimit.status());
        assertEquals("MAX_LENGTH", overLimit.body().path("errors").get(0).path("code").asString());
    }
}
