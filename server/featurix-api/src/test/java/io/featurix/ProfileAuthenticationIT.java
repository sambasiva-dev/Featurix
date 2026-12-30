package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * I-06: no profile disables authentication. The application is started once per profile with the three required
 * settings supplied (under bare {@code default} nothing is configured and start-up fails by design, see I-01) and
 * answers 401 to a request without a token, even one carrying headers that look like an off switch.
 */
@Tag("integration")
class ProfileAuthenticationIT {

    private static final PostgreSQLContainer POSTGRES = PostgresSupport.start();
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String PATH = "/api/v1/workflows";

    @ParameterizedTest(name = "I-06 profile {0} answers 401 without a token")
    @ValueSource(strings = {"default", "local", "test"})
    void i06NoProfileDisablesAuthentication(String profile) throws Exception {
        assertUnauthorizedInContext(profile, List.of());
    }

    @Test
    @DisplayName("I-06 a featurix.security.enabled=false setting changes nothing")
    void i06EnabledFalseSettingIsIgnored() throws Exception {
        assertUnauthorizedInContext("default", List.of("--featurix.security.enabled=false"));
    }

    private static void assertUnauthorizedInContext(String profile, List<String> extra) throws Exception {
        int port = freePort();
        List<String> args = new ArrayList<>(List.of(
                "--server.port=" + port,
                "--spring.profiles.active=" + profile,
                "--FEATURIX_DB_HOST=" + POSTGRES.getHost(),
                "--FEATURIX_DB_PORT=" + POSTGRES.getMappedPort(5432),
                "--FEATURIX_DB_NAME=" + POSTGRES.getDatabaseName(),
                "--FEATURIX_DB_USER=" + POSTGRES.getUsername(),
                "--FEATURIX_DB_PASSWORD=" + POSTGRES.getPassword(),
                "--featurix.security.issuer=https://idp.example/featurix",
                "--featurix.security.audience=" + TestTokens.AUDIENCE,
                "--featurix.security.tenant-id=" + TestTokens.TENANT,
                "--featurix.security.identity-claim=" + TestTokens.IDENTITY_CLAIM));
        args.addAll(extra);
        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(FeaturixApiApplication.class)
                .web(WebApplicationType.REACTIVE)
                .run(args.toArray(String[]::new))) {
            assertTrue(List.of(context.getEnvironment().getActiveProfiles()).contains(profile)
                    || "default".equals(profile), "profile " + profile + " is active");
            assertProblem401(request(port, "Accept", "application/json"));
            assertProblem401(request(port, "X-Auth-Disabled", "true", "X-Featurix-Auth", "off"));
        }
    }

    private static HttpResponse<String> request(int port, String... headers) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + PATH)).GET();
        for (int i = 0; i < headers.length; i += 2) {
            builder.header(headers[i], headers[i + 1]);
        }
        return HttpClient.newHttpClient().send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static void assertProblem401(HttpResponse<String> response) {
        assertEquals(401, response.statusCode(), response.body());
        assertTrue(response.headers().firstValue("Content-Type").orElse("").startsWith("application/problem+json"));
        JsonNode body = JSON.readTree(response.body());
        assertEquals("https://featurix.io/problems/unauthorized", body.path("type").asString());
        assertEquals(401, body.path("status").asInt());
        assertEquals(PATH, body.path("instance").asString());
        assertFalse(response.headers().firstValue("WWW-Authenticate").isEmpty());
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }
}
