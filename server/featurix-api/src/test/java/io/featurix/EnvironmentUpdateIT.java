package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;

import org.junit.jupiter.api.Test;

class EnvironmentUpdateIT extends AbstractApiIT {

    @Test
    void updateReplacesNameAndDescriptionAndIncrementsVersionEtag() {
        Response created = post("{\"name\":\"Stage\",\"description\":\"Old\"}");
        assertEquals("\"1\"", created.etag());

        Response updated = put(created.id(),
                "{\"name\":\"Production\",\"description\":\"Live environment serving end users\"}");

        assertEquals(200, updated.status());
        assertEquals("\"2\"", updated.etag());
        assertEquals("Production", updated.text("name"));
        assertEquals("Live environment serving end users", updated.text("description"));
        assertEquals(created.text("createdAt"), updated.text("createdAt"));
        assertFalse(Instant.parse(updated.text("updatedAt")).isBefore(Instant.parse(created.text("updatedAt"))));
        Response loaded = get(PATH + "/" + created.id());
        assertEquals("\"2\"", loaded.etag());
        assertEquals(updated.body(), loaded.body());
    }

    @Test
    void updateKeepingOwnNameIncrementsVersionAndChangesOnlyDescription() {
        Response created = post("{\"name\":\"QA\",\"description\":\"Old\"}");

        Response updated = put(created.id(), "{\"name\":\"QA\",\"description\":\"New description\"}");

        assertEquals(200, updated.status());
        assertEquals("\"2\"", updated.etag());
        assertEquals("QA", updated.text("name"));
        assertEquals("New description", updated.text("description"));
    }

    @Test
    void updateOmittingDescriptionClearsItToNull() {
        Response created = post("{\"name\":\"Stage\",\"description\":\"Old\"}");

        Response updated = put(created.id(), "{\"name\":\"Stage\"}");

        assertEquals(200, updated.status());
        assertEquals("\"2\"", updated.etag());
        assertTrue(updated.body().get("description").isNull());
        assertTrue(get(PATH + "/" + created.id()).body().get("description").isNull());
    }

    @Test
    void updateUnknownEnvironmentReturns404ProblemDetails() {
        String id = "99999999-9999-9999-9999-999999999999";

        assertProblem(put(id, "{\"name\":\"QA\",\"description\":\"QA\"}"), 404, PATH + "/" + id);

        assertEquals("[]", get(PATH).body().toString());
    }
}
