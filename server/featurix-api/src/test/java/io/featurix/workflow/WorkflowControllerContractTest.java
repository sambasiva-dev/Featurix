package io.featurix.workflow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.ArrayList;
import java.util.List;

import io.featurix.config.WebJsonConfiguration;
import io.featurix.exception.ApiExceptionHandler;
import io.featurix.workflow.service.WorkflowService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Contract tests for the workflow endpoints over the real controller, Bean Validation, JSON codecs and exception
 * handler. The service is mocked, so every test that expects a rejection also proves nothing was stored.
 */
@ExtendWith(MockitoExtension.class)
class WorkflowControllerContractTest {

    private static final String COLLECTION = "/api/v1/workflows";
    private static final String ID = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";
    private static final String DEV = "aaaaaaaa-0000-0000-0000-000000000001";
    private static final String STAGE = "aaaaaaaa-0000-0000-0000-000000000002";
    private static final String UNKNOWN = "99999999-9999-9999-9999-999999999999";
    private static final String DESCRIPTION = "\"Main release route\"";
    private static final String IDS = "[\"" + DEV + "\",\"" + STAGE + "\"]";

    @Mock
    private WorkflowService workflowService;

    private JsonMapper jsonMapper;
    private LocalValidatorFactoryBean validator;
    private WebTestClient client;

    @BeforeEach
    void setUp() {
        jsonMapper = WebJsonConfiguration.createJsonMapper();
        validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        client = WebTestClient
                .bindToController(new WorkflowController(workflowService, new WorkflowMapperImpl()))
                .controllerAdvice(new ApiExceptionHandler())
                .validator(validator)
                .httpMessageCodecs(configurer -> WebJsonConfiguration.configureCodecs(configurer, jsonMapper))
                .build();
    }

    @AfterEach
    void tearDown() {
        validator.close();
    }

    @Test
    void missingNameIsRejected() {
        String absent = "{\"description\":" + DESCRIPTION + ",\"environmentIds\":" + IDS + "}";
        String nullName = "{\"name\":null,\"description\":" + DESCRIPTION + ",\"environmentIds\":" + IDS + "}";

        for (String body : List.of(absent, nullName)) {
            assertFieldError(post(body), 400, "name", "REQUIRED");
        }
        verifyNoInteractions(workflowService);
    }

    @Test
    void wrongNameLengthIsRejected() {
        assertFieldError(post(body("Rel1", DESCRIPTION, IDS)), 400, "name", "INVALID_LENGTH");
        String longName = "A" + "b".repeat(35);
        assertEquals(36, longName.length());
        EntityExchangeResult<byte[]> longResult = post(body(longName, DESCRIPTION, IDS));
        assertFieldError(longResult, 400, "name", "INVALID_LENGTH");
        assertFalse(fieldMessage(longResult, "name").contains("36"));
        assertTrue(fieldMessage(longResult, "name").contains("35"));

        EntityExchangeResult<byte[]> put = put(ID, body("Rel1", DESCRIPTION, IDS));
        assertFieldError(put, 400, "name", "INVALID_LENGTH");
        verifyNoInteractions(workflowService);
    }

    @Test
    void disallowedNameCharactersAreRejected() {
        for (String name : List.of("Release_path", "Release.path", "Rel\u00e9ase path", "Release\\tpath",
                "Release path\\n")) {
            assertFieldError(post(body(name, DESCRIPTION, IDS)), 400, "name", "INVALID_FORMAT");
        }
        verifyNoInteractions(workflowService);
    }

    @Test
    void leadingOrTrailingSeparatorIsRejected() {
        for (String name : List.of(" Release", "Release ", "-Release", "Release-")) {
            assertFieldError(post(body(name, DESCRIPTION, IDS)), 400, "name", "INVALID_FORMAT");
        }
        verifyNoInteractions(workflowService);
    }

    @Test
    void missingOrBlankDescriptionIsRejected() {
        String absent = "{\"name\":\"Release path\",\"environmentIds\":" + IDS + "}";
        List<String> bodies = List.of(absent,
                body("Release path", "null", IDS),
                body("Release path", "\"\"", IDS),
                body("Release path", "\"   \"", IDS));
        for (String body : bodies) {
            assertFieldError(post(body), 400, "description", "REQUIRED");
        }
        verifyNoInteractions(workflowService);
    }

    @Test
    void overLongDescriptionIsRejected() {
        String description = "\"" + "x".repeat(256) + "\"";
        EntityExchangeResult<byte[]> created = post(body("Release path", description, IDS));
        assertFieldError(created, 400, "description", "MAX_LENGTH");
        assertTrue(fieldMessage(created, "description").contains("255"));
        assertFalse(fieldMessage(created, "description").contains("500"));

        assertFieldError(put(ID, body("Release path", description, IDS)), 400, "description", "MAX_LENGTH");
        verifyNoInteractions(workflowService);
    }

    @Test
    void nulCharacterInDescriptionIsRejected() {
        String description = "\"Main\\u0000route\"";

        assertFieldError(post(body("Release path", description, IDS)), 400, "description", "INVALID_FORMAT");
        assertFieldError(put(ID, body("Release path", description, IDS)), 400, "description", "INVALID_FORMAT");
        verifyNoInteractions(workflowService);
    }

