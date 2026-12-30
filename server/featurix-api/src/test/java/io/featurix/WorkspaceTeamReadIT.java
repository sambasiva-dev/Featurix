package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.stream.StreamSupport;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Reading a team: empty, shape, ordering and the problem answers. */
class WorkspaceTeamReadIT extends TeamFixtures {

    @BeforeEach
    void world() {
        teamWorld();
    }

    @Test
    @DisplayName("WST-TEM-01 a new workspace has an empty team with exactly workspaceId and assignments")
    void emptyTeam() {
        Reply reply = getAs(bootstrap(), teamPath(p));

        assertEquals(200, reply.status(), reply.text());
        assertEquals(Set.of("workspaceId", "assignments"),
                Set.copyOf(StreamSupport.stream(reply.json().propertyNames().spliterator(), false).toList()));
        assertEquals(p, reply.json().path("workspaceId").asString());
        assertEquals(0, reply.json().path("assignments").size());
        assertEquals(null, reply.headers().getETag());
    }

    @Test
    @DisplayName("WST-TEM-03 and 04 the element shows current names and the order is identity, role, environment")
    void orderAndNames() {
        String role = createRole("Developer", "d").id();
        String dev = envs.get("Dev");
        String test = envs.get("Test");
        String bravo = registerUser("bravo").id();
        String alpha = registerUser("Alpha").id();
        assertEquals(200, team(p, bravo, role, dev).status());
        assertEquals(200, team(p, alpha, role, test).status());
        assertEquals(200, team(p, alpha, role, dev).status());
        assertEquals(200, put(dev, "{\"name\":\"Development\"}", "\"1\"").status());

        Reply reply = getAs(bootstrap(), teamPath(p));

        var assignments = reply.json().path("assignments");
        assertEquals(3, assignments.size());
        assertEquals("Alpha", assignments.get(0).path("user").path("identity").asString());
        assertEquals("Development", assignments.get(0).path("environment").path("name").asString());
        assertEquals("Test", assignments.get(1).path("environment").path("name").asString());
        assertEquals("bravo", assignments.get(2).path("user").path("identity").asString());
        assertEquals("Developer", assignments.get(2).path("role").path("name").asString());
        assertTrue(getAs(bootstrap(), teamPath(s)).json().path("assignments").isEmpty());
    }

    @Test
    @DisplayName("WST-TEM-06 to 09 unknown workspace 404, malformed 400, and no create or replace route")
    void problems() {
        String unknown = teamPath(randomId());
        Reply missing = getAs(bootstrap(), unknown);
        assertEquals(404, missing.status());
        assertEquals(unknown, missing.json().path("instance").asString());
        assertFalse(missing.json().has("stackTrace"));
        assertFalse(missing.text().contains("io.featurix"));

        assertEquals(400, getAs(bootstrap(), WORKSPACES + "/not-a-uuid/team").status());
        assertEquals(405, postAs(bootstrap(), teamPath(p), "{}").status());
        assertEquals(405, putAs(bootstrap(), teamPath(p), "{}").status());
    }
}
