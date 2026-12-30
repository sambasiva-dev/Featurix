package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.stream.StreamSupport;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

/** Scenario-level checks of the workspace gate, the team API and the team-aware flag writes, one per test-plan ID. */
class WorkspaceTeamScenariosIT extends TeamFixtures {

    private static final String FEATURES = "/api/v1/features";

    private String dev;
    private String test;
    private String workflow;

    @BeforeEach
    void world() {
        teamWorld();
        dev = envs.get("Dev");
        test = envs.get("Test");
        workflow = text("SELECT id::text FROM workflows LIMIT 1");
    }

    private String wsBody(String name) {
        return "{\"name\":\"" + name + "\",\"description\":\"d\",\"defaultWorkflowId\":\"" + workflow + "\"}";
    }

    private String flag(String name, String workspaceJson, String environment) {
        return "{\"name\":\"" + name + "\",\"description\":\"Toggle\",\"workspaceId\":" + workspaceJson
                + ",\"environmentId\":\"" + environment + "\",\"type\":\"BOOLEAN\",\"value\":{\"enabled\":true}}";
    }

    private static String q(String id) {
        return "\"" + id + "\"";
    }

    private String flagIn(String workspace, String name, String environment) {
        Reply created = postAs(bootstrap(), FEATURES, flag(name, q(workspace), environment));
        assertEquals(201, created.status(), created.text());
        return created.json().path("id").asString();
    }

    private long workspaces() {
        return scalar("SELECT count(*) FROM workspaces");
    }

    // ---- workspace gate -------------------------------------------------------------------------------------

    @Test
    @DisplayName("WST-AUT-02 and WST-WSP-03 Manage-Workspace on one environment writes every workspace")
    void managerWritesEveryWorkspace() {
        String manager = holder("mgr-1", "Manager", test, "Manage-Workspace");

        assertEquals(200, putAs(manager, WORKSPACES + "/" + p, wsBody("Payments renamed")).status());
        assertEquals(200, putAs(manager, WORKSPACES + "/" + s, wsBody("Search renamed")).status());
        assertEquals(201, postAs(manager, WORKSPACES, wsBody("Billing team")).status());
    }

    @Test
    @DisplayName("WST-AUT-03 a renamed role holding Manage-Workspace still writes")
    void renamedRoleStillWrites() {
        String manager = holder("mgr-1", "Manager", dev, "Manage-Workspace");
        String id = roleId("Manager");
        assertEquals(200, putAs(bootstrap(), ROLES + "/" + id, "{\"name\":\"Workspace-Lead\",\"description\":\"d\"}")
                .status());

        assertEquals(201, postAs(manager, WORKSPACES, wsBody("Billing team")).status());
    }

    @Test
    @DisplayName("WST-WSP-04 the bootstrap token writes a workspace")
    void bootstrapWrites() {
        assertEquals(201, postAs(bootstrap(), WORKSPACES, wsBody("Billing team")).status());
    }

    @Test
    @DisplayName("WST-AUT-05 and WST-WSP-05 Manage-Flag does not allow workspace writes; nothing changes")
    void developerCannotWrite() {
        String developer = holder("dev-1", "Developer", dev, "Manage-Flag");
        long before = workspaces();
        String etag = getAs(bootstrap(), WORKSPACES + "/" + p).headers().getETag();

        assertForbidden(postAs(developer, WORKSPACES, wsBody("Billing team")), WORKSPACES);
        assertForbidden(putAs(developer, WORKSPACES + "/" + p, wsBody("Renamed team")), WORKSPACES + "/" + p);
        assertForbidden(deleteAs(developer, WORKSPACES + "/" + s), WORKSPACES + "/" + s);

        assertEquals(before, workspaces());
        assertEquals(etag, getAs(bootstrap(), WORKSPACES + "/" + p).headers().getETag());
    }

    @Test
    @DisplayName("WST-AUT-06 a registered user without assignments reads workspaces but cannot write")
    void bareIsViewOnly() {
        String bare = bare("bare-1");

        assertEquals(200, getAs(bare, WORKSPACES).status());
        assertForbidden(postAs(bare, WORKSPACES, wsBody("Billing team")), WORKSPACES);
    }

    @Test
    @DisplayName("WST-AUT-42 an unregistered token reads and cannot write users or workspaces")
    void unregisteredReadsOnly() {
        assertEquals(200, getAs(nouser(), WORKSPACES).status());
        assertForbidden(postAs(nouser(), "/api/v1/users", "{\"identity\":\"x-1\"}"), "/api/v1/users");
        assertForbidden(postAs(nouser(), WORKSPACES, wsBody("Billing team")), WORKSPACES);
    }

