package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

/** Who may read the user registry, and that a Developer may not change it. */
@Tag("integration")
class UserAccessAuthorizationIT extends AbstractAccessIT {

    @Test
    @DisplayName("UAC-AUT-04 bootstrap and stored administrators read users")
    void administratorsRead() {
        String dev = environments().get("Dev");
        String user = registerUser("u-1").id();

        assertEquals(200, getAs(bootstrap(), USERS).status());
        assertEquals(200, getAs(storedAdmin("a-1", dev), USERS + "/" + user).status());
    }

    @Test
    @DisplayName("UAC-AUT-19 a Manage-Workspace holder reads, a renamed Manager still reads (by grant not by name)")
    void managerReadsByGrant() {
        String dev = environments().get("Dev");
        String token = holder("m-1", "Renamed-Manager", dev, "Manage-Workspace");
        String user = registerUser("u-1").id();

        assertEquals(200, getAs(token, USERS).status());
        assertEquals(200, getAs(token, USERS + "/" + user).status());
        assertEquals(200, getAs(token, USERS + "/" + user + "/assignments").status());
    }

    @Test
    @DisplayName("UAC-AUT-55 everyone else is forbidden to read users, even for an unknown id")
    void everyoneElseIsForbidden() {
        String dev = environments().get("Dev");
        String developer = holder("d-1", "Developer", dev, "Manage-Flag", "View-Flag");
        String unknown = USERS + "/" + UUID.randomUUID();

        for (String token : new String[] {developer, bare("b-1"), nouser(), cc()}) {
            assertForbidden(getAs(token, USERS), USERS);
            assertForbidden(getAs(token, unknown), unknown);
        }
    }

    @Test
    @DisplayName("UAC-USR-51 no token is 401 on user reads")
    void noTokenIs401() {
        assertUnauthorizedNoToken(getAs(null, USERS), USERS);
    }

    @Test
    @DisplayName("UAC-USR-54 a Developer cannot register, assign or delete, and nothing changes")
    void developerCannotWrite() {
        Map<String, String> envs = environments();
        String developer = holder("d-1", "Developer", envs.get("Dev"), "Manage-Flag", "Manage-Workspace");
        String target = registerUser("target").id();
        String role = createRole("Other", "Fixture").id();
        long users = userCount();

        assertForbidden(postAs(developer, USERS, userBody("new")), USERS);
        String assignment = assignmentPath(target, role, envs.get("Dev"));
        assertForbidden(send(HttpMethod.PUT, assignment, bearer(developer), null), assignment);
        assertForbidden(deleteAs(developer, assignment), assignment);
        assertForbidden(deleteAs(developer, USERS + "/" + target), USERS + "/" + target);

        assertEquals(users, userCount());
        assertEquals(0, getUser(target).body().path("assignments").size());
    }
}
