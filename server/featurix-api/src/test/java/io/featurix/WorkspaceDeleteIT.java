package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class WorkspaceDeleteIT extends AbstractWorkspaceIT {

    @Test
    void deleteRemovesTheWorkspaceButNotItsWorkflow() {
        String workflow = workflowFixture();
        Response created = createWorkspace(workspaceBody("Team alpha", "Main team", workflow));

        Response deleted = deleteWorkspace(created.id());

        assertEquals(204, deleted.status());
        assertEquals(404, getWorkspace(created.id()).status());
        assertEquals(200, getWorkflow(workflow).status());
    }
}
