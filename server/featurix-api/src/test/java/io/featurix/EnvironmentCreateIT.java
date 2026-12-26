package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class EnvironmentCreateIT extends AbstractApiIT {

    @Test
    void createWithNameAndDescriptionReturns201LocationAndEtagOne() {
        Response created = post("{\"name\":\"QA\",\"description\":\"Quality assurance\"}");

        assertEquals(201, created.status());
        UUID.fromString(created.id());
        assertEquals("QA", created.text("name"));
        assertEquals("Quality assurance", created.text("description"));
        assertEquals(Instant.parse(created.text("createdAt")), Instant.parse(created.text("updatedAt")));
        assertEquals(PATH + "/" + created.id(), created.headers().getLocation().toString());
        assertEquals("\"1\"", created.etag());
        assertEquals(created.body(), get(PATH + "/" + created.id()).body());
    }

    @Test
    void createWithOnlyNameReturnsNullDescription() {
        Response created = post("{\"name\":\"OnlyName\"}");

        assertEquals(201, created.status());
        assertEquals("OnlyName", created.text("name"));
        assertTrue(created.body().get("description").isNull());
        assertEquals("\"1\"", created.etag());
        assertEquals(PATH + "/" + created.id(), created.headers().getLocation().toString());
    }

    @Test
    void maximumLengthNameAndDescriptionAreAcceptedVerbatim() {
        String name = "N".repeat(36);
        String description = "D".repeat(500);

        Response created = post("{\"name\":\"" + name + "\",\"description\":\"" + description + "\"}");

        assertEquals(201, created.status());
        assertEquals("\"1\"", created.etag());
        assertEquals(name, created.text("name"));
        assertEquals(description, created.text("description"));
        Response loaded = get(PATH + "/" + created.id());
        assertEquals(name, loaded.text("name"));
        assertEquals(description, loaded.text("description"));
    }

    @Test
    void nameWithSurroundingSpacesIsStoredAndReturnedExactly() {
        Response created = post("{\"name\":\" Stage \"}");

        assertEquals(201, created.status());
        assertEquals("\"1\"", created.etag());
        assertEquals(" Stage ", created.text("name"));
        assertEquals(" Stage ", get(PATH + "/" + created.id()).text("name"));
    }

    @Test
    void createReturnsEtagOneAndBodyContainsExactlyFiveProperties() {
        Set<String> expected = Set.of("id", "name", "description", "createdAt", "updatedAt");

        Response created = post("{\"name\":\"QA\",\"description\":\"Quality assurance\"}");
        Response loaded = get(PATH + "/" + created.id());

        assertEquals(201, created.status());
        assertEquals("\"1\"", created.etag());
        assertEquals("\"1\"", loaded.etag());
        assertEquals(expected, Set.copyOf(created.body().propertyNames()));
        assertEquals(expected, Set.copyOf(loaded.body().propertyNames()));
    }
}
