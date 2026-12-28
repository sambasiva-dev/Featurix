package io.featurix.workspace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import io.featurix.config.WebJsonConfiguration;
import io.featurix.core.workspace.DefaultWorkflow;
import io.featurix.core.workspace.Workspace;
import io.featurix.exception.ApiExceptionHandler;
import io.featurix.workspace.service.WorkspaceService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Contract tests for the workspace endpoints over the real controller, Bean Validation, JSON codecs and exception
 * handler. The service is mocked, so every test that expects a rejection also proves nothing was stored.
 */
@ExtendWith(MockitoExtension.class)
class WorkspaceControllerContractTest {

    private static final Instant NOW = Instant.parse("2026-12-28T12:00:00Z");
    private static final UUID WORKSPACE_ID = UUID.fromString("cccccccc-cccc-cccc-cccc-cccccccccccc");
    private static final UUID WORKFLOW_ID = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final String PATH = "/api/v1/workspaces";
    private static final String DEFAULT = "\"defaultWorkflowId\":\"" + WORKFLOW_ID + "\"";
    private static final String NAME = "\"name\":\"Team alpha\"";
    private static final String DESCRIPTION = "\"description\":\"Main team\"";

    @Mock
    private WorkspaceService workspaceService;

    private JsonMapper jsonMapper;
    private WebTestClient client;

    @org.junit.jupiter.api.BeforeEach
    void setUp() {
        jsonMapper = WebJsonConfiguration.createJsonMapper();
        client = WebTestClient
                .bindToController(new WorkspaceController(workspaceService, new WorkspaceMapperImpl()))
                .controllerAdvice(new ApiExceptionHandler())
                .httpMessageCodecs(configurer -> WebJsonConfiguration.configureCodecs(configurer, jsonMapper))
                .build();
    }

    @Test
    void responseBodiesHaveExactlyTheSixPropertiesAndNoVersion() {
        when(workspaceService.create(any())).thenReturn(Mono.just(new Workspace(WORKSPACE_ID, "Team alpha",
                "Main team", new DefaultWorkflow(WORKFLOW_ID, "Release path"), NOW, NOW, 1L)));

        byte[] body = client.post().uri("/api/v1/workspaces")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"Team alpha\",\"description\":\"Main team\",\"defaultWorkflowId\":\""
                        + WORKFLOW_ID + "\"}")
                .exchange()
                .expectStatus().isCreated()
                .expectBody()
                .returnResult()
                .getResponseBody();

