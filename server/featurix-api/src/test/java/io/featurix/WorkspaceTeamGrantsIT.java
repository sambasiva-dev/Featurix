package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** What a team assignment does and does not grant. */
class WorkspaceTeamGrantsIT extends TeamFixtures {

    @BeforeEach
    void world() {
        teamWorld();
    }

    @Test
    @DisplayName("fixture self-check: tm() leaves the user's direct assignments empty and one team row")
    void fixtureSelfCheck() {
        tm(p, "dev-1", "Developer", envs.get("Dev"), "Manage-Flag");

        assertEquals(0, getUser(userId("dev-1")).body().path("assignments").size());
        assertEquals(1L, scalar("SELECT count(*) FROM workspace_team_assignments"));
    }

    @Test
    @DisplayName("WST-TEM-24 a team Manager@Dev holder cannot write roles, and the role count is unchanged")
    void teamRightsDoNotAdminister() {
        String token = tm(p, "mgr-1", "Manager", envs.get("Dev"), "Manage-Workspace", "Manage-Flag");
        long before = roleCount();

        Reply refused = postAs(token, ROLES, VALID_ROLE_BODY);

        assertForbidden(refused, ROLES);
        assertEquals(before, roleCount());
    }
}
