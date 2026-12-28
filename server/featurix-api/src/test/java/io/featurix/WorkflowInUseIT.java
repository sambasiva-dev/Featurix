package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class WorkflowInUseIT extends AbstractWorkspaceIT {

    @Test
    void deleteOfWorkflowInUseReturns409NamingEveryWorkspace() {
        String workflow = workflowFixture();
        createWorkspace(workspaceBody("Team beta", "Second team", workflow));
        createWorkspace(workspaceBody("Team alpha", "First team", workflow));

        Response refused = deleteWorkflow(workflow);

        assertProblem(refused, 409, WORKFLOWS + "/" + workflow);
        assertEquals("Workflow in use", refused.body().path("title").asString());
        assertEquals("The workflow is the default workflow of these workspaces: Team alpha, Team beta.",
                refused.body().path("detail").asString());
        assertEquals(200, getWorkflow(workflow).status());
        assertEquals(2, listWorkspaces().body().size());
    }

    @Test
    void staleIfMatchOnWorkflowInUseReturns412() {
        String workflow = workflowFixture();
        createWorkspace(workspaceBody("Team alpha", "First team", workflow));

        Response stale = deleteWorkflow(workflow, "\"9\"");

        assertProblem(stale, 412, WORKFLOWS + "/" + workflow);
        assertEquals(200, getWorkflow(workflow).status());
    }

    @Test
    void releasedWorkflowCanBeDeleted() {
        String workflow = workflowFixture();
        String workspace = createWorkspace(workspaceBody("Team alpha", "First team", workflow)).id();
        assertEquals(409, deleteWorkflow(workflow).status());

        assertEquals(204, deleteWorkspace(workspace).status());
        Response deleted = deleteWorkflow(workflow);

        assertEquals(204, deleted.status());
        assertEquals(404, getWorkflow(workflow).status());
    }
}
