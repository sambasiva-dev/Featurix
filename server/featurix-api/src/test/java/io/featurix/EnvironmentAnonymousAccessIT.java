package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import org.junit.jupiter.api.Test;

/**
 * The shared client never sends an {@code Authorization} header.
 */
class EnvironmentAnonymousAccessIT extends AbstractApiIT {

    @Test
    void listWithoutAuthorizationHeaderReturns200Not401Or403() {
        String id = insert("QA", null, 1L).id().toString();

        Response response = get(PATH);

        assertNotEquals(401, response.status());
        assertNotEquals(403, response.status());
        assertEquals(200, response.status());
        assertEquals(id, response.body().get(0).path("id").asString());
    }

    @Test
    void createWithoutAuthorizationHeaderReturns201Not401Or403() {
        Response created = post("{\"name\":\"NoAuth\",\"description\":\"No credentials\"}");

        assertNotEquals(401, created.status());
        assertNotEquals(403, created.status());
        assertEquals(201, created.status());
        assertEquals("NoAuth", created.text("name"));
        assertEquals(PATH + "/" + created.id(), created.headers().getLocation().toString());
        assertEquals("\"1\"", created.etag());
        assertEquals(200, get(PATH + "/" + created.id()).status());
    }
}
