package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

/** Workspace writes are decided by Manage-Workspace; a team-only grant edits its own workspace and nothing else. */
class WorkspaceWriteAuthorizationIT extends TeamFixtures {

    private String workflow;

    @BeforeEach
    void world() {
        teamWorld();
        workflow = scalarText("SELECT id::text FROM workflows LIMIT 1");
    }

    private String scalarText(String sql) {
        return text(sql);
    }

    private String body(String name) {
        return "{\"name\":\"" + name + "\",\"description\":\"d\",\"defaultWorkflowId\":\"" + workflow + "\"}";
    }

    @Test
    @DisplayName("WST-WSP-01 to 05 a direct Manage-Workspace holder creates, edits and deletes; others get 403")
    void directHolderWrites() {
        String manager = holder("mgr-1", "Manager", envs.get("Dev"), "Manage-Workspace");
        String developer = holder("dev-1", "Developer", envs.get("Dev"), "Manage-Flag");

        Reply created = postAs(manager, WORKSPACES, body("Billing team"));
        assertEquals(201, created.status(), created.text());
        String id = created.json().path("id").asString();
        assertEquals(200, putAs(manager, WORKSPACES + "/" + id, body("Billing team renamed")).status());
        assertEquals(204, deleteAs(manager, WORKSPACES + "/" + id).status());

        assertForbidden(postAs(developer, WORKSPACES, body("Nope team")), WORKSPACES);
        assertForbidden(postAs(nouser(), WORKSPACES, body("Nope team")), WORKSPACES);
        assertForbidden(postAs(cc(), WORKSPACES, body("Nope team")), WORKSPACES);
        assertForbidden(postAs(bare("bare-1"), WORKSPACES, body("Nope team")), WORKSPACES);
        assertEquals(2L, scalar("SELECT count(*) FROM workspaces"));
    }

    @Test
    @DisplayName("a team-held Manage-Workspace changes nothing: a team manages flags only, so every workspace write is 403")
    void teamHeldManageWorkspaceIsInert() {
        String token = tm(p, "tm-1", "Manager", envs.get("Dev"), "Manage-Workspace");

        assertForbidden(putAs(token, WORKSPACES + "/" + p, body("Payments renamed")), WORKSPACES + "/" + p);
        assertForbidden(putAs(token, WORKSPACES + "/" + s, body("Search renamed")), WORKSPACES + "/" + s);
        assertForbidden(postAs(token, WORKSPACES, body("Billing team")), WORKSPACES);
        assertForbidden(deleteAs(token, WORKSPACES + "/" + p), WORKSPACES + "/" + p);
        assertEquals(2L, scalar("SELECT count(*) FROM workspaces"));
    }

    @Test
    @DisplayName("WST-WSP-10 to 12 403 comes before validation, lookup and PATCH handling")
    void checkOrder() {
        String token = nouser();
        String unknown = WORKSPACES + "/" + randomId();

        assertForbidden(postAs(token, WORKSPACES, "{}"), WORKSPACES);
        assertForbidden(putAs(token, unknown, "{}"), unknown);
        assertForbidden(deleteAs(token, unknown), unknown);
        assertForbidden(send(HttpMethod.PATCH, unknown, bearer(token), "{}"), unknown);
        assertEquals(404, deleteAs(bootstrap(), unknown).status());
        assertEquals(400, postAs(bootstrap(), WORKSPACES, "{}").status());
    }

    @Test
    @DisplayName("WST-WSP-26 reads stay open to every valid token")
    void readsStayOpen() {
        assertEquals(200, getAs(nouser(), WORKSPACES).status());
        assertEquals(200, getAs(cc(), WORKSPACES + "/" + p).status());
    }

    @Test
    @DisplayName("WST-D-19 and 20 stage 1 answers for a malformed workspace id are kept: 400 for bootstrap on PUT, DELETE, GET")
    void malformedIdStatusIsRecordedAndKept() {
        String path = WORKSPACES + "/not-a-uuid";

        int put = putAs(bootstrap(), path, body("Anything team")).status();
        int delete = deleteAs(bootstrap(), path).status();
        int get = getAs(bootstrap(), path).status();

        // recorded from stage 1 behaviour (a malformed path variable is a 400 problem); the gate must not change it
        assertEquals(400, put);
        assertEquals(400, delete);
        assertEquals(400, get);
        assertForbidden(putAs(nouser(), path, "{}"), path);
    }
}
