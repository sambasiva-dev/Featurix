package io.featurix.role;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.StreamSupport;

import io.featurix.config.WebJsonConfiguration;
import io.featurix.core.role.Responsibility;
import io.featurix.core.role.Role;
import io.featurix.core.role.RoleGrant;
import io.featurix.exception.ApiExceptionHandler;
import io.featurix.role.service.RoleService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Contract tests for the role endpoints over the real controller, Bean Validation, JSON codecs, mapper and exception
 * handler. The service is mocked, so every test that expects a rejection also proves nothing was stored.
 */
@ExtendWith(MockitoExtension.class)
class RoleControllerContractTest {

    private static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");
    private static final UUID ROLE_ID = UUID.fromString("cccccccc-cccc-cccc-cccc-cccccccccccc");
    private static final UUID ENV_ID = UUID.fromString("eeeeeeee-eeee-eeee-eeee-eeeeeeeeeeee");
    private static final String PATH = "/api/v1/roles";
    private static final String NAME = "\"name\":\"Auditor\"";
    private static final String DESCRIPTION = "\"description\":\"Reads everything\"";
    private static final Set<String> ROLE_PROPERTIES =
            Set.of("id", "name", "description", "grants", "effectiveGrants", "createdAt", "updatedAt");

    @Mock
    private RoleService roleService;

    private JsonMapper jsonMapper;
    private WebTestClient client;

    @BeforeEach
    void setUp() {
        jsonMapper = WebJsonConfiguration.createJsonMapper();
        client = WebTestClient
                .bindToController(new RoleController(roleService, new RoleMapperImpl()))
                .controllerAdvice(new ApiExceptionHandler())
                .httpMessageCodecs(configurer -> WebJsonConfiguration.configureCodecs(configurer, jsonMapper))
                .build();
    }