    @Test
    @DisplayName("WST-AUT-10 and WST-WSP-02 a write with a valid token and no stored grant is 403 and stores nothing")
    void noGrantNoWrite() {
        long before = workspaces();

        Reply refused = postAs(nouser(), WORKSPACES, wsBody("Billing team"));

        assertForbidden(refused, WORKSPACES);
        assertEquals(before, workspaces());
    }

    @Test
    @DisplayName("WST-AUT-38 and WST-WSP-07 a forbidden workspace write beats validation, lookup and preconditions")
    void forbiddenBeatsEverything() {
        String unknown = WORKSPACES + "/" + randomId();
        String global = WORKSPACES + "/" + io.featurix.core.workspace.WorkspaceRules.GLOBAL_ID;

        assertForbidden(postAs(nouser(), WORKSPACES, "{}"), WORKSPACES);
        assertForbidden(putAs(nouser(), unknown, wsBody("Billing team")), unknown);
        assertForbidden(deleteAs(nouser(), unknown), unknown);
        assertForbidden(deleteAs(nouser(), global, "abc"), global);
    }

    @Test
    @DisplayName("WST-WSP-08 a permitted caller reaches validation and not-found")
    void permittedReachesValidation() {
        assertEquals(400, postAs(bootstrap(), WORKSPACES, "{}").status());
        assertEquals(404, deleteAs(bootstrap(), WORKSPACES + "/" + randomId()).status());
    }

    @Test
    @DisplayName("WST-WSP-06 (superseded) a team-held Manage-Workspace does not edit even its own workspace")
    void teamHeldManageWorkspaceDoesNotEdit() {
        String token = tm(p, "tm-1", "Manager", dev, "Manage-Workspace");

        assertForbidden(putAs(token, WORKSPACES + "/" + p, wsBody("Payments renamed")), WORKSPACES + "/" + p);
        assertForbidden(putAs(token, WORKSPACES + "/" + s, wsBody("Search renamed")), WORKSPACES + "/" + s);
    }

    @Test
    @DisplayName("WST-AUT-04 (superseded) team Manage-Workspace allows nothing on its own workspace or its team")
    void teamManageWorkspaceAllowsNothing() {
        String token = tm(p, "tm-1", "Manager", dev, "Manage-Workspace");
        String user = registerUser("dev-2").id();

        assertForbidden(putAs(token, teamAssignmentPath(p, user, roleId("Manager"), dev), null),
                teamAssignmentPath(p, user, roleId("Manager"), dev));
    }

    @Test
    @DisplayName("WST-ROL-07 roles restrict workspace writes but not reads")
    void rolesRestrictWorkspaceWrites() {
        String developer = holder("dev-1", "Developer", dev, "Manage-Flag");
        long before = workspaces();

        assertEquals(200, getAs(developer, FEATURES).status());
        assertForbidden(postAs(developer, WORKSPACES, wsBody("Billing team")), WORKSPACES);
        assertForbidden(deleteAs(developer, "/api/v1/environments/" + dev), "/api/v1/environments/" + dev);
        assertEquals(before, workspaces());
    }

    @Test
    @DisplayName("WST-ROL-08 Manage-Workspace in a stored role allows workspace writes")
    void storedRoleAllowsWrites() {
        String manager = holder("mgr-1", "Manager", dev, "Manage-Workspace");

        assertEquals(201, postAs(manager, WORKSPACES, wsBody("Billing team")).status());
    }

    @Test
    @DisplayName("WST-ROL-09 removing Manage-Workspace from a role removes the workspace write")
    void removingTheGrantRemovesTheWrite() {
        String manager = holder("mgr-1", "Manager", dev, "Manage-Workspace");
        long before = workspaces();
        assertEquals(200, deleteAs(bootstrap(),
                ROLES + "/" + roleId("Manager") + "/grants/Manage-Workspace/environments/" + dev).status());

        assertForbidden(postAs(manager, WORKSPACES, wsBody("Billing team")), WORKSPACES);
        assertEquals(before, workspaces());
    }

    @Test
    @DisplayName("WST-WSP-25 a team with assignments does not block the delete")
    void teamDoesNotBlockDelete() {
        for (String name : new String[] {"a-1", "a-2", "a-3"}) {
            tm(p, name, "Role-" + name, dev, "Manage-Flag");
        }

        assertEquals(204, deleteAs(bootstrap(), WORKSPACES + "/" + p).status());
    }

    // ---- team API -------------------------------------------------------------------------------------------

