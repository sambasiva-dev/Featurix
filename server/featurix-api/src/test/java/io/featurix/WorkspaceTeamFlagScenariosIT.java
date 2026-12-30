package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

/** Flag, role and workspace-delete scenarios of the test plan that run over HTTP with no stubbed repository. */
class WorkspaceTeamFlagScenariosIT extends TeamFixtures {

    private static final String FEATURES = "/api/v1/features";

    private String dev;
    private String test;

    @BeforeEach
    void world() {
        teamWorld();
        dev = envs.get("Dev");
        test = envs.get("Test");
    }

    private String flag(String name, String workspace, String environment) {
        return "{\"name\":\"" + name + "\",\"description\":\"Toggle\",\"workspaceId\":" + workspace
                + ",\"environmentId\":" + environment + ",\"type\":\"BOOLEAN\",\"value\":{\"enabled\":true}}";
    }

    private static String q(String id) {
        return "\"" + id + "\"";
    }

    private String existingFlag(String name, String environment) {
        Reply created = postAs(bootstrap(), FEATURES, flag(name, q(p), q(environment)));
        assertEquals(201, created.status(), created.text());
        return created.json().path("id").asString();
    }

    private long flags() {
        return scalar("SELECT count(*) FROM feature_flags");
    }

    @Test
    @DisplayName("WST-AUT-19 a grant on another environment does not count for create")
    void otherEnvironmentForCreate() {
        String developer = holder("dev-1", "Developer", dev, "Manage-Flag");

        assertForbidden(postAs(developer, FEATURES, flag("payments-api", q(p), q(test))), FEATURES);
        assertEquals(0L, flags());
    }

    @Test
    @DisplayName("WST-AUT-20 view grants alone do not allow flag writes")
    void viewsAloneDoNotWrite() {
        String viewer = holder("view-1", "Viewer", dev, "View-Flag");
        String id = existingFlag("payments-api", dev);

        assertForbidden(postAs(viewer, FEATURES, flag("other-api", q(p), q(dev))), FEATURES);
        assertForbidden(putAs(viewer, FEATURES + "/" + id, flag("payments-api", q(p), q(dev))),
                FEATURES + "/" + id);
        assertEquals(1L, flags());
    }

    @Test
    @DisplayName("WST-AUT-28 existence is not revealed to a non-administrator")
    void existenceNotRevealed() {
        String token = tm(p, "dev-1", "Developer", dev, "Manage-Flag");
        String missing = FEATURES + "/" + randomId();

        assertForbidden(putAs(token, missing, flag("payments-api", q(p), q(dev))), missing);
        assertForbidden(postAs(token, FEATURES, flag("payments-api", q(randomId()), q(dev))), FEATURES);
        assertEquals(404, putAs(bootstrap(), missing, flag("payments-api", q(p), q(dev))).status());
        assertEquals(400, postAs(bootstrap(), FEATURES, flag("payments-api", q(randomId()), q(dev))).status());
    }

    @Test
    @DisplayName("WST-AUT-30 a direct grant keeps today's validation answer for an unknown workspace")
    void directHolderGetsValidation() {
        String developer = holder("dev-1", "Developer", dev, "Manage-Flag");

        Reply reply = postAs(developer, FEATURES, flag("payments-api", q(randomId()), q(dev)));

        assertEquals(400, reply.status(), reply.text());
        assertEquals("workspaceId", reply.json().path("errors").get(0).path("field").asString());
        assertEquals("UNKNOWN_WORKSPACE", reply.json().path("errors").get(0).path("code").asString());
    }

    @Test
    @DisplayName("WST-AUT-31 a missing or malformed environment is 403 for a non-administrator, 400 for an administrator")
    void missingEnvironment() {
        String developer = holder("dev-1", "Developer", dev, "Manage-Flag");
        String noEnvironment = "{\"name\":\"payments-api\",\"description\":\"d\",\"workspaceId\":\"" + p
                + "\",\"type\":\"BOOLEAN\",\"value\":{\"enabled\":true}}";

        assertForbidden(postAs(developer, FEATURES, noEnvironment), FEATURES);
        assertForbidden(postAs(developer, FEATURES, flag("payments-api", q(p), "\"not-a-uuid\"")), FEATURES);
        assertEquals(400, postAs(bootstrap(), FEATURES, noEnvironment).status());
    }

    @Test
    @DisplayName("WST-AUT-32 a registered user without assignments is view-only on flags")
    void bareReadsOnly() {
        String bare = bare("bare-1");

        assertEquals(200, getAs(bare, FEATURES).status());
        assertForbidden(postAs(bare, FEATURES, flag("payments-api", q(p), q(dev))), FEATURES);
    }

    @Test
    @DisplayName("WST-AUT-33 revoking a direct assignment stops the next write")
    void revokingStopsWrites() {
        String token = holder("dev-1", "Developer", dev, "Manage-Flag");
        String user = userId("dev-1");
        assertEquals(201, postAs(token, FEATURES, flag("payments-api", q(p), q(dev))).status());
        assertEquals(200, unassign(user, roleId("Developer"), dev).status());

        assertForbidden(postAs(token, FEATURES, flag("payments-b", q(p), q(dev))), FEATURES);
        assertEquals(1L, flags());
    }

