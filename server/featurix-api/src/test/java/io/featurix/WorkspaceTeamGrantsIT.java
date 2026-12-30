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

    private String flag(String name, String workspace, String environment) {
        return "{\"name\":\"" + name + "\",\"description\":\"Toggle\",\"workspaceId\":" + workspace
                + ",\"environmentId\":\"" + environment + "\",\"type\":\"BOOLEAN\",\"value\":{\"enabled\":true}}";
    }

    @Test
    @DisplayName("WST-TEM-25, 29 and WST-FLG-14 a team Manage-Flag holder creates in its team's workspace and environment only [WST-AUT-21] [WST-AUT-24]")
    void teamCreatesFlagsInItsWorkspaceOnly() {
        String token = tm(p, "dev-1", "Developer", envs.get("Dev"), "Manage-Flag");
        String features = "/api/v1/features";

        assertEquals(201, postAs(token, features, flag("payments-api", "\"" + p + "\"", envs.get("Dev"))).status());
        assertForbidden(postAs(token, features, flag("search-api", "\"" + s + "\"", envs.get("Dev"))), features);
        assertForbidden(postAs(token, features, flag("payments-b", "\"" + p + "\"", envs.get("Test"))), features);
        assertForbidden(postAs(token, features, flag("payments-c", "null", envs.get("Dev"))), features);
        assertForbidden(postAs(token, features, flag("payments-d", "\"nope\"", envs.get("Dev"))), features);
        assertEquals(1L, scalar("SELECT count(*) FROM feature_flags"));
    }

    @Test
    @DisplayName("WST-AUT-29 a direct holder still creates whatever the workspaceId says [WST-FLG-14]")
    void directHolderIgnoresTheWorkspaceField() {
        String token = holder("dev-9", "Developer", envs.get("Dev"), "Manage-Flag");

        assertEquals(201, postAs(token, "/api/v1/features",
                flag("payments-api", "\"" + p + "\"", envs.get("Dev"))).status());
    }
}
