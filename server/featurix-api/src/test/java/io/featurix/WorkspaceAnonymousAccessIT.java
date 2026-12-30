package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Workspace endpoints require a valid token. I-55 (read lists the seeded Global workspace) lives in
 * {@link SeededTokenAccessIT}.
 */
class WorkspaceAnonymousAccessIT extends AbstractSecurityIT {

    private static final String WORKSPACES = "/api/v1/workspaces";

    private String workspaceBody() {
        String workflow = createWorkflow(workflowBody("Release path", "Main route",
                createEnvironment("Dev"), createEnvironment("Test"))).id();
        return "{\"name\":\"Team alpha\",\"description\":\"Main team\",\"defaultWorkflowId\":\"" + workflow + "\"}";
    }

    @Test
    @DisplayName("I-56 workspaces: a write with an administrator token succeeds, one without a grant is refused")
    void writeWithValidTokenReturns201() {
        String body = workspaceBody();
        assertForbidden(postAs(tokens.noRoles(), WORKSPACES, body), WORKSPACES);

        Reply created = postAs(tokens.admin(), WORKSPACES, body);

        assertEquals(201, created.status(), created.text());
    }

    @Test
    @DisplayName("I-57 workspaces: read without a token is rejected")
    void listWithoutCredentialsReturns401() {
        assertUnauthorizedNoToken(getAs(null, WORKSPACES), WORKSPACES);
    }

    @Test
    @DisplayName("I-58 workspaces: write without a token is rejected and stores nothing")
    void createWithoutCredentialsReturns401AndStoresNothing() {
        String body = workspaceBody();
        long before = scalar("SELECT count(*) FROM workspaces");

        Reply created = postAs(null, WORKSPACES, body);

        assertUnauthorizedNoToken(created, WORKSPACES);
        assertEquals(before, scalar("SELECT count(*) FROM workspaces"));
    }

    @Test
    @DisplayName("I-59 workspaces: wrong-tenant token is rejected")
    void wrongTenantTokenReturns401() {
        assertUnauthorizedInvalidToken(getAs(tokens.wrongTenant(), WORKSPACES), WORKSPACES);
    }
}
