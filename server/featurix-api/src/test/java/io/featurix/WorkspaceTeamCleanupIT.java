package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Team rows follow their parents: deletes cascade, and a re-registered identity gets nothing back. Also freshness. */
class WorkspaceTeamCleanupIT extends TeamFixtures {

    private static final String FEATURES = "/api/v1/features";

    private String dev;

    @BeforeEach
    void world() {
        teamWorld();
        dev = envs.get("Dev");
    }

    private long rows() {
        return scalar("SELECT count(*) FROM workspace_team_assignments");
    }

    private String flag(String name, String workspace) {
        return "{\"name\":\"" + name + "\",\"description\":\"Toggle\",\"workspaceId\":\"" + workspace
                + "\",\"environmentId\":\"" + dev + "\",\"type\":\"BOOLEAN\",\"value\":{\"enabled\":true}}";
    }

    @Test
    @DisplayName("WST-TEM-41 and 42 deleting a role removes its team rows and nothing else [WST-USR-07]")
    void roleDelete() {
        tm(p, "dev-1", "Developer", dev, "Manage-Flag");
        tm(p, "dev-2", "Tester", dev, "Edit-Flag");

        assertEquals(204, deleteAs(bootstrap(), ROLES + "/" + roleId("Developer")).status());

        assertEquals(1L, rows());
        assertEquals(2L, scalar("SELECT count(*) FROM users"));
    }

    @Test
    @DisplayName("WST-TEM-43 deleting a user removes its team rows; the role stays [WST-USR-09]")
    void userDelete() {
        tm(p, "dev-1", "Developer", dev, "Manage-Flag");

        assertEquals(204, deleteAs(bootstrap(), "/api/v1/users/" + userId("dev-1")).status());

        assertEquals(0L, rows());
        assertEquals(1L, scalar("SELECT count(*) FROM roles WHERE name = 'Developer'"));
    }

    @Test
    @DisplayName("WST-TEM-44 and WST-WSP-24, 25 deleting a workspace with team rows succeeds and removes them")
    void workspaceDelete() {
        tm(p, "dev-1", "Developer", dev, "Manage-Flag");
        tm(p, "dev-2", "Tester", dev, "Edit-Flag");
        tm(p, "dev-3", "Viewer", dev, "View-Flag");
        tm(s, "dev-4", "Auditor", dev, "View-Flag");

        assertEquals(204, deleteAs(bootstrap(), WORKSPACES + "/" + p).status());

        assertEquals(1L, rows());
        assertEquals(404, getAs(bootstrap(), teamPath(p)).status());
    }

    @Test
    @DisplayName("WST-TEM-45 deleting an environment removes the team rows on it")
    void environmentDelete() {
        String other = createEnvironment("Spare");
        String role = createRole("Developer", "d").id();
        String user = registerUser("dev-1").id();
        assertEquals(200, team(p, user, role, other).status());

        assertEquals(204, deleteAs(bootstrap(), "/api/v1/environments/" + other).status());

        assertEquals(0L, rows());
    }

    @Test
    @DisplayName("WST-USR-02 and 04 a re-registered identity does not regain team rights")
    void reRegistration() {
        String token = tm(p, "dev-1", "Developer", dev, "Manage-Flag");
        assertEquals(204, deleteAs(bootstrap(), "/api/v1/users/" + userId("dev-1")).status());
        registerUser("dev-1");

        assertForbidden(postAs(token, FEATURES, flag("payments-api", p)), FEATURES);
        assertEquals(0L, rows());
    }

    @Test
    @DisplayName("WST-TEM-30 and 31 direct and team grants combine; a team-only user shows no assignments [WST-AUT-27]")
    void directAndTeamCombine() {
        String token = tm(p, "dev-1", "Developer", dev, "Manage-Flag");
        String user = userId("dev-1");

        assertEquals(0, getUser(user).body().path("assignments").size());
        assertEquals(0, getUser(user).body().path("effectiveGrants").size());
        String tester = createRole("Tester", "d").id();
        assertEquals(200, addGrant(tester, "Edit-Flag", envs.get("Test")).status());
        assertEquals(200, assign(user, tester, envs.get("Test")).status());

        assertEquals(201, postAs(token, FEATURES, flag("payments-api", p)).status());
        String flagId = scalarText("SELECT id::text FROM feature_flags LIMIT 1");
        assertEquals(200, getAs(token, FEATURES + "/" + flagId).status());
    }

    @Test
    @DisplayName("WST-TEM-47 and 48 a team add is effective on the next write, a team removal on the next refusal")
    void freshness() {
        String token = tm(p, "dev-1", "Developer", dev, "Manage-Flag");
        String user = userId("dev-1");
        String role = roleId("Developer");
        assertEquals(201, postAs(token, FEATURES, flag("payments-api", p)).status());
        assertEquals(200, deleteAs(bootstrap(), teamAssignmentPath(p, user, role, dev)).status());

        assertForbidden(postAs(token, FEATURES, flag("payments-b", p)), FEATURES);
        assertEquals(1L, scalar("SELECT count(*) FROM feature_flags"));
        assertEquals(200, team(p, user, role, dev).status());
        assertEquals(201, postAs(token, FEATURES, flag("payments-b", p)).status());
    }

    private String scalarText(String sql) {
        return text(sql);
    }
}
