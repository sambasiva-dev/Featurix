package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;

/**
 * Error handling that only shows over the running application: the global request body limit and the fixed
 * responsibilities list.
 */
class RoleErrorIT extends AbstractRoleIT {

    private static final String RESPONSIBILITIES = "/api/v1/responsibilities";

    /**
     * The spec requires a 4xx problem response. Observed on 2026-12-29 with {@code spring.codec.max-in-memory-size}
     * pinned to 256KB: 413 {@code application/problem+json}, rendered by the existing handlers, so no extra mapping
     * was needed.
     */
    @Test
    void oversizedCreateBodyIsA4xxProblemAndStoresNothing() {
        long before = scalar("SELECT count(*) FROM roles");
        String body = "{\"name\":\"Auditor\",\"description\":\"" + "d".repeat(300_000) + "\"}";

        Response refused = createRole(body);

        assertTrue(refused.status() >= 400 && refused.status() < 500, "status " + refused.status());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, refused.headers().getContentType());
        assertEquals(refused.status(), refused.body().path("status").asInt());
        assertEquals(before, scalar("SELECT count(*) FROM roles"));
    }

    @Test
    void anyWriteMethodOnResponsibilitiesIs405OverTheRunningApplication() {
        for (HttpMethod method : new HttpMethod[] {HttpMethod.POST, HttpMethod.PUT, HttpMethod.DELETE,
                HttpMethod.PATCH}) {
            Response refused = read(client.method(method).uri(RESPONSIBILITIES)
                    .contentType(MediaType.APPLICATION_JSON).bodyValue("{\"name\":\"Delete-Flag\"}").exchange());

            assertProblem(refused, 405, RESPONSIBILITIES);
        }
        Response subPath = read(client.delete().uri(RESPONSIBILITIES + "/Edit-Flag").exchange());
        assertTrue(subPath.status() == 404 || subPath.status() == 405, "status " + subPath.status());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, subPath.headers().getContentType());

        Response list = get(RESPONSIBILITIES);
        assertEquals(200, list.status());
        assertEquals(8, list.body().size());
    }
}
