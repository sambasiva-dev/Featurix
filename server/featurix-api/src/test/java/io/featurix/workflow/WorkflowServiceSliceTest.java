package io.featurix.workflow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import io.featurix.config.WebJsonConfiguration;
import io.featurix.environment.entity.EnvironmentEntity;
import io.featurix.environment.repository.EnvironmentRepository;
import io.featurix.exception.ApiExceptionHandler;
import io.featurix.workflow.entity.WorkflowEntity;
import io.featurix.workflow.repository.WorkflowRepository;
import io.featurix.workflow.repository.WorkflowStepWriter;
import io.featurix.workflow.service.WorkflowService;
import io.featurix.workspace.service.WorkspaceService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Slice tests for the workflow HTTP path: the real controller, Bean Validation, exception handler, JSON codecs, service
 * and mapper, with repositories and the transaction boundary replaced by mocks.
 */
@ExtendWith(MockitoExtension.class)
class WorkflowServiceSliceTest {

    private static final Instant NOW = Instant.parse("2026-12-26T12:00:00Z");
    private static final String COLLECTION_PATH = "/api/v1/workflows";
    private static final UUID WORKFLOW_ID = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final UUID UNKNOWN_WORKFLOW_ID = UUID.fromString("99999999-9999-9999-9999-999999999999");
    private static final UUID DEV_ID = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000001");
    private static final UUID STAGE_ID = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000002");
    private static final UUID UNKNOWN_ENV_ID = UUID.fromString("cccccccc-0000-0000-0000-000000000003");
    private static final String VALID_BODY = "{\"name\":\"Release path\",\"description\":\"Main release route\","
            + "\"environmentIds\":[\"" + DEV_ID + "\",\"" + STAGE_ID + "\"]}";

    @Mock
    private WorkflowRepository workflowRepository;

    @Mock
    private EnvironmentRepository environmentRepository;

    @Mock
    private WorkflowStepWriter workflowStepWriter;

    @Mock
    private WorkspaceService workspaceService;

    private TransactionalOperator transactionalOperator;
    private JsonMapper jsonMapper;
    private LocalValidatorFactoryBean validator;
    private WebTestClient client;