    @Test
    void missingOrTooShortSequenceIsRejected() {
        String absent = "{\"name\":\"Release path\",\"description\":" + DESCRIPTION + "}";
        assertFieldError(post(absent), 400, "environmentIds", "REQUIRED");
        assertFieldError(post(body("Release path", DESCRIPTION, "null")), 400, "environmentIds", "REQUIRED");
        assertFieldError(post(body("Release path", DESCRIPTION, "[]")), 400, "environmentIds", "INVALID_LENGTH");
        assertFieldError(post(body("Release path", DESCRIPTION, "[\"" + DEV + "\"]")), 400, "environmentIds",
                "INVALID_LENGTH");
        verifyNoInteractions(workflowService);
    }

    @Test
    void nullOrMalformedEntryIsReportedAtItsIndex() {
        assertFieldError(post(body("Release path", DESCRIPTION, "[\"" + DEV + "\",null]")), 400,
                "environmentIds[1]", "REQUIRED");
        for (String bad : List.of("\"not-a-uuid\"", "\"\"", "\"1-1-1-1-1\"")) {
            assertFieldError(post(body("Release path", DESCRIPTION, "[\"" + DEV + "\"," + bad + "]")), 400,
                    "environmentIds[1]", "INVALID_UUID");
        }
        EntityExchangeResult<byte[]> numeric = post(body("Release path", DESCRIPTION, "[\"" + DEV + "\",5]"));
        assertEquals(400, numeric.getStatus().value());
        assertFalse(fieldCode(numeric, "environmentIds[1]").isBlank());

        EntityExchangeResult<byte[]> twoBad = post(body("Release path", DESCRIPTION,
                "[\"not-a-uuid\",\"" + DEV + "\",null]"));
        assertFieldError(twoBad, 400, "environmentIds[0]", "INVALID_UUID");
        assertFieldError(twoBad, 400, "environmentIds[2]", "REQUIRED");
        verifyNoInteractions(workflowService);
    }

    @Test
    void unknownPropertyIsRejected() {
        String body = "{\"name\":\"Release path\",\"description\":" + DESCRIPTION + ",\"environmentIds\":" + IDS
                + ",\"color\":\"blue\"}";

        assertFieldError(post(body), 400, "color", "UNKNOWN_PROPERTY");
        verifyNoInteractions(workflowService);
    }

    @Test
    void unreadableRequestIsA400Problem() {
        EntityExchangeResult<byte[]> malformed = post("{\"name\":");
        assertProblemShape(malformed, 400, COLLECTION);
        assertFalse(malformed.getResponseBody() == null);

        EntityExchangeResult<byte[]> plainText = client.post().uri(COLLECTION)
                .contentType(MediaType.TEXT_PLAIN)
                .bodyValue("name=Release")
                .exchange()
                .expectBody()
                .returnResult();
        assertProblemShape(plainText, 400, COLLECTION);

        EntityExchangeResult<byte[]> badPath = client.get().uri(COLLECTION + "/not-a-uuid")
                .exchange()
                .expectBody()
                .returnResult();
        assertProblemShape(badPath, 400, COLLECTION + "/not-a-uuid");
        assertFieldError(badPath, 400, "workflowId", "INVALID_UUID");
        assertFalse(fieldMessage(badPath, "workflowId").toLowerCase().contains("environment"));
        verifyNoInteractions(workflowService);
    }

    private static String body(String name, String description, String environmentIds) {
        return "{\"name\":\"" + name + "\",\"description\":" + description + ",\"environmentIds\":" + environmentIds
                + "}";
    }

    private EntityExchangeResult<byte[]> post(String body) {
        return client.post().uri(COLLECTION)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange()
                .expectBody()
                .returnResult();
    }

    private EntityExchangeResult<byte[]> put(String id, String body) {
        return client.put().uri(COLLECTION + "/" + id)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange()
                .expectBody()
                .returnResult();
    }

    /** Status, problem media type, RFC 7807 members, and no internal details. */
    private void assertProblemShape(EntityExchangeResult<byte[]> result, int status, String instance) {
        JsonNode body = read(result);
        assertEquals(status, result.getStatus().value());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, result.getResponseHeaders().getContentType());
        assertEquals(status, body.path("status").asInt());
        assertEquals(instance, body.path("instance").asString());
        assertFalse(body.path("title").asString().isBlank());
        assertFalse(body.path("detail").asString().isBlank());
        assertFalse(body.has("trace"));
        assertFalse(body.has("stackTrace"));
    }

    private void assertFieldError(EntityExchangeResult<byte[]> result, int status, String field, String code) {
        assertTrue(instanceOf(result).startsWith(COLLECTION), "instance must name the workflow path");
        assertProblemShape(result, status, instanceOf(result));
        JsonNode error = errorFor(result, field);
        assertEquals(code, error.path("code").asString());
        assertFalse(error.path("message").asString().isBlank());
    }

    private String fieldMessage(EntityExchangeResult<byte[]> result, String field) {
        return errorFor(result, field).path("message").asString();
    }

    private String fieldCode(EntityExchangeResult<byte[]> result, String field) {
        return errorFor(result, field).path("code").asString();
    }

    private JsonNode errorFor(EntityExchangeResult<byte[]> result, String field) {
        JsonNode body = read(result);
        List<JsonNode> matches = new ArrayList<>();
        for (JsonNode error : body.path("errors")) {
            if (field.equals(error.path("field").asString())) {
                matches.add(error);
            }
        }
        assertEquals(1, matches.size(), "expected exactly one error for " + field + " in " + body);
        return matches.get(0);
    }

    private String instanceOf(EntityExchangeResult<byte[]> result) {
        return read(result).path("instance").asString();
    }

    private JsonNode read(EntityExchangeResult<byte[]> result) {
        byte[] bytes = result.getResponseBody();
        assertTrue(bytes != null && bytes.length > 0, "expected a problem body");
        return jsonMapper.readTree(bytes);
    }
}