        JsonNode json = jsonMapper.readTree(body);
        Set<String> properties = Set.copyOf(java.util.stream.StreamSupport
                .stream(json.propertyNames().spliterator(), false).toList());
        assertEquals(Set.of("id", "name", "description", "defaultWorkflow", "createdAt", "updatedAt"), properties);
        assertTrue(json.path("defaultWorkflow").isObject());
        assertEquals(Set.of("id", "name"), Set.copyOf(java.util.stream.StreamSupport
                .stream(json.path("defaultWorkflow").propertyNames().spliterator(), false).toList()));
    }

    @Test
    void missingNameIsRejected() {
        for (String body : List.of("{" + DESCRIPTION + "," + DEFAULT + "}",
                "{\"name\":null," + DESCRIPTION + "," + DEFAULT + "}")) {
            assertFieldError(body, "name", "REQUIRED");
        }
        verifyNoInteractions(workspaceService);
    }

    @Test
    void nameOfTheWrongLengthIsRejected() {
        for (String name : List.of("abcd", "a".repeat(36))) {
            assertFieldError("{\"name\":\"" + name + "\"," + DESCRIPTION + "," + DEFAULT + "}", "name",
                    "INVALID_LENGTH");
        }
        verifyNoInteractions(workspaceService);
    }

    @Test
    void disallowedNameCharactersAreRejected() {
        for (String name : List.of("abc_def", "caf\u00e9 bar", "Team.alpha")) {
            assertFieldError("{\"name\":\"" + name + "\"," + DESCRIPTION + "," + DEFAULT + "}", "name",
                    "INVALID_FORMAT");
        }
        verifyNoInteractions(workspaceService);
    }

    @Test
    void leadingOrTrailingSeparatorInNameIsRejected() {
        for (String name : List.of(" abcde", "abcde ", "-abcde", "abcde-")) {
            assertFieldError("{\"name\":\"" + name + "\"," + DESCRIPTION + "," + DEFAULT + "}", "name",
                    "INVALID_FORMAT");
        }
        verifyNoInteractions(workspaceService);
    }

    @Test
    void missingOrBlankDescriptionIsRejected() {
        for (String description : List.of("", "   ")) {
            assertFieldError("{" + NAME + ",\"description\":\"" + description + "\"," + DEFAULT + "}",
                    "description", "REQUIRED");
        }
        assertFieldError("{" + NAME + "," + DEFAULT + "}", "description", "REQUIRED");
        assertFieldError("{" + NAME + ",\"description\":null," + DEFAULT + "}", "description", "REQUIRED");
        verifyNoInteractions(workspaceService);
    }

    @Test
    void overLongDescriptionIsRejected() {
        assertFieldError("{" + NAME + ",\"description\":\"" + "d".repeat(256) + "\"," + DEFAULT + "}",
                "description", "MAX_LENGTH");
        verifyNoInteractions(workspaceService);
    }

    @Test
    void nulCharacterInDescriptionIsRejected() {
        assertFieldError("{" + NAME + ",\"description\":\"bad\\u0000text\"," + DEFAULT + "}",
                "description", "INVALID_FORMAT");
        verifyNoInteractions(workspaceService);
    }

    @Test
    void missingOrNullDefaultWorkflowIsRejected() {
        assertFieldError("{" + NAME + "," + DESCRIPTION + "}", "defaultWorkflowId", "REQUIRED");
        assertFieldError("{" + NAME + "," + DESCRIPTION + ",\"defaultWorkflowId\":null}", "defaultWorkflowId",
                "REQUIRED");
        verifyNoInteractions(workspaceService);
    }

    @Test
    void malformedDefaultWorkflowIsRejected() {
        assertFieldError("{" + NAME + "," + DESCRIPTION + ",\"defaultWorkflowId\":\"not-a-uuid\"}",
                "defaultWorkflowId", "INVALID_UUID");
        verifyNoInteractions(workspaceService);
    }

    @Test
    void defaultWorkflowObjectInARequestIsRejected() {
        assertFieldError("{" + NAME + "," + DESCRIPTION + "," + DEFAULT
                + ",\"defaultWorkflow\":{\"id\":\"" + WORKFLOW_ID + "\",\"name\":\"Release path\"}}",
                "defaultWorkflow", "UNKNOWN_PROPERTY");
        verifyNoInteractions(workspaceService);
    }

    @Test
    void invalidBodyIsReportedBeforeAnUnknownWorkflowOnCreate() {
        JsonNode problem = rejected("{\"name\":\"abcd\"," + DESCRIPTION + ",\"defaultWorkflowId\":\""
                + UUID.fromString("99999999-9999-9999-9999-999999999999") + "\"}");

        assertEquals("INVALID_LENGTH", problem.path("errors").get(0).path("code").asString());
        assertEquals("name", problem.path("errors").get(0).path("field").asString());
        verifyNoInteractions(workspaceService);
    }

    @Test
    void unknownPropertyIsRejected() {
        assertFieldError("{" + NAME + "," + DESCRIPTION + "," + DEFAULT + ",\"colour\":\"red\"}", "colour",
                "UNKNOWN_PROPERTY");
        verifyNoInteractions(workspaceService);
    }

    @Test
    void unreadableRequestIsA400Problem() {
        JsonNode problem = rejected("{");

        assertEquals("Malformed request", problem.path("title").asString());
        verifyNoInteractions(workspaceService);
    }

    private JsonNode rejected(String body) {
        byte[] bytes = client.post().uri(PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .returnResult()
                .getResponseBody();
        return jsonMapper.readTree(bytes);
    }

    private void assertFieldError(String body, String field, String code) {
        JsonNode problem = rejected(body);
        boolean found = false;
        for (JsonNode error : problem.path("errors")) {
            if (field.equals(error.path("field").asString()) && code.equals(error.path("code").asString())) {
                found = true;
            }
        }
        assertTrue(found, "expected " + code + " on " + field + " but was " + problem);
    }

    @Test
    void invalidBodyIsReportedBeforeAnUnknownWorkspaceOnUpdate() {
        JsonNode problem = rejectedPut("{\"name\":\"abcd\",\"description\":\"Main team\",\"defaultWorkflowId\":\""
                + WORKFLOW_ID + "\"}");

        assertEquals("INVALID_LENGTH", problem.path("errors").get(0).path("code").asString());
        verifyNoInteractions(workspaceService);
    }

    private JsonNode rejectedPut(String body) {
        byte[] bytes = client.put().uri(PATH + "/" + WORKSPACE_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .returnResult()
                .getResponseBody();
        return jsonMapper.readTree(bytes);
    }
}