    @Test
    void roleBodiesHaveExactlySevenPropertiesAndNoVersion() {
        Role role = new Role(ROLE_ID, "Auditor", "Reads everything",
                List.of(new RoleGrant(Responsibility.MANAGE_FLAG, ENV_ID, "Dev")), NOW, NOW, 7L);
        when(roleService.create(any())).thenReturn(Mono.just(role));
        when(roleService.get(ROLE_ID)).thenReturn(Mono.just(role));

        WebTestClient.ResponseSpec created = client.post().uri(PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{" + NAME + "," + DESCRIPTION + "}")
                .exchange()
                .expectStatus().isCreated()
                .expectHeader().valueEquals("ETag", "\"7\"");
        byte[] createdBody = created.expectHeader().value("Location", location -> assertTrue(
                location.endsWith(PATH + "/" + ROLE_ID))).expectBody().returnResult().getResponseBody();
        byte[] readBody = client.get().uri(PATH + "/" + ROLE_ID)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("ETag", "\"7\"")
                .expectBody()
                .returnResult()
                .getResponseBody();

        for (byte[] bytes : List.of(createdBody, readBody)) {
            JsonNode json = jsonMapper.readTree(bytes);
            assertEquals(ROLE_PROPERTIES, propertiesOf(json));
            assertFalse(json.has("version"));
            assertTrue(Instant.parse(json.path("createdAt").asString()).equals(NOW));
            assertTrue(json.path("updatedAt").asString().endsWith("Z"));
            for (String array : List.of("grants", "effectiveGrants")) {
                assertFalse(json.path(array).isEmpty());
                for (JsonNode grant : json.path(array)) {
                    assertEquals(Set.of("responsibility", "environment"), propertiesOf(grant));
                    assertEquals(Set.of("id", "name"), propertiesOf(grant.path("environment")));
                }
            }
            assertEquals(1, json.path("grants").size());
            assertEquals(3, json.path("effectiveGrants").size());
        }
    }

    @Test
    void grantsPropertyOnCreateIsRejectedWithAGrantsError() {
        assertFieldError(HttpMethod.POST, PATH, "{" + NAME + "," + DESCRIPTION + ",\"grants\":[]}", "grants",
                "UNKNOWN_PROPERTY");
        assertFieldError(HttpMethod.POST, PATH, "{" + NAME + "," + DESCRIPTION + ",\"effectiveGrants\":[]}",
                "effectiveGrants", "UNKNOWN_PROPERTY");
        verifyNoInteractions(roleService);
    }

    @Test
    void nameOfTwoCharactersIsRejected() {
        for (HttpMethod method : List.of(HttpMethod.POST, HttpMethod.PUT)) {
            JsonNode error = assertFieldError(method, pathFor(method), body("ab", "Reads everything"), "name",
                    "INVALID_LENGTH");
            assertFalse(error.path("message").asString().isBlank());
        }
        verifyNoInteractions(roleService);
    }

    @Test
    void nameOfThirtySixCharactersIsRejected() {
        for (HttpMethod method : List.of(HttpMethod.POST, HttpMethod.PUT)) {
            JsonNode error = assertFieldError(method, pathFor(method), body("a".repeat(36), "Reads everything"),
                    "name", "INVALID_LENGTH");
            assertTrue(error.path("message").asString().contains("35"));
            assertFalse(error.path("message").asString().contains("36"));
        }
        verifyNoInteractions(roleService);
    }

    @Test
    void missingNullOrBlankNameIsRejected() {
        for (String json : List.of("{" + DESCRIPTION + "}", "{\"name\":null," + DESCRIPTION + "}")) {
            assertFieldError(HttpMethod.POST, PATH, json, "name", "REQUIRED");
        }
        for (String blank : List.of("", "   ")) {
            JsonNode error = assertFieldError(HttpMethod.POST, PATH, body(blank, "Reads everything"), "name", null);
            assertFalse(error.path("code").asString().isBlank());
            assertFalse(error.path("message").asString().isBlank());
        }
        verifyNoInteractions(roleService);
    }

    @Test
    void disallowedNameCharactersAreRejected() {
        for (String name : List.of("Team_Lead", "Team Lead", "Team.Lead", "\u00c9quipe", "abc\\n", "abc\\t")) {
            assertFieldError(HttpMethod.POST, PATH, body(name, "Reads everything"), "name", "INVALID_FORMAT");
        }
        verifyNoInteractions(roleService);
    }

    @Test
    void descriptionOfTwoHundredFiftySixCharactersIsRejected() {
        for (HttpMethod method : List.of(HttpMethod.POST, HttpMethod.PUT)) {
            JsonNode error = assertFieldError(method, pathFor(method), body("Auditor", "x".repeat(256)),
                    "description", "MAX_LENGTH");
            assertTrue(error.path("message").asString().contains("255"));
            assertFalse(error.path("message").asString().contains("500"));
        }
        verifyNoInteractions(roleService);
    }

    @Test
    void missingNullOrBlankDescriptionIsRejected() {
        for (String json : List.of("{" + NAME + "}", "{" + NAME + ",\"description\":null}",
                "{" + NAME + ",\"description\":\"\"}", "{" + NAME + ",\"description\":\"   \"}")) {
            assertFieldError(HttpMethod.POST, PATH, json, "description", "REQUIRED");
        }
        verifyNoInteractions(roleService);
    }

    @Test
    void malformedUuidInGrantPathReturns400() {
        List<String> paths = List.of(
                PATH + "/not-a-uuid/grants/Edit-Flag/environments/" + ENV_ID,
                PATH + "/" + ROLE_ID + "/grants/Edit-Flag/environments/not-a-uuid");
        for (HttpMethod method : List.of(HttpMethod.PUT, HttpMethod.DELETE)) {
            for (String path : paths) {
                JsonNode problem = problem(client.method(method).uri(path).exchange(), path);
                assertEquals("INVALID_UUID", problem.path("errors").get(0).path("code").asString());
            }
        }
        verifyNoInteractions(roleService);
    }

    @Test
    void invalidBodyIsReportedBeforeAnUnknownRoleOnUpdate() {
        UUID unknown = UUID.fromString("99999999-9999-9999-9999-999999999999");
        String path = PATH + "/" + unknown;

        JsonNode error = assertFieldError(HttpMethod.PUT, path, body("ab", "Reads everything"), "name",
                "INVALID_LENGTH");

        assertEquals("name", error.path("field").asString());
        verifyNoInteractions(roleService);
    }

    @Test
    void unknownPropertyOnCreateIsRejected() {
        assertFieldError(HttpMethod.POST, PATH, "{" + NAME + "," + DESCRIPTION + ",\"color\":\"blue\"}", "color",
                "UNKNOWN_PROPERTY");
        verifyNoInteractions(roleService);
    }

    @Test
    void unreadableRequestsAre400Problems() {
        problem(client.post().uri(PATH).contentType(MediaType.APPLICATION_JSON).bodyValue("{\"name\":").exchange(),
                PATH);
        problem(client.post().uri(PATH).contentType(MediaType.TEXT_PLAIN).bodyValue("name=Auditor").exchange(),
                PATH);
        String path = PATH + "/not-a-uuid";
        JsonNode problem = problem(client.get().uri(path).exchange(), path);

        JsonNode error = problem.path("errors").get(0);
        assertEquals("roleId", error.path("field").asString());
        assertEquals("INVALID_UUID", error.path("code").asString());
        String message = error.path("message").asString().toLowerCase();
        assertFalse(message.contains("workspace") || message.contains("workflow") || message.contains("environment"));
        verifyNoInteractions(roleService);
    }

    @Test
    void nulCharacterInDescriptionIsRejected() {
        assertFieldError(HttpMethod.POST, PATH, "{" + NAME + ",\"description\":\"bad\\u0000text\"}", "description",
                "INVALID_FORMAT");
        verifyNoInteractions(roleService);
    }

    @Test
    void requestRejectsEffectiveGrantsAndGrantsOnUpdateToo() {
        String path = PATH + "/" + ROLE_ID;
        assertFieldError(HttpMethod.PUT, path, "{" + NAME + "," + DESCRIPTION + ",\"grants\":[]}", "grants",
                "UNKNOWN_PROPERTY");
        assertFieldError(HttpMethod.PUT, path, "{" + NAME + "," + DESCRIPTION + ",\"effectiveGrants\":[]}",
                "effectiveGrants", "UNKNOWN_PROPERTY");
        verifyNoInteractions(roleService);
    }

    private static String body(String name, String description) {
        return "{\"name\":\"" + name + "\",\"description\":\"" + description + "\"}";
    }

    private static String pathFor(HttpMethod method) {
        return HttpMethod.PUT.equals(method) ? PATH + "/" + ROLE_ID : PATH;
    }

    private static Set<String> propertiesOf(JsonNode node) {
        return Set.copyOf(StreamSupport.stream(node.propertyNames().spliterator(), false).toList());
    }

    /** Sends the request, expects a 400 problem for the given path with no internals, and returns the problem. */
    private JsonNode problem(WebTestClient.ResponseSpec exchange, String path) {
        byte[] bytes = exchange
                .expectStatus().isBadRequest()
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .returnResult()
                .getResponseBody();
        JsonNode problem = jsonMapper.readTree(bytes);
        assertEquals(400, problem.path("status").asInt());
        assertEquals(path, problem.path("instance").asString());
        assertFalse(problem.path("title").asString().isBlank());
        assertFalse(problem.path("detail").asString().isBlank());
        assertFalse(problem.has("trace"));
        assertFalse(problem.has("stackTrace"));
        assertFalse(problem.path("detail").asString().contains("Exception"));
        assertFalse(problem.path("detail").asString().contains("io.featurix"));
        return problem;
    }

    /**
     * Sends a body, expects a 400 problem and returns the error entry for the field. When {@code code} is not
     * {@code null} the entry must carry exactly that code.
     */
    private JsonNode assertFieldError(HttpMethod method, String path, String body, String field, String code) {
        JsonNode problem = problem(client.method(method).uri(path)
                .contentType(MediaType.APPLICATION_JSON).bodyValue(body).exchange(), path);
        for (JsonNode error : problem.path("errors")) {
            if (field.equals(error.path("field").asString())
                    && (code == null || code.equals(error.path("code").asString()))) {
                return error;
            }
        }
        throw new AssertionError("expected " + code + " on " + field + " but was " + problem);
    }
}
