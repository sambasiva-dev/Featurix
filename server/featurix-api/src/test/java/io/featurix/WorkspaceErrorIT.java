package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class WorkspaceErrorIT extends AbstractWorkspaceIT {

    @Test
    void oversizedRequestBodyIsA4xxAndStoresNothing() {
        String workflow = workflowFixture();
        String body = "{\"name\":\"Team alpha\",\"description\":\"" + "d".repeat(300_000)
                + "\",\"defaultWorkflowId\":\"" + workflow + "\"}";

        Response refused = createWorkspace(body);

        assertTrue(refused.status() >= 400 && refused.status() < 500, "status " + refused.status());
        assertEquals("[]", listWorkspaces().body().toString());
    }
}
