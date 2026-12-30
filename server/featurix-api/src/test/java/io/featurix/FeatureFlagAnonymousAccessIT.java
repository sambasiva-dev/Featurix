package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.featurix.core.workspace.WorkspaceRules;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Feature flag endpoints require a valid token. FIT-ANON-01 and FIT-ANON-02 are now the 401 cases (I-67, I-68). Like
 * the flag base class, each test starts with one workflow and the Global workspace row that the shared truncation
 * removes.
 */
@Tag("integration")
class FeatureFlagAnonymousAccessIT extends AbstractSecurityIT {

    private static final String FEATURES = "/api/v1/features";

    private String owner;
    private String dev;

    @BeforeEach
    void seedFixture() {
        dev = createEnvironment("Dev");
        String workflow = createWorkflow(workflowBody("Release path", "Main route",
                dev, createEnvironment("Test"))).id();
        execute("INSERT INTO workspaces (id, name, description, default_workflow_id, version, created_at, updated_at)"
                + " VALUES ('" + WorkspaceRules.GLOBAL_ID + "', 'Global', 'Shared by the whole organization', '"
                + workflow + "', 1, now(), now())");
        Response team = read(client.post().uri("/api/v1/workspaces")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"Payments team\",\"description\":\"Team workspace\",\"defaultWorkflowId\":\""
                        + workflow + "\"}")
                .exchange());
        assertEquals(201, team.status(), () -> team.body().toString());
        owner = team.id();
    }

    private String flagBody() {
        return "{\"name\":\"payments-api\",\"description\":\"Toggle for the team\",\"workspaceId\":\"" + owner
                + "\",\"environmentId\":\"" + dev + "\",\"type\":\"BOOLEAN\",\"value\":{\"enabled\":true}}";
    }

    @Test
    @DisplayName("I-65 feature flags: read with a valid token succeeds")
    void readWithValidTokenReturns200() {
        Reply list = getAs(tokens.noRoles(), FEATURES);

        assertEquals(200, list.status(), list.text());
        assertTrue(list.json().isArray());
    }

    @Test
    @DisplayName("I-66 feature flags: write with an administrator token succeeds, one without a grant is refused")
    void writeWithValidTokenReturns201() {
        Reply refused = postAs(tokens.noRoles(), FEATURES, flagBody());
        assertForbidden(refused, FEATURES);

        Reply created = postAs(tokens.admin(), FEATURES, flagBody());

        assertEquals(201, created.status(), created.text());
        assertEquals("PAYMENTS-API", created.json().path("name").asString());
    }

    @Test
    @DisplayName("I-67 feature flags: read without a token is rejected (FIT-ANON-01)")
    void listWithoutAuthorizationReturns401() {
        assertUnauthorizedNoToken(getAs(null, FEATURES), FEATURES);
    }

    @Test
    @DisplayName("I-68 feature flags: write without a token is rejected and stores nothing (FIT-ANON-02)")
    void createWithoutAuthorizationReturns401() {
        long before = scalar("SELECT count(*) FROM feature_flags");

        Reply created = postAs(null, FEATURES, flagBody());

        assertUnauthorizedNoToken(created, FEATURES);
        assertEquals(before, scalar("SELECT count(*) FROM feature_flags"));
    }

    @Test
    @DisplayName("I-69 feature flags: token with a bad signature is rejected")
    void badSignatureTokenReturns401() {
        assertUnauthorizedInvalidToken(getAs(TestTokens.tampered(tokens.noRoles()), FEATURES), FEATURES);
    }
}
