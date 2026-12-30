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
    @DisplayName("team writes need an administrator or a direct Manage-Workspace; a team-held one does nothing")
    void teamWritesNeedADirectManager() {
        String teamOnly = tm(p, "tm-1", "Manager", dev, "Manage-Workspace");
        String role = roleId("Manager");
        String user = registerUser("dev-2").id();
        String direct = holder("dir-1", "Director", dev, "Manage-Workspace");

        assertForbidden(putAs(teamOnly, teamAssignmentPath(p, user, role, dev), null),
                teamAssignmentPath(p, user, role, dev));
        assertForbidden(deleteAs(teamOnly, teamAssignmentPath(p, user, role, dev)),
                teamAssignmentPath(p, user, role, dev));
        assertForbidden(getAs(teamOnly, teamPath(p)), teamPath(p));
        assertEquals(200, putAs(direct, teamAssignmentPath(s, user, role, dev), null).status());
        assertEquals(200, deleteAs(direct, teamAssignmentPath(s, user, role, dev)).status());
        assertEquals(200, getAs(direct, teamPath(p)).status());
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
    @DisplayName("WST-D-16 a team-only manager administers nothing")
    void noAdministration() {
        String manager = tm(p, "tm-1", "Manager", dev, "Manage-Workspace");

        assertForbidden(getAs(manager, "/api/v1/users"), "/api/v1/users");
        assertForbidden(postAs(manager, ROLES, VALID_ROLE_BODY), ROLES);
        assertForbidden(postAs(manager, "/api/v1/environments", "{\"name\":\"Qa\"}"), "/api/v1/environments");
        assertForbidden(postAs(manager, "/api/v1/workflows", "{}"), "/api/v1/workflows");
        assertForbidden(postAs(manager, WORKSPACES, "{}"), WORKSPACES);
        assertForbidden(deleteAs(manager, WORKSPACES + "/" + p), WORKSPACES + "/" + p);
        assertForbidden(putAs(manager, WORKSPACES + "/" + p, "{}"), WORKSPACES + "/" + p);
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
