package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

class WorkspaceReadIT extends AbstractWorkspaceIT {

    @Test
    void retrieveReturnsBodyAndQuotedVersionEtag() {
        String workflow = workflowFixture();
        String id = createWorkspace(workspaceBody("Team alpha", "Main team", workflow)).id();

        Response read = getWorkspace(id);

        assertEquals(200, read.status());
        assertEquals("\"1\"", read.etag());
        assertEquals(id, read.text("id"));
        assertEquals("Team alpha", read.text("name"));
        assertEquals("Main team", read.text("description"));
        assertEquals(workflow, read.body().path("defaultWorkflow").path("id").asString());
        assertFalse(read.body().has("version"));
    }
}