    @Test
    @DisplayName("WST-TEM-02 Global has an empty team")
    void globalTeamIsEmpty() {
        // the per-test truncation removes the seeded row, so it is inserted again exactly as the migration does
        String global = io.featurix.core.workspace.WorkspaceRules.GLOBAL_ID.toString();
        execute("INSERT INTO workspaces (id, name, description, default_workflow_id, version, created_at, updated_at)"
                + " VALUES ('" + global + "', 'Global', 'Shared by the whole organization', '" + workflow
                + "', 1, now(), now())");

        Reply reply = getAs(bootstrap(), teamPath(global));

        assertEquals(200, reply.status());
        assertEquals(global, reply.json().path("workspaceId").asString());
        assertEquals(0, reply.json().path("assignments").size());
    }

    @Test
    @DisplayName("WST-TEM-05 assignments are ordered by identity ignoring case")
    void ordering() {
        String role = createRole("Developer", "d").id();
        String bUser = registerUser("b-user").id();
        String aUser = registerUser("A-user").id();
        assertEquals(200, team(p, bUser, role, test).status());
        assertEquals(200, team(p, aUser, role, dev).status());

        var assignments = getAs(bootstrap(), teamPath(p)).json().path("assignments");

        assertEquals("A-user", assignments.get(0).path("user").path("identity").asString());
        assertEquals("b-user", assignments.get(1).path("user").path("identity").asString());
    }

    @Test
    @DisplayName("WST-TEM-23 removing Admin is an idempotent no-op")
    void removingAdminIsANoOp() {
        String admin = insertAdminRole();
        String user = registerUser("dev-1").id();

        Reply reply = deleteAs(bootstrap(), teamAssignmentPath(p, user, admin, dev));

        assertEquals(200, reply.status());
        assertEquals(0, reply.json().path("assignments").size());
    }

    @Test
    @DisplayName("WST-D-09 removing Admin with an unknown workspace, user or environment is 404 each")
    void removingAdminChecksExistenceFirst() {
        String admin = insertAdminRole();
        String user = registerUser("dev-1").id();

        assertEquals(404, deleteAs(bootstrap(), teamAssignmentPath(randomId(), user, admin, dev)).status());
        assertEquals(404, deleteAs(bootstrap(), teamAssignmentPath(p, randomId(), admin, dev)).status());
        assertEquals(404, deleteAs(bootstrap(), teamAssignmentPath(p, user, admin, randomId())).status());
    }

    @Test
    @DisplayName("WST-D-25 the team after its last assignment is removed is an empty 200, not 404")
    void emptyAfterLastRemoval() {
        String role = createRole("Developer", "d").id();
        String user = registerUser("dev-1").id();
        assertEquals(200, team(p, user, role, dev).status());
        assertEquals(200, deleteAs(bootstrap(), teamAssignmentPath(p, user, role, dev)).status());

        Reply reply = getAs(bootstrap(), teamPath(p));

        assertEquals(200, reply.status());
        assertEquals(0, reply.json().path("assignments").size());
    }

    @Test
    @DisplayName("WST-TEM-49 and 50 the 404 has no internals and a malformed role id is 400")
    void problemsHaveNoInternals() {
        String path = teamPath(randomId());
        Reply missing = getAs(bootstrap(), path);

        assertEquals(404, missing.status());
        assertEquals(path, missing.json().path("instance").asString());
        assertFalse(missing.json().has("stackTrace") || missing.json().has("trace"));
        assertFalse(missing.json().path("detail").asString().matches(".*\\w+\\.\\w+Exception.*"));
        assertEquals(400, deleteAs(bootstrap(), teamAssignmentPath(p, randomId(), "not-a-uuid", dev)).status());
    }

    @Test
    @DisplayName("WST-TEM-32, 33, 35, 36 and 37 who may read and write a team")
    void whoMayWriteAndRead() {
        String direct = holder("dir-1", "Director", dev, "Manage-Workspace");
        String role = createRole("Developer", "d").id();
        String user = registerUser("dev-2").id();
        String teamOnly = tm(p, "tm-1", "Manager", dev, "Manage-Workspace");

        assertEquals(200, putAs(bootstrap(), teamAssignmentPath(p, user, role, dev), null).status());
        assertEquals(200, getAs(bootstrap(), teamPath(p)).status());
        assertEquals(200, putAs(direct, teamAssignmentPath(s, user, role, dev), null).status());
        assertForbidden(getAs(teamOnly, teamPath(p)), teamPath(p));
        assertEquals(200, getAs(direct, teamPath(p)).status());
        assertEquals(200, putAs(bootstrap(), ROLES + "/" + roleId("Director"),
                "{\"name\":\"Workspace-Lead\",\"description\":\"d\"}").status());
        assertEquals(200, getAs(direct, teamPath(p)).status());
    }

