package io.featurix.role;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.stream.StreamSupport;

import io.featurix.config.WebJsonConfiguration;
import io.featurix.exception.ApiExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Contract tests for the responsibilities endpoint over the real controller and exception handler. Nothing is mocked:
 * the controller has no collaborator.
 */
class ResponsibilityControllerContractTest {

    private static final String PATH = "/api/v1/responsibilities";

    private JsonMapper jsonMapper;
    private WebTestClient client;

    @BeforeEach
    void setUp() {
        jsonMapper = WebJsonConfiguration.createJsonMapper();
        client = WebTestClient
                .bindToController(new ResponsibilityController())
                .controllerAdvice(new ApiExceptionHandler())
                .httpMessageCodecs(configurer -> WebJsonConfiguration.configureCodecs(configurer, jsonMapper))
                .build();
    }

    @Test
    void listsExactlyEightResponsibilitiesInOrderEachWithOnlyNameAndImplies() {
        JsonNode body = list();

        assertEquals(8, body.size());
        assertEquals(List.of("Approve-Propagation", "Edit-Flag", "Manage-Flag", "Manage-Workspace",
                "View-Environment", "View-Flag", "View-Workflow", "View-Workspace"),
                body.valueStream().map(item -> item.path("name").asString()).toList());
        body.valueStream().forEach(item -> assertEquals(Set.of("name", "implies"),
                Set.copyOf(StreamSupport.stream(item.propertyNames().spliterator(), false).toList())));
    }

    @Test
    void manageFlagImpliesEditThenViewAndManageWorkspaceImpliesViewWorkspace() {
        JsonNode body = list();

        for (JsonNode item : body) {
            String name = item.path("name").asString();
            assertTrue(item.path("implies").isArray(), name + " implies is an array");
            List<String> implies = item.path("implies").valueStream().map(JsonNode::asString).toList();
            switch (name) {
                case "Manage-Flag" -> assertEquals(List.of("Edit-Flag", "View-Flag"), implies);
                case "Manage-Workspace" -> assertEquals(List.of("View-Workspace"), implies);
                default -> assertEquals(List.of(), implies, name);
            }
        }
    }

    @Test
    void postToResponsibilitiesIs405ProblemAndListStillHasEight() {
        client.post().uri(PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"Delete-Flag\"}")
                .exchange()
                .expectStatus().isEqualTo(405)
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectHeader().value(HttpHeaders.ALLOW, allow -> assertTrue(allow.contains("GET")))
                .expectBody()
                .jsonPath("$.status").isEqualTo(405);

        JsonNode body = list();
        assertEquals(8, body.size());
        assertTrue(body.valueStream().noneMatch(item -> item.path("name").asString().equals("Delete-Flag")));
    }

    private JsonNode list() {
        byte[] body = client.get().uri(PATH)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentType(MediaType.APPLICATION_JSON)
                .expectBody()
                .returnResult()
                .getResponseBody();
        return jsonMapper.readTree(body);
    }
}