    @Test
    @DisplayName("WST-AUT-39 a forbidden team write beats not-found and validation")
    void forbiddenTeamWrite() {
        String developer = holder("dev-1", "Developer", dev, "Manage-Flag");
        String role = roleId("Developer");

        String unknownWorkspace = teamAssignmentPath(randomId(), randomId(), role, dev);
        String badUser = teamAssignmentPath(p, "not-a-uuid", role, dev);

        assertForbidden(putAs(developer, unknownWorkspace, null), unknownWorkspace);
        assertForbidden(putAs(developer, badUser, null), badUser);
    }

    @Test
    @DisplayName("WST-FLG-11 and 18 to 20 flag reads need a valid token: any token reads, none or a bad signature is 401")
    void flagReadsAndTokens() {
        assertEquals(200, getAs(nouser(), FEATURES).status());
        assertUnauthorizedNoToken(getAs(null, FEATURES), FEATURES);
        assertUnauthorizedInvalidToken(getAs(tokens.signedByOtherKey(), FEATURES), FEATURES);
    }

    @Test
    @DisplayName("WST-FLG-12, 13 and 17 a write with a token and no grant is 403; the bootstrap token writes")
    void flagWritesNeedAGrant() {
        assertForbidden(postAs(nouser(), FEATURES, flag("payments-api", q(p), q(dev))), FEATURES);
        assertEquals(0L, flags());
        assertEquals(201, postAs(bootstrap(), FEATURES, flag("payments-api", q(p), q(dev))).status());
    }

    @Test
    @DisplayName("WST-FLG-16 Edit-Flag updates a flag but cannot create one")
    void editUpdatesButCannotCreate() {
        String editor = holder("ed-1", "Tester", dev, "Edit-Flag");
        String id = existingFlag("payments-api", dev);

        assertEquals(200, putAs(editor, FEATURES + "/" + id, flag("payments-api", q(p), q(dev))).status());
        assertForbidden(postAs(editor, FEATURES, flag("other-api", q(p), q(dev))), FEATURES);
    }

    @Test
    @DisplayName("WST-FLG-19 a flag write without a token is 401 and stores nothing")
    void flagWriteWithoutToken() {
        assertUnauthorizedNoToken(postAs(null, FEATURES, flag("payments-api", q(p), q(dev))), FEATURES);
        assertEquals(0L, flags());
    }

    @Test
    @DisplayName("WST-ROL-01 to 06 and 10 role reads, administrator writes, refusals and missing tokens")
    void roleAccess() {
        String admin = storedAdmin("adm-1", dev);

        assertEquals(200, getAs(nouser(), ROLES).status());
        assertEquals(201, postAs(bootstrap(), ROLES, "{\"name\":\"Auditor-1\",\"description\":\"d\"}").status());
        assertEquals(201, postAs(admin, ROLES, "{\"name\":\"Auditor-2\",\"description\":\"d\"}").status());
        long before = roleCount();
        assertForbidden(postAs(nouser(), ROLES, VALID_ROLE_BODY), ROLES);
        assertEquals(before, roleCount());
        assertUnauthorizedNoToken(getAs(null, ROLES), ROLES);
        assertUnauthorizedNoToken(postAs(null, ROLES, VALID_ROLE_BODY), ROLES);
        assertUnauthorizedNoToken(deleteAs(null, "/api/v1/environments/" + test), "/api/v1/environments/" + test);
    }

    @Test
    @DisplayName("WST-WSP-19 and 20 a workspace in use names each flag with its environment's current name")
    void deleteDetailNamesFlagsWithEnvironments() {
        existingFlag("payments-api", dev);
        existingFlag("payments-api", test);
        assertEquals(200, putAs(bootstrap(), "/api/v1/environments/" + dev, "{\"name\":\"Development\"}").status());

        Reply refused = deleteAs(bootstrap(), WORKSPACES + "/" + p);

        assertEquals(409, refused.status(), refused.text());
        String detail = refused.json().path("detail").asString();
        assertTrue(detail.contains("PAYMENTS-API (Development)"), detail);
        assertTrue(detail.contains("PAYMENTS-API (Test)"), detail);
        assertFalse(detail.contains("(Dev)"), detail);
    }

    @Test
    @DisplayName("WST-D-12 the direct holder is not re-answered: stage 1 statuses for unusable update bodies are kept")
    void directHolderKeepsStageOneStatuses() {
        String editor = holder("ed-1", "Tester", dev, "Edit-Flag");
        String id = existingFlag("payments-api", dev);
        String path = FEATURES + "/" + id;
        String noWorkspace = "{\"name\":\"payments-api\",\"description\":\"d\",\"environmentId\":\"" + dev
                + "\",\"type\":\"BOOLEAN\",\"value\":{\"enabled\":true}}";

        assertEquals(400, send(HttpMethod.PUT, path, bearer(editor), "{not json").status());
        assertEquals(400, send(HttpMethod.PUT, path, bearer(editor), noWorkspace).status());
        var textPlain = client.put().uri(path).headers(h -> h.setBearerAuth(editor))
                .contentType(org.springframework.http.MediaType.TEXT_PLAIN).bodyValue("hello").exchange()
                .expectBody().returnResult();
        assertTrue(textPlain.getStatus().is4xxClientError() && textPlain.getStatus().value() != 403,
                "status " + textPlain.getStatus());
        assertEquals(404, putAs(bootstrap(), FEATURES + "/" + randomId(), flag("payments-api", q(p), q(dev))).status());
    }
}
