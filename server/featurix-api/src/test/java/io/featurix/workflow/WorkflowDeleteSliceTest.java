package io.featurix.workflow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import io.featurix.config.WebJsonConfiguration;
import io.featurix.environment.repository.EnvironmentRepository;
import io.featurix.exception.ApiExceptionHandler;
import io.featurix.workflow.repository.WorkflowRepository;
import io.featurix.workflow.repository.WorkflowStepWriter;
import io.featurix.workflow.service.WorkflowService;
import io.featurix.workspace.repository.WorkspaceDefaultWorkflowForeignKey;
import io.featurix.workspace.service.WorkspaceService;
import io.r2dbc.spi.R2dbcDataIntegrityViolationException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Slice test for the workflow delete: a refusal caused by a workspace names the workspaces, a retry that finds no
 * workspace gives up with a concurrent-update conflict that names nothing, and any other integrity failure is never
 * reported as an in-use refusal.
 */
@ExtendWith(MockitoExtension.class)
class WorkflowDeleteSliceTest {

    private static final Instant NOW = Instant.parse("2026-12-26T12:00:00Z");
    private static final UUID WORKFLOW_ID = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final String DELETE_PATH = "/api/v1/workflows/" + WORKFLOW_ID;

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
    void exhaustedWorkflowDeleteRetriesReturn409NamingNoWorkspace() {
        AtomicInteger unconditional = new AtomicInteger();
        AtomicInteger conditional = new AtomicInteger();
        lenient().when(workflowRepository.removeById(any())).thenAnswer(invocation ->
                Mono.<Long>defer(() -> {
                    unconditional.incrementAndGet();
                    return Mono.error(workspaceForeignKeyViolation());
                }));
        lenient().when(workflowRepository.deleteByIdAndVersion(any(), anyLong())).thenAnswer(invocation ->
                Mono.<Long>defer(() -> {
                    conditional.incrementAndGet();
                    return Mono.error(workspaceForeignKeyViolation());
                }));
        lenient().when(workspaceService.namesUsingWorkflow(any())).thenReturn(Mono.just(List.of()));

        EntityExchangeResult<byte[]> withoutTag = client.delete()
                .uri(DELETE_PATH)
                .exchange()
                .expectBody()
                .returnResult();
        assertConcurrentConflict(withoutTag);
        assertEquals(11, unconditional.get());

        EntityExchangeResult<byte[]> withTag = client.delete()
                .uri(DELETE_PATH)
                .headers(headers -> headers.setIfMatch("\"1\""))
                .exchange()
                .expectBody()
                .returnResult();
        assertConcurrentConflict(withTag);
        assertEquals(11, conditional.get());
    }

    @Test
    void unknownWorkflowIsReportedBeforeTheInUseRefusal() {
        lenient().when(workflowRepository.removeById(any())).thenReturn(Mono.just(0L));
        lenient().when(workflowRepository.existsById(any(UUID.class))).thenReturn(Mono.just(false));

        client.delete()
                .uri(DELETE_PATH)
                .exchange()
                .expectStatus().isNotFound();
        verifyNoInteractions(workspaceService);
    }

    @Test
    void workflowDeleteRepeatsWhenTheBlockingWorkspaceWentAway() {
        AtomicInteger attempts = new AtomicInteger();
        when(workflowRepository.removeById(any())).thenAnswer(invocation ->
                Mono.<Long>defer(() -> attempts.incrementAndGet() == 1
                        ? Mono.<Long>error(workspaceForeignKeyViolation())
                        : Mono.just(1L)));
        when(workspaceService.namesUsingWorkflow(any())).thenReturn(Mono.just(List.of()));

        client.delete()
                .uri(DELETE_PATH)
                .exchange()
                .expectStatus().isNoContent();

        assertEquals(2, attempts.get());
        verify(workspaceService, times(1)).namesUsingWorkflow(WORKFLOW_ID);
    }

    @Test
    void otherIntegrityFailureOnWorkflowDeleteIsNotReportedAsInUse() {
        when(workflowRepository.removeById(any())).thenReturn(Mono.error(unrelatedForeignKeyViolation()));

        EntityExchangeResult<byte[]> result = client.delete()
                .uri(DELETE_PATH)
                .exchange()
                .expectBody()
                .returnResult();

        assertNotEquals(204, result.getStatus().value());
        byte[] bytes = result.getResponseBody();
        if (bytes != null && bytes.length > 0) {
            assertNotEquals("Workflow in use", jsonMapper.readTree(bytes).path("title").asString());
        }
        verifyNoInteractions(workspaceService);
    }

    @Test
    void staleTagOnWorkflowDeleteNamesTheWorkflowResource() {
        lenient().when(workflowRepository.deleteByIdAndVersion(any(), anyLong())).thenReturn(Mono.just(0L));
        lenient().when(workflowRepository.existsById(any(UUID.class))).thenReturn(Mono.just(true));

        EntityExchangeResult<byte[]> result = client.delete()
                .uri(DELETE_PATH)
                .headers(headers -> headers.setIfMatch("\"9\""))
                .exchange()
                .expectBody()
                .returnResult();

        JsonNode body = read(result);
        assertEquals(412, result.getStatus().value());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, result.getResponseHeaders().getContentType());
        String detail = body.path("detail").asString().toLowerCase();
        assertTrue(detail.contains("workflow"), detail);
        assertFalse(detail.contains("workspace"), detail);
        verifyNoInteractions(workspaceService);
    }

    private static DataIntegrityViolationException workspaceForeignKeyViolation() {
        return foreignKeyViolation(WorkspaceDefaultWorkflowForeignKey.CONSTRAINT);
    }

    private static DataIntegrityViolationException unrelatedForeignKeyViolation() {
        return foreignKeyViolation("fk_some_other_table");
    }

    private static DataIntegrityViolationException foreignKeyViolation(String constraint) {
        String message = "update or delete on table \"workflows\" violates foreign key constraint \""
                + constraint + "\"";
        return new DataIntegrityViolationException("foreign key",
                new R2dbcDataIntegrityViolationException(message, "23503"));
    }

    private void assertConcurrentConflict(EntityExchangeResult<byte[]> result) {
        JsonNode body = read(result);
        assertEquals(409, result.getStatus().value());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, result.getResponseHeaders().getContentType());
        assertEquals("Concurrent update conflict", body.path("title").asString());
        String detail = body.path("detail").asString();
        assertFalse(detail.contains("workspace"), detail);
        assertFalse(detail.isBlank());
    }

    private JsonNode read(EntityExchangeResult<byte[]> result) {
        return jsonMapper.readTree(result.getResponseBody());
    }
}
