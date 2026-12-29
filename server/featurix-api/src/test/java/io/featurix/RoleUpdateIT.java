package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.time.Instant;

import org.junit.jupiter.api.Test;

class RoleUpdateIT extends AbstractRoleIT {

    @Test
    void updateReplacesNameAndDescriptionAndMovesEtagToTwo() {
        Response created = createRole("Auditor", "Reads everything");

        Response updated = putRole(created.id(), roleBody("Reviewer", "Reviews flags"));

        assertEquals(200, updated.status());
        assertEquals("Reviewer", updated.text("name"));
        assertEquals("Reviews flags", updated.text("description"));
        assertEquals("\"2\"", updated.etag());
        assertEquals(created.text("createdAt"), updated.text("createdAt"));
        assertFalse(Instant.parse(updated.text("updatedAt")).isBefore(Instant.parse(created.text("updatedAt"))));
        assertEquals(updated.body(), getRole(created.id()).body());
    }

    @Test
    void updateLeavesTheSixteenGrantsUnchanged() {
        fourEnvironments();
        Response created = createRole("Auditor", "Reads everything");

        Response updated = putRole(created.id(), roleBody("Reviewer", "Reviews flags"));

        assertEquals(200, updated.status());
        assertEquals(16, updated.body().path("grants").size());
        assertEquals(created.body().path("grants"), updated.body().path("grants"));
        assertEquals(16, grantRows(created.id()));
    }

    @Test
    void rejectedUpdateChangesNothing() {
        fourEnvironments();
        Response created = createRole("Auditor", "Reads everything");
        Response before = getRole(created.id());

        Response rejected = putRole(created.id(), roleBody("ab", "A new description"));

        assertEquals(400, rejected.status());
        assertEquals("name", rejected.body().path("errors").get(0).path("field").asString());
        Response after = getRole(created.id());
        assertEquals(before.body(), after.body());
        assertEquals(before.etag(), after.etag());
    }
}
