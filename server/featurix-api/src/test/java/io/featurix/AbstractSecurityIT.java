package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.Arrays;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Base for the security integration tests. {@link #client} (inherited) keeps the default {@code ADMIN} token for
 * fixtures; {@link #send} uses a second client with no default header, so each call carries exactly the
 * {@code Authorization} value the test names, or none.
 */
@Tag("integration")
abstract class AbstractSecurityIT extends AbstractRoleIT {

    protected static final String PROBLEM_UNAUTHORIZED = "https://featurix.io/problems/unauthorized";
    protected static final String PROBLEM_FORBIDDEN = "https://featurix.io/problems/forbidden";
    protected static final String VALID_ROLE_BODY = "{\"name\":\"Auditor\",\"description\":\"Reads everything\"}";
    protected static final String INVALID_BODY = "{}";

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /** Token factory whose valid tokens claim the shared mock's issuer. */
    protected final TestTokens tokens = MockOAuth2Support.tokens();

    private WebTestClient bare;

    @BeforeEach
    void prepareBareClient(@Value("${local.server.port}") int port) {
        bare = WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + port)
                .responseTimeout(Duration.ofSeconds(20))
                .build();
    }

    /** Status, headers and raw body text of one exchange. */
    protected record Reply(int status, HttpHeaders headers, String text) {

        JsonNode json() {
            return MAPPER.readTree(text);
        }

        String type(String property) {
            return json().path(property).asString();
        }
    }

    /**
     * Sends one request with exactly the given {@code Authorization} header value.
     *
     * @param method HTTP method
     * @param path request path
     * @param authorization full header value, or {@code null} to send none
     * @param body JSON body, or {@code null} for none
     * @param ifMatch optional {@code If-Match} values
     * @return the reply
     */
    protected Reply send(HttpMethod method, String path, String authorization, String body, String... ifMatch) {
        WebTestClient.RequestBodySpec spec = bare.method(method).uri(path)
                .headers(headers -> {
                    if (authorization != null) {
                        headers.set(HttpHeaders.AUTHORIZATION, authorization);
                    }
                    Arrays.stream(ifMatch).forEach(headers::setIfMatch);
                });
        WebTestClient.ResponseSpec exchange;
        if (body != null) {
            exchange = spec.contentType(MediaType.APPLICATION_JSON).bodyValue(body).exchange();
        } else {
            exchange = spec.exchange();
        }
        EntityExchangeResult<byte[]> result = exchange.expectBody().returnResult();
        byte[] bytes = result.getResponseBody();
        return new Reply(result.getStatus().value(), result.getResponseHeaders(),
                bytes == null ? "" : new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
    }

    protected static String bearer(String token) {
        return "Bearer " + token;
    }

    protected Reply getAs(String token, String path) {
        return send(HttpMethod.GET, path, token == null ? null : bearer(token), null);
    }

    protected Reply postAs(String token, String path, String body) {
        return send(HttpMethod.POST, path, token == null ? null : bearer(token), body);
    }

    protected Reply putAs(String token, String path, String body, String... ifMatch) {
        return send(HttpMethod.PUT, path, token == null ? null : bearer(token), body, ifMatch);
    }

    protected Reply deleteAs(String token, String path, String... ifMatch) {
        return send(HttpMethod.DELETE, path, token == null ? null : bearer(token), null, ifMatch);
    }

    /** Asserts the 401 problem shape; {@code challenge} is {@code Bearer} exactly when no token was presented. */
    protected static void assertUnauthorized(Reply reply, String path) {
        assertEquals(401, reply.status(), () -> "body: " + reply.text());
        assertProblemShape(reply, 401, PROBLEM_UNAUTHORIZED, path);
        String challenge = reply.headers().getFirst(HttpHeaders.WWW_AUTHENTICATE);
        assertNotNull(challenge, "401 must carry WWW-Authenticate");
        assertTrue(challenge.startsWith("Bearer"), challenge);
    }

    /** Asserts a 401 problem whose challenge is exactly {@code Bearer} (no token was presented). */
    protected static void assertUnauthorizedNoToken(Reply reply, String path) {
        assertUnauthorized(reply, path);
        assertEquals("Bearer", reply.headers().getFirst(HttpHeaders.WWW_AUTHENTICATE));
    }

    /** Asserts a 401 problem whose challenge also carries {@code error="invalid_token"}. */
    protected static void assertUnauthorizedInvalidToken(Reply reply, String path) {
        assertUnauthorized(reply, path);
        assertTrue(reply.headers().getFirst(HttpHeaders.WWW_AUTHENTICATE).contains("error=\"invalid_token\""),
                reply.headers().getFirst(HttpHeaders.WWW_AUTHENTICATE));
    }

    /** Asserts the 403 problem shape with no {@code WWW-Authenticate} header. */
    protected static void assertForbidden(Reply reply, String path) {
        assertEquals(403, reply.status(), () -> "body: " + reply.text());
        assertProblemShape(reply, 403, PROBLEM_FORBIDDEN, path);
        assertFalse(reply.headers().containsHeader(HttpHeaders.WWW_AUTHENTICATE), "403 must not challenge");
    }

    private static void assertProblemShape(Reply reply, int status, String type, String path) {
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, reply.headers().getContentType());
        JsonNode body = reply.json();
        assertEquals(type, body.path("type").asString());
        assertEquals(status, body.path("status").asInt());
        assertEquals(path, body.path("instance").asString());
        assertFalse(body.path("title").asString().isBlank());
        assertFalse(body.path("detail").asString().isBlank());
        assertFalse(body.has("stackTrace"));
        assertFalse(body.has("trace"));
    }

    protected static String randomId() {
        return UUID.randomUUID().toString();
    }

    protected long roleCount() {
        return scalar("SELECT count(*) FROM roles");
    }

    protected long environmentCount() {
        return scalar("SELECT count(*) FROM environments");
    }

    /** Creates an environment with the admin fixture client and returns its id. */
    protected String adminEnvironment(String name) {
        return createEnvironment(name);
    }

    /** Creates a role through the admin fixture client and returns its response. */
    protected Response adminRole(String name) {
        Response created = createRole(name, "Fixture role");
        assertEquals(201, created.status(), () -> "role fixture not created: " + created.body());
        return created;
    }
}
