package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * Workspace endpoints answer without credentials. Authentication is not implemented yet, so this pins the current
 * open access; it will fail, deliberately, once authentication is added.
 */
class WorkspaceAnonymousAccessIT extends AbstractWorkspaceIT {

    @Test
    void listWithoutCredentialsReturns200() {
        Response list = listWorkspaces();

        assertEquals(200, list.status());
        assertEquals("[]", list.body().toString());
    }

    @Test
    void createWithoutCredentialsReturns201() {
        String workflow = workflowFixture();

        assertEquals(201, createWorkspace(workspaceBody("Team alpha", "Main team", workflow)).status());
    }
}
