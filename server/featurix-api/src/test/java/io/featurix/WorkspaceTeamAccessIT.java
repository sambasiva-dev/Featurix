package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

/** Who may read and write a team over HTTP, and what a team-only manager can and cannot reach. */
class WorkspaceTeamAccessIT extends TeamFixtures {

    private String dev;

    @BeforeEach
    void world() {
        teamWorld();
        dev = envs.get("Dev");
    }

    @Test
    @DisplayName("WST-TEM-32 to 36 a team-only manager writes its own team, not another; reads need the user-read rule")
    void scopedToTheOwnWorkspace() {
        String manager = tm(p, "tm-1", "Manager", dev, "Manage-Workspace");
        String role = roleId("Manager");
        String user = registerUser("dev-2").id();

        assertEquals(200, putAs(manager, teamAssignmentPath(p, user, role, dev), null).status());
        assertForbidden(putAs(manager, teamAssignmentPath(s, user, role, dev), null),
                teamAssignmentPath(s, user, role, dev));
        assertForbidden(deleteAs(manager, teamAssignmentPath(s, user, role, dev)),
                teamAssignmentPath(s, user, role, dev));
        assertEquals(200, deleteAs(manager, teamAssignmentPath(p, user, role, dev)).status());
        assertForbidden(getAs(manager, teamPath(p)), teamPath(p));
    }

    @Test
    @DisplayName("WST-AUT-11 and WST-D-13 a registered-nobody reads collections but not users or teams; team POST/PUT/PATCH are 403 then 405")
    void nobodyAndNoHandlers() {
        for (String path : new String[] {"/api/v1/roles", "/api/v1/environments", "/api/v1/workflows",
                "/api/v1/workspaces", "/api/v1/features"}) {
            assertEquals(200, getAs(nouser(), path).status(), path);
        }
        assertForbidden(getAs(nouser(), "/api/v1/users"), "/api/v1/users");
        assertForbidden(getAs(nouser(), teamPath(p)), teamPath(p));
        for (HttpMethod method : new HttpMethod[] {HttpMethod.POST, HttpMethod.PUT, HttpMethod.PATCH}) {
            assertForbidden(send(method, teamPath(p), bearer(nouser()), "{}"), teamPath(p));
            assertEquals(405, send(method, teamPath(p), bearer(bootstrap()), "{}").status(), method.name());
        }
    }

    @Test
    @DisplayName("WST-D-15 and D-16 a team-only manager assigns within its team but administers nothing else")
    void noAdministration() {
        String manager = tm(p, "tm-1", "Manager", dev, "Manage-Workspace");
        String role = roleId("Manager");
        String user = registerUser("dev-2").id();
        assertEquals(200, putAs(manager, teamAssignmentPath(p, user, role, dev), null).status());
        String second = tokens.withIdentity(TestTokens.IDENTITY_CLAIM, "dev-2");

        assertForbidden(getAs(manager, "/api/v1/users"), "/api/v1/users");
        assertForbidden(postAs(manager, ROLES, VALID_ROLE_BODY), ROLES);
        assertForbidden(postAs(manager, "/api/v1/environments", "{\"name\":\"Qa\"}"), "/api/v1/environments");
        assertForbidden(postAs(manager, "/api/v1/workflows", "{}"), "/api/v1/workflows");
        assertForbidden(postAs(manager, WORKSPACES, "{}"), WORKSPACES);
        assertForbidden(deleteAs(manager, WORKSPACES + "/" + p), WORKSPACES + "/" + p);
        assertForbidden(postAs(second, WORKSPACES, "{}"), WORKSPACES);
        assertEquals(400, putAs(second, WORKSPACES + "/" + p, "{}").status());
        assertForbidden(putAs(second, WORKSPACES + "/" + s, "{}"), WORKSPACES + "/" + s);
    }

    @Test
    @DisplayName("WST-D-18 denial reasons: user not registered, missing grant, never 'not an administrator'")
    void reasonsAreRecorded() {
        String developer = holder("dev-1", "Developer", dev, "Manage-Flag");
        for (String token : new String[] {cc(), nouser(), developer}) {
            Reply reply = postAs(token, WORKSPACES, "{}");
            assertEquals(403, reply.status());
            assertFalse(reply.text().contains("not an administrator"));
        }
    }
}
