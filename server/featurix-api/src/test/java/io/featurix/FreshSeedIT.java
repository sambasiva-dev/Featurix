package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Seed behaviour on a dedicated, freshly migrated database that no test writes to or cleans.
 */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class FreshSeedIT {

    private static final PostgreSQLContainer POSTGRES = PostgresSupport.start();
    private static final JsonMapper JSON = JsonMapper.builder().build();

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
    void createClient(@Value("${local.server.port}") int port) {
        client = WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + port)
                .defaultHeader("Authorization", "Bearer " + MockOAuth2Support.tokens().admin())
                .build();
    }

    @Test
    void freshMigrationsSeedFourOrderedDefaultEnvironments() {
        JsonNode list = listEnvironments();

        assertEquals(4, list.size());
        List<String> names = List.of("Dev", "Production", "Stage", "Test");
        List<String> descriptions = List.of("Development", "Production", "Stage", "Test");
        for (int index = 0; index < 4; index++) {
            JsonNode item = list.get(index);
            assertEquals(names.get(index), item.path("name").asString());
            assertEquals(descriptions.get(index), item.path("description").asString());
            assertEquals("2026-12-26T00:00:00Z", item.path("createdAt").asString());
            assertEquals("2026-12-26T00:00:00Z", item.path("updatedAt").asString());
            UUID.fromString(item.path("id").asString());
            assertEquals(5, item.size());
        }
        assertEquals(4, list.valueStream().map(item -> item.path("id").asString()).distinct().count());
    }

    @Test
    void seededDevNameCollidesWithCreateAndLeavesSeedRowUnchanged() {
        JsonNode before = listEnvironments();

        client.post().uri("/api/v1/environments")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"Dev\"}")
                .exchange()
                .expectStatus().isEqualTo(409)
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .jsonPath("$.status").isEqualTo(409)
                .jsonPath("$.title").isNotEmpty()
                .jsonPath("$.detail").isNotEmpty()
                .jsonPath("$.instance").isEqualTo("/api/v1/environments");

        JsonNode after = listEnvironments();
        assertEquals(4, after.size());
        assertEquals("Development", after.get(0).path("description").asString());
        assertEquals(before, after);
    }

    private JsonNode listEnvironments() {
        byte[] body = client.get().uri("/api/v1/environments")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().doesNotExist("ETag")
                .expectBody()
                .returnResult()
                .getResponseBody();
        return JSON.readTree(body);
    }
}
