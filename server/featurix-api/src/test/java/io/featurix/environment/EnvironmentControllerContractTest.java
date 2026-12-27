package io.featurix.environment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.featurix.core.environment.ConcurrentEnvironmentUpdateException;
import io.featurix.core.environment.Environment;
import io.featurix.core.environment.EnvironmentNotFoundException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import io.featurix.environment.model.EnvironmentRequest;
import io.featurix.environment.service.EnvironmentService;
import io.featurix.exception.ApiExceptionHandler;
import io.featurix.config.WebJsonConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class EnvironmentControllerContractTest {

    private static final UUID ENVIRONMENT_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final Instant CREATED_AT = Instant.parse("2026-12-26T00:00:00Z");
    private static final Instant UPDATED_AT = Instant.parse("2026-12-26T12:00:00Z");
    private static final String COLLECTION_PATH = "/api/v1/environments";

    @Mock
    private EnvironmentService environmentService;

    private JsonMapper jsonMapper;
    private LocalValidatorFactoryBean validator;
    private WebTestClient client;

    @BeforeEach
    void setUp() {
        jsonMapper = WebJsonConfiguration.createJsonMapper();
        validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        client = WebTestClient
                .bindToController(new EnvironmentController(environmentService, new EnvironmentMapperImpl()))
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
    void allowedFieldsOnlyDecodeAndReachServiceWith201Response() {
        Environment created = new Environment(ENVIRONMENT_ID, "Canary", "Canary testing",
                CREATED_AT, CREATED_AT, 1L);
        when(environmentService.create(any(EnvironmentRequest.class))).thenReturn(Mono.just(created));

        EntityExchangeResult<byte[]> result = client.post()
                .uri(COLLECTION_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"Canary\",\"description\":\"Canary testing\"}")
                .exchange()
                .expectStatus().isCreated()
                .expectHeader().valueEquals(HttpHeaders.LOCATION, COLLECTION_PATH + "/" + ENVIRONMENT_ID)
                .expectHeader().valueEquals(HttpHeaders.ETAG, "\"1\"")
                .expectBody()
                .returnResult();

        JsonNode body = readBody(result);
        assertEquals(ENVIRONMENT_ID.toString(), body.path("id").asText());
        assertEquals("Canary", body.path("name").asText());
        assertEquals("Canary testing", body.path("description").asText());
        assertEquals(CREATED_AT.toString(), body.path("createdAt").asText());
        assertEquals(CREATED_AT.toString(), body.path("updatedAt").asText());
        assertFalse(body.has("version"));

        ArgumentCaptor<EnvironmentRequest> captor = ArgumentCaptor.forClass(EnvironmentRequest.class);
        verify(environmentService).create(captor.capture());
        assertEquals(new EnvironmentRequest("Canary", "Canary testing"), captor.getValue());
    }

    @Test
    void missingOrEmptyNameReturns400RequiredFieldErrorAndNeverCreates() {
        JsonNode emptyName = assertProblem(postJson("{\"name\":\"\"}"), 400, COLLECTION_PATH);
        assertErrorEntry(emptyName, "name", "REQUIRED");

        JsonNode missingName = assertProblem(postJson("{}"), 400, COLLECTION_PATH);
        assertErrorEntry(missingName, "name", "REQUIRED");

        verifyNoInteractions(environmentService);
    }

    @Test
    void whitespaceOnlyNameReturns400NameFieldError() {
        JsonNode body = assertProblem(postJson("{\"name\":\"   \"}"), 400, COLLECTION_PATH);

        assertErrorEntry(body, "name", "REQUIRED");
        verifyNoInteractions(environmentService);
    }

    @Test
    void thirtySevenCharacterNameReturns400InvalidLengthFieldError() {
        String bodyText = "{\"name\":\"" + "N".repeat(37) + "\"}";

        JsonNode body = assertProblem(postJson(bodyText), 400, COLLECTION_PATH);

        assertErrorEntry(body, "name", "INVALID_LENGTH");
        verifyNoInteractions(environmentService);
    }

    @Test
    void fiveHundredOneCharacterDescriptionReturns400MaxLengthFieldError() {
        String bodyText = "{\"name\":\"QA\",\"description\":\"" + "D".repeat(501) + "\"}";

        JsonNode body = assertProblem(postJson(bodyText), 400, COLLECTION_PATH);

        assertErrorEntry(body, "description", "MAX_LENGTH");
        verifyNoInteractions(environmentService);
    }

    @Test
    void createAndUpdateValidationFailuresReturn400WithFieldErrorEntries() {
        String longDescription = "D".repeat(501);
        String createBodyText = "{\"description\":\"" + longDescription + "\"}";

        JsonNode createBody = assertProblem(postJson(createBodyText), 400, COLLECTION_PATH);
        assertAllErrorsWellFormed(createBody);
        assertErrorEntry(createBody, "name", "REQUIRED");
        assertErrorEntry(createBody, "description", "MAX_LENGTH");

        String updatePath = COLLECTION_PATH + "/" + ENVIRONMENT_ID;
        String updateBodyText = "{\"name\":\"\",\"description\":\"" + longDescription + "\"}";
        EntityExchangeResult<byte[]> updateResult = client.put()
                .uri(updatePath)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(updateBodyText)
                .exchange()
                .expectStatus().isBadRequest()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .returnResult();
        JsonNode updateBody = assertProblem(updateResult, 400, updatePath);
        assertAllErrorsWellFormed(updateBody);
        assertErrorEntry(updateBody, "name", "REQUIRED");
        assertErrorEntry(updateBody, "description", "MAX_LENGTH");

        verifyNoInteractions(environmentService);
    }

    @Test
    void syntacticallyInvalidJsonReturns400ProblemDetailsWithoutFieldErrors() {
        EntityExchangeResult<byte[]> result = client.post()
                .uri(COLLECTION_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"QA\",")
                .exchange()
                .expectStatus().isBadRequest()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .returnResult();

        JsonNode body = assertProblem(result, 400, COLLECTION_PATH);
        assertEquals(0, body.path("errors").size());
        verifyNoInteractions(environmentService);
    }

    @Test
    void unsupportedContentTypeTextPlainReturns400ProblemDetails() {
        EntityExchangeResult<byte[]> result = client.post()
                .uri(COLLECTION_PATH)
                .contentType(MediaType.TEXT_PLAIN)
                .bodyValue("name=QA")
                .exchange()
                .expectStatus().isBadRequest()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .returnResult();

        assertProblem(result, 400, COLLECTION_PATH);
        verifyNoInteractions(environmentService);
    }

    @Test
    void nonUuidPathSegmentReturns400ProblemDetailsWithInvalidUuidError() {
        String path = COLLECTION_PATH + "/not-a-uuid";

        EntityExchangeResult<byte[]> result = client.get()
                .uri(path)
                .exchange()
                .expectStatus().isBadRequest()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .returnResult();

        JsonNode body = assertProblem(result, 400, path);
        assertErrorEntry(body, "environmentId", "INVALID_UUID");
        verifyNoInteractions(environmentService);
    }

    @Test
    void unknownJsonPropertyColorReturns400UnknownPropertyFieldError() {
        EntityExchangeResult<byte[]> result = client.post()
                .uri(COLLECTION_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"QA\",\"color\":\"blue\"}")
                .exchange()
                .expectStatus().isBadRequest()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .returnResult();

        JsonNode body = assertProblem(result, 400, COLLECTION_PATH);
        assertErrorEntry(body, "color", "UNKNOWN_PROPERTY");
        verifyNoInteractions(environmentService);
    }

    @Test
    void unreadableFieldTypeReturns400InvalidFormatFieldError() {
        EntityExchangeResult<byte[]> result = client.post()
                .uri(COLLECTION_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":123}")
                .exchange()
                .expectStatus().isBadRequest()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .returnResult();

        JsonNode body = assertProblem(result, 400, COLLECTION_PATH);
        assertErrorEntry(body, "name", "INVALID_FORMAT");
        verifyNoInteractions(environmentService);
    }

    @Test
    void exhaustedConcurrentUpdateReturns409ProblemDetails() {
        when(environmentService.update(any(), any(), any())).thenReturn(Mono.error(
                new ConcurrentEnvironmentUpdateException(ENVIRONMENT_ID, new IllegalStateException())));
        String path = COLLECTION_PATH + "/" + ENVIRONMENT_ID;

        EntityExchangeResult<byte[]> result = client.put()
                .uri(path)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"QA\"}")
                .exchange()
                .expectStatus().isEqualTo(409)
                .expectBody()
                .returnResult();

        assertProblem(result, 409, path);
    }

    @Test
    void unsupportedMethodKeeps405StatusAndAllowHeader() {
        EntityExchangeResult<byte[]> result = client.patch()
                .uri(COLLECTION_PATH)
                .exchange()
                .expectStatus().isEqualTo(405)
                .expectHeader().exists(HttpHeaders.ALLOW)
                .expectBody()
                .returnResult();

        assertProblem(result, 405, COLLECTION_PATH);
        verifyNoInteractions(environmentService);
    }

    @Test
    void notFoundProblemDetailsIncludeInstanceAndNoStackTraceOrClassNames() {
        UUID unknownId = UUID.randomUUID();
        when(environmentService.get(unknownId))
                .thenReturn(Mono.error(new EnvironmentNotFoundException(unknownId)));
        String path = COLLECTION_PATH + "/" + unknownId;

        EntityExchangeResult<byte[]> result = client.get()
                .uri(path)
                .exchange()
                .expectStatus().isNotFound()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .returnResult();

        JsonNode body = assertProblem(result, 404, path);
        String detail = body.path("detail").asText();
        assertFalse(detail.contains("EnvironmentNotFoundException"));
        assertFalse(detail.contains("io.featurix"));
        assertFalse(body.has("stackTrace"));
        assertFalse(body.has("trace"));

        String rawBody = new String(result.getResponseBody(), StandardCharsets.UTF_8);
        assertFalse(rawBody.contains("stackTrace"));
        assertFalse(rawBody.contains("\"trace\""));
        assertFalse(rawBody.contains("EnvironmentNotFoundException"));
        assertFalse(rawBody.contains("io.featurix"));
        verify(environmentService).get(unknownId);
    }

    private EntityExchangeResult<byte[]> postJson(String bodyText) {
        return client.post()
                .uri(COLLECTION_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(bodyText)
                .exchange()
                .expectStatus().isBadRequest()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .returnResult();
    }

    private JsonNode assertProblem(EntityExchangeResult<byte[]> result, int status, String instance) {
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, result.getResponseHeaders().getContentType());
        JsonNode body = readBody(result);
        assertEquals(status, body.path("status").asInt());
        assertFalse(body.path("title").asText().isBlank());
        assertFalse(body.path("detail").asText().isBlank());
        assertEquals(instance, body.path("instance").asText());
        return body;
    }

    private JsonNode readBody(EntityExchangeResult<byte[]> result) {
        byte[] body = result.getResponseBody();
        assertNotNull(body, "Response body should not be null");
        return jsonMapper.readTree(body);
    }

    private static void assertErrorEntry(JsonNode problem, String field, String code) {
        JsonNode errors = problem.path("errors");
        assertTrue(errors.isArray(), "errors must be an array");
        for (JsonNode error : errors) {
            if (field.equals(error.path("field").asText()) && code.equals(error.path("code").asText())) {
                assertFalse(error.path("message").asText().isBlank());
                return;
            }
        }
        assertTrue(false, "Expected field error " + field + "/" + code + " in " + errors);
    }

    private static void assertAllErrorsWellFormed(JsonNode problem) {
        JsonNode errors = problem.path("errors");
        assertTrue(errors.isArray(), "errors must be an array");
        assertTrue(errors.size() > 0, "errors must not be empty");
        for (JsonNode error : errors) {
            assertFalse(error.path("field").asText().isBlank());
            assertFalse(error.path("code").asText().isBlank());
            assertFalse(error.path("message").asText().isBlank());
        }
    }
}