    @Test
    @DisplayName("WST-TEM-34 (superseded) a team-only manager cannot write its own team or another [WST-D-14] [WST-D-15]")
    void teamOnlyCannotWriteTeams() {
        String teamOnly = tm(p, "tm-1", "Manager", dev, "Manage-Workspace");
        String role = roleId("Manager");
        String user = registerUser("dev-2").id();

        assertForbidden(putAs(teamOnly, teamAssignmentPath(p, user, role, dev), null),
                teamAssignmentPath(p, user, role, dev));
        assertForbidden(putAs(teamOnly, teamAssignmentPath(s, user, role, dev), null),
                teamAssignmentPath(s, user, role, dev));
        assertEquals(0, getAs(bootstrap(), teamPath(s)).json().path("assignments").size());
    }

    @Test
    @DisplayName("WST-TEM-38, 39 and 40 other callers are refused, 403 beats 404 and 400, no token is 401")
    void otherCallers() {
        String developer = holder("dev-1", "Developer", dev, "Manage-Flag");
        String role = createRole("Tester", "d").id();
        String user = registerUser("dev-2").id();

        for (String token : new String[] {nouser(), developer, bare("bare-1")}) {
            assertForbidden(getAs(token, teamPath(p)), teamPath(p));
            assertForbidden(putAs(token, teamAssignmentPath(p, user, role, dev), null),
                    teamAssignmentPath(p, user, role, dev));
        }
        String unknown = teamPath(randomId());
        assertForbidden(getAs(developer, unknown), unknown);
        assertForbidden(putAs(developer, teamAssignmentPath(p, "not-a-uuid", role, dev), null),
                teamAssignmentPath(p, "not-a-uuid", role, dev));
        assertEquals(404, getAs(bootstrap(), unknown).status());
        assertEquals(400, putAs(bootstrap(), teamAssignmentPath(p, "not-a-uuid", role, dev), null).status());
        assertUnauthorizedNoToken(getAs(null, teamPath(p)), teamPath(p));
        assertEquals(0, getAs(bootstrap(), teamPath(p)).json().path("assignments").size());
    }

    // ---- flags through a team --------------------------------------------------------------------------------

    @Test
    @DisplayName("WST-TEM-26 a team Edit-Flag grant allows a flag update in its workspace")
    void teamUpdates() {
        String token = tm(p, "tester-1", "Tester", test, "Edit-Flag");
        String id = flagIn(p, "payments-api", test);

        assertEquals(200, putAs(token, FEATURES + "/" + id, flag("payments-api", q(p), test)).status());
    }

    @Test
    @DisplayName("WST-TEM-27 and WST-FLG-15 a team grant does not reach another workspace [WST-AUT-23]")
    void teamDoesNotReachAnotherWorkspace() {
        String token = tm(p, "dev-1", "Developer", dev, "Manage-Flag");
        String theirs = flagIn(s, "search-api", dev);
        String etag = getAs(bootstrap(), FEATURES + "/" + theirs).headers().getETag();

        assertForbidden(postAs(token, FEATURES, flag("billing-api", q(s), dev)), FEATURES);
        assertForbidden(putAs(token, FEATURES + "/" + theirs, flag("search-api", q(s), dev)),
                FEATURES + "/" + theirs);

        assertEquals(1L, scalar("SELECT count(*) FROM feature_flags"));
        assertEquals(etag, getAs(bootstrap(), FEATURES + "/" + theirs).headers().getETag());
    }

    @Test
    @DisplayName("WST-TEM-28 and WST-AUT-26 a team grant does not reach a shared flag: its owner's team decides")
    void sharedFlagBelongsToItsOwner() {
        String token = tm(s, "dev-1", "Developer", dev, "Manage-Flag");
        Reply created = postAs(bootstrap(), FEATURES, "{\"name\":\"shared-api\",\"description\":\"d\",\"workspaceId\":\""
                + p + "\",\"environmentId\":\"" + dev + "\",\"type\":\"BOOLEAN\",\"value\":{\"enabled\":true},"
                + "\"sharedWorkspaces\":[\"" + s + "\"]}");
        assertEquals(201, created.status(), created.text());
        String id = created.json().path("id").asString();
        String etag = getAs(bootstrap(), FEATURES + "/" + id).headers().getETag();

        assertForbidden(putAs(token, FEATURES + "/" + id, flag("shared-api", q(p), dev)), FEATURES + "/" + id);

        assertEquals(etag, getAs(bootstrap(), FEATURES + "/" + id).headers().getETag());
    }
}
