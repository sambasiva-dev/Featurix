package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.stream.StreamSupport;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Valid-token reads that assert seeded content (I-28, I-33, I-50, I-55, I-60, I-70). The shared harness empties the
 * tables around every test, so these cases own a freshly migrated container that no test writes to or cleans.
 */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SeededTokenAccessIT {

    private static final PostgreSQLContainer POSTGRES = PostgresSupport.start();
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final TestTokens tokens = MockOAuth2Support.tokens();
    private WebTestClient client;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        PostgresSupport.register(registry, POSTGRES);
        MockOAuth2Support.register(registry);
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @BeforeEach
    void bindClient(@Value("${local.server.port}") int port) {
        client = WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + port)
                .responseTimeout(Duration.ofSeconds(20))
                .build();
    }

    private JsonNode list(String token, String path) {
        EntityExchangeResult<byte[]> result = client.get().uri(path)
                .headers(headers -> headers.setBearerAuth(token))
                .exchange().expectStatus().isOk().expectBody().returnResult();
        return JSON.readTree(result.getResponseBody());
    }

    private static List<String> names(JsonNode array) {
        return StreamSupport.stream(array.spliterator(), false).map(item -> item.path("name").asString()).toList();
    }

    @Test
    @DisplayName("I-28 non-admin reads roles and responsibilities")
    void i28NonAdminReadsRolesAndResponsibilities() {
        assertTrue(names(list(tokens.reader(), "/api/v1/roles")).contains("Admin"));
        assertEquals(8, list(tokens.reader(), "/api/v1/responsibilities").size());
    }

    @Test
    @DisplayName("I-33 the seeded Admin role is listed for a token without roles")
    void i33SeededAdminRoleIsListedForATokenWithoutRoles() {
        assertTrue(names(list(tokens.noRoles(), "/api/v1/roles")).contains("Admin"));
    }

    @Test
    @DisplayName("I-50 environments: read with a valid token lists the four seeded environments")
    void i50EnvironmentsReadWithAValidTokenSucceeds() {
        assertEquals(List.of("Dev", "Production", "Stage", "Test"),
                names(list(tokens.noRoles(), "/api/v1/environments")));
    }

    @Test
    @DisplayName("I-55 workspaces: read with a valid token lists Global")
    void i55WorkspacesReadWithAValidTokenSucceeds() {
        assertTrue(names(list(tokens.noRoles(), "/api/v1/workspaces")).contains("Global"));
    }

    @Test
    @DisplayName("I-60 workflows: read with a valid token lists Standard Release")
    void i60WorkflowsReadWithAValidTokenSucceeds() {
        assertTrue(names(list(tokens.noRoles(), "/api/v1/workflows")).contains("Standard Release"));
    }

    @Test
    @DisplayName("I-70 roles: read with a valid token lists Admin")
    void i70RolesReadWithAValidTokenSucceeds() {
        assertTrue(names(list(tokens.noRoles(), "/api/v1/roles")).contains("Admin"));
    }
}
