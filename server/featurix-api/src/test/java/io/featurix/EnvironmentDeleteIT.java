package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class EnvironmentDeleteIT extends AbstractApiIT {

    @Test
    void deleteExistingEnvironmentReturns204AndSubsequentGetIs404() {
        String id = insert("QA", null, 1L).id().toString();
        String path = PATH + "/" + id;
        assertEquals(200, get(path).status());

        Response deleted = delete(id);

        assertEquals(204, deleted.status());
        assertNull(deleted.body());
        assertProblem(get(path), 404, path);
    }

    @Test
    void deleteUnknownEnvironmentReturns404ProblemDetails() {
        String id = "99999999-9999-9999-9999-999999999999";

        assertProblem(delete(id), 404, PATH + "/" + id);
    }

    @Test
    void deleteWithMatchingIfMatchReturns204AndRemovesEnvironment() {
        Response created = post("{\"name\":\"QA\"}");
        assertEquals("\"1\"", created.etag());

        Response deleted = delete(created.id(), "\"1\"");

        assertEquals(204, deleted.status());
        assertNull(deleted.body());
        assertProblem(get(PATH + "/" + created.id()), 404, PATH + "/" + created.id());
        assertEquals("[]", get(PATH).body().toString());
    }

    @Test
    void deleteWithStaleIfMatchReturns412AndKeepsRow() {
        String id = insert("QA", null, 2L).id().toString();
        String path = PATH + "/" + id;

        assertProblem(delete(id, "\"1\""), 412, path);

        Response remaining = get(path);
        assertEquals(200, remaining.status());
        assertEquals("\"2\"", remaining.etag());
    }
}