    @BeforeEach
    void setUp() {
        // The transaction boundary passes its work straight through: atomicity is proven in integration tests.
        transactionalOperator = Mockito.mock(TransactionalOperator.class, invocation -> invocation.getArgument(0));
        jsonMapper = WebJsonConfiguration.createJsonMapper();
        validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        WorkflowService service = new WorkflowService(workflowRepository, environmentRepository, workflowStepWriter,
                transactionalOperator, Clock.fixed(NOW, ZoneOffset.UTC), workspaceService);
        client = WebTestClient
                .bindToController(new WorkflowController(service, new WorkflowMapperImpl()))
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
    void exhaustedUpdateRetriesReturn409() {
        WorkflowEntity current = new WorkflowEntity(WORKFLOW_ID, "Release path", "Main release route", NOW, NOW, 1L);
        when(workflowRepository.findById(WORKFLOW_ID)).thenReturn(Mono.just(current));
        when(environmentRepository.lockAllByIdIn(anyCollection())).thenReturn(Flux.just(
                new EnvironmentEntity(DEV_ID, "Dev", null, NOW, NOW, 1L),
                new EnvironmentEntity(STAGE_ID, "Stage", null, NOW, NOW, 1L)));
        AtomicInteger saveSubscriptions = new AtomicInteger();
        when(workflowRepository.save(any(WorkflowEntity.class))).thenAnswer(invocation ->
                Mono.<WorkflowEntity>defer(() -> {
                    saveSubscriptions.incrementAndGet();
                    return Mono.error(new OptimisticLockingFailureException("stale row"));
                }));

        EntityExchangeResult<byte[]> result = client.put()
                .uri(COLLECTION_PATH + "/" + WORKFLOW_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(VALID_BODY)
                .exchange()
                .expectBody()
                .returnResult();

        JsonNode body = read(result);
        assertEquals(409, result.getStatus().value());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, result.getResponseHeaders().getContentType());
        assertEquals("Concurrent update conflict", body.path("title").asString());
        assertEquals(11, saveSubscriptions.get());
        verify(workflowRepository, never()).deleteSteps(any());
        verify(workflowStepWriter, never()).insertAll(any(), any());
        verify(transactionalOperator, Mockito.times(11)).transactional(any(Mono.class));
    }

    @Test
    void malformedIfMatchOnDeleteOfUnknownWorkflowReturns412() {
        lenient().when(workflowRepository.removeById(any())).thenReturn(Mono.just(0L));
        lenient().when(workflowRepository.deleteByIdAndVersion(any(), Mockito.anyLong())).thenReturn(Mono.just(0L));
        lenient().when(workflowRepository.existsById(any(UUID.class))).thenReturn(Mono.just(false));

        for (String malformed : new String[] {"abc", "W/\"1\""}) {
            EntityExchangeResult<byte[]> result = client.delete()
                    .uri(COLLECTION_PATH + "/" + UNKNOWN_WORKFLOW_ID)
                    .headers(headers -> headers.setIfMatch(malformed))
                    .exchange()
                    .expectBody()
                    .returnResult();

            JsonNode body = read(result);
            assertEquals(412, result.getStatus().value());
            assertEquals(MediaType.APPLICATION_PROBLEM_JSON, result.getResponseHeaders().getContentType());
            String detail = body.path("detail").asString();
            assertFalse(detail.toLowerCase().contains("environment"), detail);
            assertFalse(detail.isBlank());
        }
        verifyNoInteractions(workflowRepository, environmentRepository, workspaceService);
    }

    @Test
    void repeatedEnvironmentIsReportedAtTheLaterIndex() {
        when(environmentRepository.lockAllByIdIn(anyCollection())).thenReturn(Flux.just(devRow(), stageRow()));

        EntityExchangeResult<byte[]> result = postIds(DEV_ID.toString(), STAGE_ID.toString(),
                DEV_ID.toString().toUpperCase());

        assertEquals(400, result.getStatus().value());
        assertEquals(List.of("environmentIds[2]:DUPLICATE"), errorPairs(result));
        verifyNoWrites();
    }

    @Test
    void unknownEnvironmentIsReportedAtItsIndex() {
        when(environmentRepository.lockAllByIdIn(anyCollection())).thenReturn(Flux.just(devRow()));

        EntityExchangeResult<byte[]> unknownOnly = postIds(DEV_ID.toString(), UNKNOWN_ENV_ID.toString());
        assertEquals(400, unknownOnly.getStatus().value());
        assertEquals(List.of("environmentIds[1]:UNKNOWN_ENVIRONMENT"), errorPairs(unknownOnly));

        EntityExchangeResult<byte[]> unknownThenRepeat = postIds(DEV_ID.toString(), UNKNOWN_ENV_ID.toString(),
                DEV_ID.toString());
        assertEquals(List.of("environmentIds[1]:UNKNOWN_ENVIRONMENT", "environmentIds[2]:DUPLICATE"),
                errorPairs(unknownThenRepeat));
        verifyNoWrites();
    }

    @Test
    void unknownEnvironmentListedTwiceIsUnknownThenDuplicate() {
        when(environmentRepository.lockAllByIdIn(anyCollection())).thenReturn(Flux.just(devRow()));

        EntityExchangeResult<byte[]> result = postIds(DEV_ID.toString(), UNKNOWN_ENV_ID.toString(),
                UNKNOWN_ENV_ID.toString());

        assertEquals(400, result.getStatus().value());
        assertEquals(List.of("environmentIds[1]:UNKNOWN_ENVIRONMENT", "environmentIds[2]:DUPLICATE"),
                errorPairs(result));
        verifyNoWrites();
    }

    @Test
    void invalidBodyWinsOverUnknownWorkflow() {
        EntityExchangeResult<byte[]> result = put(UNKNOWN_WORKFLOW_ID, bodyFor("Rel1", DEV_ID, STAGE_ID));

        assertEquals(400, result.getStatus().value());
        assertEquals(List.of("name:INVALID_LENGTH"), errorPairs(result));
        verifyNoInteractions(workflowRepository, environmentRepository);
    }

    @Test
    void unknownWorkflowWinsOverStaleTagAndBadEnvironment() {
        when(workflowRepository.findById(UNKNOWN_WORKFLOW_ID)).thenReturn(Mono.empty());

        EntityExchangeResult<byte[]> result = put(UNKNOWN_WORKFLOW_ID,
                bodyFor("Release path", DEV_ID, UNKNOWN_ENV_ID), "\"1\"");

        assertEquals(404, result.getStatus().value());
        verify(environmentRepository, never()).lockAllByIdIn(anyCollection());
    }

    @Test
    void staleTagWinsOverBadEnvironment() {
        WorkflowEntity current = new WorkflowEntity(WORKFLOW_ID, "Release path", "Main release route", NOW, NOW, 2L);
        when(workflowRepository.findById(WORKFLOW_ID)).thenReturn(Mono.just(current));

        EntityExchangeResult<byte[]> result = put(WORKFLOW_ID, bodyFor("Release path", DEV_ID, UNKNOWN_ENV_ID),
                "\"1\"");

        assertEquals(412, result.getStatus().value());
        verify(environmentRepository, never()).lockAllByIdIn(anyCollection());
        verify(workflowRepository, never()).save(any());
    }

    @Test
    void malformedIfMatchOnUpdateOfUnknownWorkflowReturns412() {
        lenient().when(workflowRepository.findById(any(UUID.class))).thenReturn(Mono.empty());

        for (String malformed : new String[] {"abc", "W/\"1\""}) {
            EntityExchangeResult<byte[]> result = put(UNKNOWN_WORKFLOW_ID, VALID_BODY, malformed);
            assertEquals(412, result.getStatus().value());
            assertEquals(MediaType.APPLICATION_PROBLEM_JSON, result.getResponseHeaders().getContentType());
            String detail = read(result).path("detail").asString();
            assertFalse(detail.toLowerCase().contains("environment"), detail);
        }
        EntityExchangeResult<byte[]> invalid = put(UNKNOWN_WORKFLOW_ID, bodyFor("Rel1", DEV_ID, STAGE_ID), "abc");
        assertEquals(List.of("name:INVALID_LENGTH"), errorPairs(invalid));
        verifyNoInteractions(workflowRepository, environmentRepository);
    }

    private EntityExchangeResult<byte[]> put(UUID id, String body, String... ifMatch) {
        return client.put()
                .uri(COLLECTION_PATH + "/" + id)
                .headers(headers -> Arrays.stream(ifMatch).forEach(headers::setIfMatch))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange()
                .expectBody()
                .returnResult();
    }

    /** A valid workflow body with the given name and environment identifiers in order. */
    private static String bodyFor(String name, UUID... environmentIds) {
        String list = Arrays.stream(environmentIds).map(id -> "\"" + id + "\"").collect(Collectors.joining(","));
        return "{\"name\":\"" + name + "\",\"description\":\"Main release route\",\"environmentIds\":[" + list + "]}";
    }

    private static EnvironmentEntity devRow() {
        return new EnvironmentEntity(DEV_ID, "Dev", null, NOW, NOW, 1L);
    }

    private static EnvironmentEntity stageRow() {
        return new EnvironmentEntity(STAGE_ID, "Stage", null, NOW, NOW, 1L);
    }

    private void verifyNoWrites() {
        verify(workflowRepository, never()).save(any());
        verify(workflowRepository, never()).deleteSteps(any());
        verify(workflowStepWriter, never()).insertAll(any(), any());
    }

    private EntityExchangeResult<byte[]> postIds(String... ids) {
        String list = Arrays.stream(ids).map(id -> "\"" + id + "\"").collect(Collectors.joining(","));
        return client.post()
                .uri(COLLECTION_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"Release path\",\"description\":\"Main release route\",\"environmentIds\":["
                        + list + "]}")
                .exchange()
                .expectBody()
                .returnResult();
    }

    /** Each error as {@code field:code}, in response order. */
    private List<String> errorPairs(EntityExchangeResult<byte[]> result) {
        List<String> pairs = new ArrayList<>();
        for (JsonNode error : read(result).path("errors")) {
            pairs.add(error.path("field").asString() + ":" + error.path("code").asString());
        }
        return pairs;
    }

    private JsonNode read(EntityExchangeResult<byte[]> result) {
        byte[] bytes = result.getResponseBody();
        assertTrue(bytes != null && bytes.length > 0, "expected a problem body");
        return jsonMapper.readTree(bytes);
    }
}
