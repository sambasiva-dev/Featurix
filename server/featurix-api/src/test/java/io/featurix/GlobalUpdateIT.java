package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;

import io.featurix.AbstractApiIT.Response;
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

/**
 * The only test that changes the seeded Global row: its description and default workflow may change, its name may
 * not. It owns its container, so no other class sees the change.
 */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GlobalUpdateIT {

    private static final String WORKSPACES = "/api/v1/workspaces";
    private static final String WORKFLOWS = "/api/v1/workflows";
    private static final String GLOBAL_ID = "01a2b0c4-5b00-7001-9c42-2b6e8d14f0a7";
    private static final String DEV = "01a2afa5-ac00-7000-9573-f3341b7b3b4e";
    private static final String TEST = "01a2afa5-ac00-7001-a92d-4138eb8e064e";

    private static final PostgreSQLContainer POSTGRES = PostgresSupport.start();

    private WebTestClient client;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        PostgresSupport.register(registry, POSTGRES);
        MockOAuth2Support.register(registry);
    }

    @BeforeEach
    void bindClient(@Value("${local.server.port}") int port) {
        client = WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + port)
                .defaultHeader("Authorization", "Bearer " + MockOAuth2Support.tokens().admin())
                .responseTimeout(Duration.ofSeconds(20))
                .build();
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    void globalKeepsItsNameWhileDescriptionAndWorkflowChange() {
        Response workflow = AbstractApiIT.read(client.post().uri(WORKFLOWS)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"Hotfix route\",\"description\":\"Urgent\",\"environmentIds\":[\"" + DEV
                        + "\",\"" + TEST + "\"]}")
                .exchange());
        Response global = AbstractApiIT.read(client.get().uri(WORKSPACES + "/" + GLOBAL_ID).exchange());

        Response updated = AbstractApiIT.read(client.put().uri(WORKSPACES + "/" + GLOBAL_ID)
                .header("If-Match", global.etag())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"Global\",\"description\":\"Shared by everyone\",\"defaultWorkflowId\":\""
                        + workflow.id() + "\"}")
                .exchange());

        assertEquals(200, updated.status());
        assertEquals("\"2\"", updated.etag());
        assertEquals("Global", updated.text("name"));
        assertEquals("Shared by everyone", updated.text("description"));
        assertEquals("Hotfix route", updated.body().path("defaultWorkflow").path("name").asString());
    }
}
