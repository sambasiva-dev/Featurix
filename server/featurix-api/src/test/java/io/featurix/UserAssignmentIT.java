package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Adding, removing and listing assignments of a user, with the user and role-deletion cleanup. */
@Tag("integration")
class UserAssignmentIT extends AbstractUserIT {

    private Map<String, String> envs;
    private String developer;
    private String tester;
    private String user;

    @BeforeEach
    void fixtures() {
        envs = fourEnvironments();
        developer = createRole("Developer", "Builds").id();
        tester = createRole("Tester", "Tests").id();
        user = registerUser("u-1").id();
    }

    @Test
    @DisplayName("UAC-USR-02 assignment and grant elements")
    void assignmentAndGrantElements() {
        Response assigned = assign(user, developer, envs.get("Dev"));

        JsonNodeKeys.assertKeys(assigned.body().path("assignments").get(0), "role", "environment");
        JsonNodeKeys.assertKeys(assigned.body().path("assignments").get(0).path("role"), "id", "name");
        JsonNodeKeys.assertKeys(assigned.body().path("assignments").get(0).path("environment"), "id", "name");
        JsonNodeKeys.assertKeys(assigned.body().path("effectiveGrants").get(0), "responsibility", "environment");
        JsonNodeKeys.assertKeys(assigned.body().path("effectiveGrants").get(0).path("environment"), "id", "name");
    }

    @Test
    @DisplayName("UAC-USR-26 assign a role on an environment")
    void assignARoleOnAnEnvironment() {
        Response before = getUser(user);

        Response assigned = assign(user, developer, envs.get("Dev"));

        assertEquals(200, assigned.status());
        assertEquals(List.of("Developer@Dev"), assignmentsOf(assigned.body().path("assignments")));
        assertTrue(assigned.text("updatedAt").compareTo(before.text("updatedAt")) > 0);
    }

    @Test
    @DisplayName("UAC-USR-27 several assignments accumulate")
    void severalAssignmentsAccumulate() {
        assign(user, developer, envs.get("Dev"));
        assign(user, tester, envs.get("Test"));
        Response last = assign(user, tester, envs.get("Dev"));

        assertEquals(3, last.body().path("assignments").size());
    }

    @Test
    @DisplayName("UAC-USR-28 unknown user")
    void unknownUser() {
        String id = UUID.randomUUID().toString();

        assertProblem(assign(id, developer, envs.get("Dev")), 404, assignmentPath(id, developer, envs.get("Dev")));
    }

    @Test
    @DisplayName("UAC-USR-29 unknown role")
    void unknownRole() {
        assign(user, developer, envs.get("Dev"));
        String role = UUID.randomUUID().toString();

        Response response = assign(user, role, envs.get("Test"));

        assertProblem(response, 404, assignmentPath(user, role, envs.get("Test")));
        assertEquals(List.of("Developer@Dev"), assignmentsOf(getUser(user).body().path("assignments")));
    }

    @Test
    @DisplayName("UAC-USR-30 unknown environment")
    void unknownEnvironment() {
        assign(user, developer, envs.get("Dev"));
        String environment = UUID.randomUUID().toString();

        Response response = assign(user, tester, environment);

        assertProblem(response, 404, assignmentPath(user, tester, environment));
        assertEquals(List.of("Developer@Dev"), assignmentsOf(getUser(user).body().path("assignments")));
    }

    @Test
    @DisplayName("UAC-USR-31 malformed identifier")
    void malformedIdentifier() {
        String path = USERS + "/not-a-uuid/assignments/" + developer + "/environments/" + envs.get("Dev");

        assertProblem(read(client.put().uri(path).exchange()), 400, path);
    }

    @Test
    @DisplayName("UAC-USR-32 adding twice is idempotent")
    void addingTwiceIsIdempotent() {
        Response first = assign(user, developer, envs.get("Dev"));
        Response second = assign(user, developer, envs.get("Dev"));

        assertEquals(200, first.status());
        assertEquals(200, second.status());
        assertEquals(1, second.body().path("assignments").size());
        assertEquals(first.text("updatedAt"), second.text("updatedAt"));
    }

    @Test
    @DisplayName("UAC-USR-33 remove an assignment")
    void removeAnAssignment() {
        assign(user, developer, envs.get("Dev"));
        assign(user, tester, envs.get("Test"));

        Response removed = unassign(user, developer, envs.get("Dev"));

        assertEquals(200, removed.status());
        assertEquals(List.of("Tester@Test"), assignmentsOf(removed.body().path("assignments")));
    }

