package io.featurix.exception;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.UUID;

import io.featurix.config.WebJsonConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import tools.jackson.databind.json.JsonMapper;

/** U-01: {@code unauthorized} and {@code forbidden} build the project problem shape. */
class ProblemFactoryTest {

    private static final JsonMapper JSON = WebJsonConfiguration.createJsonMapper();

    @Test
    void unauthorizedHasTheTypeStatusFixedTextAndTheRequestPath() {
        MockServerWebExchange exchange = exchange(HttpMethod.GET, "/api/v1/workspaces", "Bearer abc.def.ghi");

        ProblemDetail problem = ProblemFactory.unauthorized(exchange);

        assertEquals(URI.create("https://featurix.io/problems/unauthorized"), problem.getType());
        assertEquals(HttpStatus.UNAUTHORIZED.value(), problem.getStatus());
        assertEquals("Unauthorized", problem.getTitle());
        assertEquals("A valid bearer token is required.", problem.getDetail());
        assertEquals(URI.create("/api/v1/workspaces"), problem.getInstance());
        assertCleanJson(problem);
    }

    @Test
    void forbiddenHasTheTypeStatusFixedTextAndTheRequestPath() {
        String path = "/api/v1/roles/" + UUID.randomUUID();
        MockServerWebExchange exchange = exchange(HttpMethod.DELETE, path, "Bearer abc.def.ghi");

        ProblemDetail problem = ProblemFactory.forbidden(exchange);

        assertEquals(URI.create("https://featurix.io/problems/forbidden"), problem.getType());
        assertEquals(HttpStatus.FORBIDDEN.value(), problem.getStatus());
        assertEquals("Forbidden", problem.getTitle());
        assertEquals("The caller is not allowed to perform this operation.", problem.getDetail());
        assertEquals(URI.create(path), problem.getInstance());
        assertCleanJson(problem);
    }

    @Test
    void textIsIdenticalAcrossRequestsWithDifferentHeaders() {
        ProblemDetail withToken = ProblemFactory.unauthorized(
                exchange(HttpMethod.GET, "/api/v1/roles", "Bearer one.two.three"));
        ProblemDetail withoutToken = ProblemFactory.unauthorized(exchange(HttpMethod.GET, "/api/v1/roles", null));
        ProblemDetail forbiddenWithToken = ProblemFactory.forbidden(
                exchange(HttpMethod.POST, "/api/v1/roles", "Bearer x.y.z"));
        ProblemDetail forbiddenWithout = ProblemFactory.forbidden(exchange(HttpMethod.POST, "/api/v1/roles", null));

        assertFalse(withToken.getTitle().isBlank());
        assertFalse(withToken.getDetail().isBlank());
        assertEquals(withToken.getTitle(), withoutToken.getTitle());
        assertEquals(withToken.getDetail(), withoutToken.getDetail());
        assertEquals(forbiddenWithToken.getTitle(), forbiddenWithout.getTitle());
        assertEquals(forbiddenWithToken.getDetail(), forbiddenWithout.getDetail());
    }

    private static void assertCleanJson(ProblemDetail problem) {
        String json = JSON.writeValueAsString(problem);

        assertTrue(json.contains("\"status\":" + problem.getStatus()), json);
        for (String forbidden : new String[] {"stackTrace", "trace", "Exception", "abc.def.ghi"}) {
            assertFalse(json.contains(forbidden), "problem JSON must not contain " + forbidden + ": " + json);
        }
    }

    private static MockServerWebExchange exchange(HttpMethod method, String path, String authorization) {
        MockServerHttpRequest.BaseBuilder<?> request = MockServerHttpRequest.method(method, path);
        if (authorization != null) {
            request.header("Authorization", authorization);
        }
        return MockServerWebExchange.from(request.build());
    }
}
