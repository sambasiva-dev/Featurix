package io.featurix.environment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import io.featurix.config.WebJsonConfiguration;
import io.featurix.environment.repository.EnvironmentRepository;
import io.featurix.environment.service.EnvironmentService;
import io.featurix.exception.ApiExceptionHandler;
import io.featurix.workflow.repository.WorkflowStepForeignKey;
import io.featurix.workflow.service.WorkflowService;
import io.r2dbc.spi.R2dbcDataIntegrityViolationException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Slice test for the environment delete: a refusal caused by a workflow step names the workflows, a retry that finds
 * no workflow gives up with a concurrent-update conflict that names nothing, and any other integrity failure is not
 * reported as an in-use refusal at all.
 */
@ExtendWith(MockitoExtension.class)
class EnvironmentDeleteSliceTest {

    private static final Instant NOW = Instant.parse("2026-12-26T12:00:00Z");
    private static final UUID ENVIRONMENT_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final String DELETE_PATH = "/api/v1/environments/" + ENVIRONMENT_ID;

    @Mock
    private EnvironmentRepository environmentRepository;

    @Mock
    private WorkflowService workflowService;

    @Mock
    private io.featurix.featureflag.service.FeatureFlagService featureFlagService;

    private JsonMapper jsonMapper;
    private LocalValidatorFactoryBean validator;
    private WebTestClient client;

    @BeforeEach
    void setUp() {
        jsonMapper = WebJsonConfiguration.createJsonMapper();
        validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        EnvironmentService service = new EnvironmentService(environmentRepository,
                Clock.fixed(NOW, ZoneOffset.UTC), new EnvironmentMapperImpl(), workflowService,
                featureFlagService);
        lenient().when(featureFlagService.namesUsingEnvironment(any())).thenReturn(Mono.just(List.of()));
        client = WebTestClient
                .bindToController(new EnvironmentController(service, new EnvironmentMapperImpl()))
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
    void exhaustedDeleteRetriesReturn409NamingNoWorkflow() {
        AtomicInteger unconditional = new AtomicInteger();
        AtomicInteger conditional = new AtomicInteger();
        lenient().when(environmentRepository.removeById(any())).thenAnswer(invocation ->
                Mono.<Long>defer(() -> {
                    unconditional.incrementAndGet();
                    return Mono.error(workflowStepForeignKeyViolation());
                }));
        lenient().when(environmentRepository.deleteByIdAndVersion(any(), anyLong())).thenAnswer(invocation ->
                Mono.<Long>defer(() -> {
                    conditional.incrementAndGet();
                    return Mono.error(workflowStepForeignKeyViolation());
                }));
        lenient().when(workflowService.namesUsingEnvironment(any())).thenReturn(Mono.just(List.of()));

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
    void otherIntegrityFailureIsNotReportedAsEnvironmentInUse() {
        AtomicInteger lookups = new AtomicInteger();
        lenient().when(environmentRepository.removeById(any())).thenReturn(Mono.error(
                new DataIntegrityViolationException("some other constraint")));
        lenient().when(workflowService.namesUsingEnvironment(any())).thenAnswer(invocation -> {
            lookups.incrementAndGet();
            return Mono.just(List.of());
        });

        EntityExchangeResult<byte[]> result = client.delete()
                .uri(DELETE_PATH)
                .exchange()
                .expectBody()
                .returnResult();

        JsonNode body = read(result);
        assertEquals(500, result.getStatus().value());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, result.getResponseHeaders().getContentType());
        assertEquals("Internal Server Error", body.path("title").asString());
        assertEquals(0, lookups.get(), "no workflow lookup for an unrelated failure");
        verify(workflowService, never()).namesUsingEnvironment(any());
    }

    @Test
    void stalePreconditionOnDeleteNamesTheEnvironmentResource() {
        lenient().when(environmentRepository.deleteByIdAndVersion(any(), anyLong())).thenReturn(Mono.just(0L));
        lenient().when(environmentRepository.existsById(any(UUID.class))).thenReturn(Mono.just(true));

        EntityExchangeResult<byte[]> result = client.delete()
                .uri(DELETE_PATH)
                .headers(headers -> headers.setIfMatch("\"1\""))
                .exchange()
                .expectBody()
                .returnResult();

        JsonNode body = read(result);
        assertEquals(412, result.getStatus().value());
        assertEquals("The If-Match header does not match the current version of the environment.",
                body.path("detail").asString());
    }

    /** The failure the driver raises when the workflow step foreign key refuses the delete. */
    private static DataIntegrityViolationException workflowStepForeignKeyViolation() {
        String message = "update or delete on table \"environments\" violates foreign key constraint \""
                + WorkflowStepForeignKey.CONSTRAINT + "\" on table \"workflow_steps\"";
        return new DataIntegrityViolationException("foreign key",
                new R2dbcDataIntegrityViolationException(message, "23503"));
    }

    private void assertConcurrentConflict(EntityExchangeResult<byte[]> result) {
        JsonNode body = read(result);
        assertEquals(409, result.getStatus().value());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, result.getResponseHeaders().getContentType());
        assertEquals("Concurrent update conflict", body.path("title").asString());
        String detail = body.path("detail").asString();
        assertFalse(detail.contains("used by"), detail);
        assertFalse(detail.isBlank());
    }

    private JsonNode read(EntityExchangeResult<byte[]> result) {
        return jsonMapper.readTree(result.getResponseBody());
    }
}
