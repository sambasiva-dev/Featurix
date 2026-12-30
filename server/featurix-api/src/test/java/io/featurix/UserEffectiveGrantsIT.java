package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Effective rights follow role changes, and role and environment deletes clean assignments up. */
@Tag("integration")
class UserEffectiveGrantsIT extends AbstractUserIT {

    private Map<String, String> envs;
    private String tester;
    private String developer;
    private String user;

    @BeforeEach
    void fixtures() {
        envs = fourEnvironments();
        tester = createRole("Tester", "Tests").id();
        developer = createRole("Developer", "Builds").id();
        addGrant(tester, "Edit-Flag", envs.get("Test"));
        addGrant(developer, "Manage-Flag", envs.get("Dev"));
        user = registerUser("u-1").id();
    }

    @Test
    @DisplayName("UAC-USR-45 a change to a role's grants shows in holders")
    void aChangeToARolesGrantsShowsInHolders() {
        Response assigned = assign(user, tester, envs.get("Test"));
        assertTrue(hasGrant(assigned, "Edit-Flag", "Test"));

        assertEquals(200, removeGrant(tester, "Edit-Flag", envs.get("Test")).status());

        assertFalse(hasGrant(getUser(user), "Edit-Flag", "Test"));
    }

    @Test
    @DisplayName("UAC-USR-46 deleting a role removes only its assignments [WST-USR-06]")
    void deletingARoleRemovesOnlyItsAssignments() {
        assign(user, tester, envs.get("Test"));
        assign(user, developer, envs.get("Dev"));

        assertEquals(204, deleteRole(tester).status());

        assertEquals(List.of("Developer@Dev"), assignmentsOf(getUser(user).body().path("assignments")));
    }

    @Test
    @DisplayName("UAC-USR-47 deleting an environment removes its assignments [WST-USR-08]")
    void deletingAnEnvironmentRemovesItsAssignments() {
        String extra = createEnvironment("Scratch");
        addGrant(developer, "Edit-Flag", extra);
        assign(user, developer, extra);
        assign(user, developer, envs.get("Dev"));

        assertEquals(204, delete(extra).status());

        Response after = getUser(user);
        assertEquals(List.of("Developer@Dev"), assignmentsOf(after.body().path("assignments")));
        assertFalse(after.body().toString().contains(extra));
    }

    @Test
    @DisplayName("UAC-USR-49 renaming an environment shows the new name [WST-USR-11]")
    void renamingAnEnvironmentShowsTheNewName() {
        assign(user, developer, envs.get("Dev"));
        String dev = envs.get("Dev");
        String etag = get("/api/v1/environments/" + dev).etag();

        assertEquals(200, put(dev, "{\"name\":\"Development\"}", etag).status());

        Response after = getUser(user);
        assertEquals(1, after.body().path("assignments").size());
        assertEquals(dev, after.body().path("assignments").get(0).path("environment").path("id").asString());
        assertEquals("Development",
                after.body().path("assignments").get(0).path("environment").path("name").asString());
    }

    private static boolean hasGrant(Response response, String responsibility, String environment) {
        return response.body().path("effectiveGrants").valueStream()
                .anyMatch(grant -> responsibility.equals(grant.path("responsibility").asString())
                        && environment.equals(grant.path("environment").path("name").asString()));
    }
}
