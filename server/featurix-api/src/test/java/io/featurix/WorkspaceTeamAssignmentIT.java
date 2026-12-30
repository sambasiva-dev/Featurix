package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Adding and removing team assignments over HTTP: shape, idempotency, 404 before 409, Admin, no side effects. */
class WorkspaceTeamAssignmentIT extends TeamFixtures {

    private String role;
    private String user;

    @BeforeEach
    void world() {
        teamWorld();
        role = createRole("Developer", "d").id();
        user = registerUser("dev-1").id();
    }

    private long teamRows() {
        return scalar("SELECT count(*) FROM workspace_team_assignments");
    }

    @Test
    @DisplayName("WST-TEM-10 adding returns the team with the assignment, and again changes nothing")
    void addIsIdempotent() {
        Reply first = team(p, user, role, envs.get("Dev"));
        Reply again = team(p, user, role, envs.get("Dev"));

        assertEquals(200, first.status(), first.text());
        assertEquals(1, first.json().path("assignments").size());
        assertEquals("dev-1", first.json().path("assignments").get(0).path("user").path("identity").asString());
        assertEquals(200, again.status());
        assertEquals(first.json(), again.json());
        assertEquals(1L, teamRows());
    }

    @Test
    @DisplayName("WST-TEM-11 a user holds several roles and environments and several teams")
    void severalAssignments() {
        String tester = createRole("Tester", "d").id();
        assertEquals(200, team(p, user, role, envs.get("Dev")).status());
        assertEquals(200, team(p, user, role, envs.get("Test")).status());
        assertEquals(200, team(p, user, tester, envs.get("Dev")).status());
        assertEquals(200, team(s, user, role, envs.get("Dev")).status());

        assertEquals(3, getAs(bootstrap(), teamPath(p)).json().path("assignments").size());
        assertEquals(1, getAs(bootstrap(), teamPath(s)).json().path("assignments").size());
    }

    @Test
    @DisplayName("WST-TEM-12 an unknown workspace, user, role or environment is 404 and nothing is stored")
    void unknownParents() {
        assertEquals(404, team(randomId(), user, role, envs.get("Dev")).status());
        assertEquals(404, team(p, randomId(), role, envs.get("Dev")).status());
        assertEquals(404, team(p, user, randomId(), envs.get("Dev")).status());
        assertEquals(404, team(p, user, role, randomId()).status());
        assertEquals(0L, teamRows());
        assertEquals(400, team(p, "not-a-uuid", role, envs.get("Dev")).status());
    }

    @Test
    @DisplayName("WST-TEM-20 to 22 Admin is 409 when every parent exists, 404 first when one does not")
    void adminThroughATeam() {
        String admin = insertAdminRole();

        Reply refused = team(p, user, admin, envs.get("Dev"));
        Reply missingUser = team(p, randomId(), admin, envs.get("Dev"));

        assertEquals(409, refused.status(), refused.text());
        assertEquals(teamAssignmentPath(p, user, admin, envs.get("Dev")), refused.json().path("instance").asString());
        assertFalse(refused.text().contains("io.featurix"));
        assertEquals(404, missingUser.status());
        assertEquals(0L, teamRows());
        assertEquals(200, deleteAs(bootstrap(), teamAssignmentPath(p, user, admin, envs.get("Dev"))).status());
    }

    @Test
    @DisplayName("WST-TEM-14 to 19 removal: held, not held, others untouched, direct assignment untouched, 404 parents")
    void removal() {
        String tester = createRole("Tester", "d").id();
        String dev = envs.get("Dev");
        assertEquals(200, team(p, user, role, dev).status());
        assertEquals(200, team(p, user, tester, dev).status());
        assertEquals(200, assign(user, role, dev).status());

        Reply removed = deleteAs(bootstrap(), teamAssignmentPath(p, user, role, dev));
        Reply again = deleteAs(bootstrap(), teamAssignmentPath(p, user, role, dev));

        assertEquals(200, removed.status());
        assertEquals(1, removed.json().path("assignments").size());
        assertEquals(200, again.status());
        assertEquals(1, again.json().path("assignments").size());
        assertEquals(1, getUser(user).body().path("assignments").size());
        assertEquals(404, deleteAs(bootstrap(), teamAssignmentPath(randomId(), user, role, dev)).status());
        assertEquals(404, deleteAs(bootstrap(), teamAssignmentPath(p, randomId(), role, dev)).status());
        assertEquals(404, deleteAs(bootstrap(), teamAssignmentPath(p, user, randomId(), dev)).status());
        assertEquals(404, deleteAs(bootstrap(), teamAssignmentPath(p, user, role, randomId())).status());
    }

    @Test
    @DisplayName("WST-D-17 a team add and remove change neither the workspace nor the user")
    void noSideEffects() {
        String workspaceBefore = getAs(bootstrap(), WORKSPACES + "/" + p).headers().getETag();
        String userUpdatedBefore = getUser(user).body().path("updatedAt").asString();

        assertEquals(200, team(p, user, role, envs.get("Dev")).status());
        assertEquals(200, deleteAs(bootstrap(), teamAssignmentPath(p, user, role, envs.get("Dev"))).status());

        assertEquals(workspaceBefore, getAs(bootstrap(), WORKSPACES + "/" + p).headers().getETag());
        assertEquals(userUpdatedBefore, getUser(user).body().path("updatedAt").asString());
    }
}
