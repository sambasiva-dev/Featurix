package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.featurix.AbstractApiIT.Response;
import org.junit.jupiter.api.Test;

/** Scenarios that change the seeded Admin role; the seed is restored before each test. */
class SeededAdminMutationIT extends SeededMutationIT {

    @Test
    void adminDescriptionCanChangeWhileTheNameStaysAdmin() {
        String id = api.roleId("Admin");
        assertEquals("\"1\"", api.get(SeededApi.ROLES + "/" + id).etag());

        Response updated = api.put(SeededApi.ROLES + "/" + id,
                "{\"name\":\"Admin\",\"description\":\"Full access\"}");

        assertEquals(200, updated.status());
        assertEquals("Full access", updated.text("description"));
        assertEquals("Admin", updated.text("name"));
        assertEquals("\"2\"", updated.etag());
        assertEquals(32, updated.body().path("grants").size());
    }

    @Test
    void staleIfMatchOnAdminDeleteReturns412AndAdminRemains() {
        String id = api.roleId("Admin");
        api.put(SeededApi.ROLES + "/" + id, "{\"name\":\"Admin\",\"description\":\"Full access\"}");

        Response stale = api.delete(SeededApi.ROLES + "/" + id, "\"1\"");

        AbstractApiIT.assertProblem(stale, 412, SeededApi.ROLES + "/" + id);
        Response after = api.get(SeededApi.ROLES + "/" + id);
        assertEquals(200, after.status());
        assertEquals("\"2\"", after.etag());
    }
}
