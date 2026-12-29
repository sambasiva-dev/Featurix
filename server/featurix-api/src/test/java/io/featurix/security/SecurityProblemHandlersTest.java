package io.featurix.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.featurix.config.WebJsonConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** U-02: the entry point and the access-denied handler write problem+json with the right challenge header. */
class SecurityProblemHandlersTest {

    private static final JsonMapper JSON = WebJsonConfiguration.createJsonMapper();

    private final ProblemAuthenticationEntryPoint entryPoint = new ProblemAuthenticationEntryPoint(JSON);
    private final ProblemAccessDeniedHandler deniedHandler = new ProblemAccessDeniedHandler(JSON);

    @Test
    void entryPointWithoutATokenChallengesWithPlainBearer() {
        MockServerWebExchange exchange = exchange(HttpMethod.GET, "/api/v1/environments", null);

        entryPoint.commence(exchange, failure()).block();

        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, exchange.getResponse().getHeaders().getContentType());
        assertEquals("Bearer", exchange.getResponse().getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE));
        JsonNode body = JSON.readTree(exchange.getResponse().getBodyAsString().block());
        assertEquals("https://featurix.io/problems/unauthorized", body.path("type").asString());
        assertEquals(401, body.path("status").asInt());
        assertEquals("/api/v1/environments", body.path("instance").asString());
        assertFalse(body.has("stackTrace"));
        assertFalse(body.has("trace"));
    }

    @Test
    void entryPointWithATokenAddsTheInvalidTokenErrorAndEchoesNothing() {
        MockServerWebExchange exchange = exchange(HttpMethod.GET, "/api/v1/environments", "Bearer abc.def.ghi");

        entryPoint.commence(exchange, failure()).block();

        String challenge = exchange.getResponse().getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE);
        assertTrue(challenge.startsWith("Bearer"), challenge);
        assertTrue(challenge.contains("error=\"invalid_token\""), challenge);
        String body = exchange.getResponse().getBodyAsString().block();
        assertFalse(body.contains("abc.def.ghi"));
        assertFalse(body.contains("secret-claim-value"));
        assertFalse(challenge.contains("abc.def.ghi"));
        assertFalse(challenge.contains("secret-claim-value"));
    }

    @Test
    void entryPointTreatsANonBearerSchemeAsNoTokenPresented() {
        MockServerWebExchange exchange = exchange(HttpMethod.GET, "/api/v1/environments", "Basic dXNlcjpwYXNz");

        entryPoint.commence(exchange, failure()).block();

        assertEquals("Bearer", exchange.getResponse().getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE));
        assertFalse(exchange.getResponse().getBodyAsString().block().contains("dXNlcjpwYXNz"));
    }

    @Test
    void accessDeniedHandlerWrites403ProblemWithoutAChallenge() {
        MockServerWebExchange exchange = exchange(HttpMethod.POST, "/api/v1/roles", "Bearer abc.def.ghi");

        deniedHandler.handle(exchange, new AccessDeniedException("x")).block();

        assertEquals(HttpStatus.FORBIDDEN, exchange.getResponse().getStatusCode());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, exchange.getResponse().getHeaders().getContentType());
        assertNull(exchange.getResponse().getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE));
        JsonNode body = JSON.readTree(exchange.getResponse().getBodyAsString().block());
        assertEquals("https://featurix.io/problems/forbidden", body.path("type").asString());
        assertEquals(403, body.path("status").asInt());
        assertEquals("/api/v1/roles", body.path("instance").asString());
        assertFalse(body.toString().contains("abc.def.ghi"));
    }

    private static AuthenticationException failure() {
        AuthenticationException exception = mock(AuthenticationException.class);
        when(exception.getMessage()).thenReturn("secret-claim-value");
        return exception;
    }

    private static MockServerWebExchange exchange(HttpMethod method, String path, String authorization) {
        MockServerHttpRequest.BaseBuilder<?> request = MockServerHttpRequest.method(method, path);
        if (authorization != null) {
            request.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        return MockServerWebExchange.from(request.build());
    }
}