    @Test
    @DisplayName("UAC-USR-34 removing an assignment not held changes nothing")
    void removingAnAssignmentNotHeld() {
        assign(user, developer, envs.get("Dev"));
        Response before = getUser(user);

        Response first = unassign(user, tester, envs.get("Test"));
        Response second = unassign(user, tester, envs.get("Test"));

        assertEquals(200, first.status());
        assertEquals(200, second.status());
        assertEquals(before.body().path("assignments"), second.body().path("assignments"));
        assertEquals(before.text("updatedAt"), second.text("updatedAt"));
    }

    @Test
    @DisplayName("UAC-USR-35 remove from an unknown user")
    void removeFromAnUnknownUser() {
        String id = UUID.randomUUID().toString();

        assertProblem(unassign(id, developer, envs.get("Dev")), 404, assignmentPath(id, developer, envs.get("Dev")));
    }

    @Test
    @DisplayName("UAC-USR-36 remove with an unknown role")
    void removeWithAnUnknownRole() {
        assign(user, developer, envs.get("Dev"));
        Response before = getUser(user);
        String role = UUID.randomUUID().toString();

        assertProblem(unassign(user, role, envs.get("Dev")), 404, assignmentPath(user, role, envs.get("Dev")));
        Response after = getUser(user);
        assertEquals(before.body().path("assignments"), after.body().path("assignments"));
        assertEquals(before.text("updatedAt"), after.text("updatedAt"));
    }

    @Test
    @DisplayName("UAC-USR-37 remove with an unknown environment")
    void removeWithAnUnknownEnvironment() {
        assign(user, developer, envs.get("Dev"));
        Response before = getUser(user);
        String environment = UUID.randomUUID().toString();

        assertProblem(unassign(user, developer, environment), 404, assignmentPath(user, developer, environment));
        Response after = getUser(user);
        assertEquals(before.body().path("assignments"), after.body().path("assignments"));
        assertEquals(before.text("updatedAt"), after.text("updatedAt"));
    }

    @Test
    @DisplayName("UAC-USR-38 the last stored administrator can be removed")
    void theLastStoredAdministratorCanBeRemoved() {
        String admin = insertAdminRole();
        assign(user, admin, envs.get("Dev"));

        Response removed = unassign(user, admin, envs.get("Dev"));

        assertEquals(200, removed.status());
        assertEquals(0, removed.body().path("assignments").size());
        Response role = read(client.post().uri(ROLES).headers(h -> h.setBearerAuth(
                MockOAuth2Support.tokens().withRoles("featurix-admin")))
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .bodyValue(roleBody("Auditor", "Reads")).exchange());
        assertEquals(201, role.status());
    }

    @Test
    @DisplayName("UAC-USR-39 assignments are listed in order")
    void assignmentsAreListedInOrder() {
        assign(user, tester, envs.get("Test"));
        assign(user, developer, envs.get("Dev"));

        Response list = listAssignments(user);

        assertEquals(200, list.status());
        assertEquals(List.of("Developer@Dev", "Tester@Test"), assignmentsOf(list.body()));
        assertNull(list.etag());
    }

    @Test
    @DisplayName("UAC-USR-40 list for an unknown user")
    void listForAnUnknownUser() {
        String id = UUID.randomUUID().toString();

        assertProblem(listAssignments(id), 404, USERS + "/" + id + "/assignments");
    }

    @Test
    @DisplayName("UAC-USR-17 delete a user that has assignments [WST-USR-01]")
    void deleteAUserThatHasAssignments() {
        assign(user, developer, envs.get("Dev"));

        Response deleted = deleteUser(user);

        assertEquals(204, deleted.status());
        assertNull(deleted.body());
        assertEquals(404, getUser(user).status());
        assertEquals(200, getRole(developer).status());
        assertEquals(200, get("/api/v1/environments/" + envs.get("Dev")).status());
        assertEquals(0L, scalar("SELECT count(*) FROM user_role_assignments"));
    }

    /** Small helper: asserts the exact property names of a JSON object. */
    private static final class JsonNodeKeys {
        static void assertKeys(tools.jackson.databind.JsonNode node, String... expected) {
            assertEquals(Set.copyOf(List.of(expected)), Set.copyOf(node.propertyNames()));
            assertEquals(expected.length, node.size());
        }
    }
}
