package io.featurix.workspace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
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
import io.featurix.core.workspace.WorkspaceRules;
import io.featurix.exception.ApiExceptionHandler;
import io.featurix.featureflag.repository.FeatureFlagWorkspaceForeignKey;
import io.featurix.featureflag.service.FeatureFlagService;
import io.featurix.workflow.repository.WorkflowRepository;
import io.featurix.workspace.entity.WorkspaceEntity;
import io.featurix.workspace.repository.WorkspaceDefaultWorkflowForeignKey;
import io.featurix.workspace.repository.WorkspaceRepository;
import io.featurix.workspace.service.WorkspaceService;
import io.r2dbc.spi.R2dbcDataIntegrityViolationException;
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
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Slice test for the workspace delete refusal caused by feature flags. A workspace that a flag owns or is shared into
 * is refused with the names of those flags; a refusal that finds no flag repeats the delete, and when every attempt
 * finds no flag the result is a concurrent-update conflict that names nothing. The retry tests use stubs to show the
 * mechanism; the real race is not reproduced here. Any other foreign key failure keeps the existing behaviour.
 */
@ExtendWith(MockitoExtension.class)
class WorkspaceDeleteFeatureFlagTest {

    private static final Instant NOW = Instant.parse("2026-12-28T12:00:00Z");
    private static final String COLLECTION_PATH = "/api/v1/workspaces/";
    private static final UUID WORKSPACE_ID = UUID.fromString("cccccccc-cccc-cccc-cccc-cccccccccccc");
    private static final UUID WORKFLOW_ID = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final UUID UNKNOWN_WORKSPACE_ID = UUID.fromString("99999999-9999-9999-9999-999999999999");
    private static final String WORKSPACE_PATH = COLLECTION_PATH + WORKSPACE_ID;
    private static final String UNKNOWN_PATH = COLLECTION_PATH + UNKNOWN_WORKSPACE_ID;
    private static final String GLOBAL_PATH = COLLECTION_PATH + WorkspaceRules.GLOBAL_ID;
    private static final String IN_USE_TYPE = "https://featurix.io/problems/workspace-in-use";

    @Mock
    private WorkspaceRepository workspaceRepository;

    @Mock
    private WorkflowRepository workflowRepository;

    @Mock
    private FeatureFlagService featureFlagService;

    private JsonMapper jsonMapper;
    private WebTestClient client;

    @BeforeEach
    void setUp() {
        // The transaction boundary passes its work straight through: atomicity is proven in integration tests.
        TransactionalOperator transactionalOperator = Mockito.mock(TransactionalOperator.class,
                invocation -> invocation.getArgument(0));
        WorkspaceService service = new WorkspaceService(workspaceRepository, workflowRepository,
                transactionalOperator, Clock.fixed(NOW, ZoneOffset.UTC), featureFlagService);
        jsonMapper = WebJsonConfiguration.createJsonMapper();
        client = WebTestClient
                .bindToController(new WorkspaceController(service, new WorkspaceMapperImpl()))
                .controllerAdvice(new ApiExceptionHandler())
                .httpMessageCodecs(configurer -> WebJsonConfiguration.configureCodecs(configurer, jsonMapper))
                .build();
    }

    @Test
    @org.junit.jupiter.api.DisplayName("malformed If-Match on an unknown workspace is 412 [WST-WSP-13]")
    void malformedIfMatchOnUnknownWorkspaceIsReported412BeforeAnyLookup() {
        client.delete()
                .uri(UNKNOWN_PATH)
                .headers(headers -> headers.setIfMatch("abc"))
                .exchange()
                .expectStatus().isEqualTo(412);

        verifyNoInteractions(workspaceRepository, featureFlagService);
    }

    @Test
    @org.junit.jupiter.api.DisplayName("delete of a workspace with no flag is 204 [WST-WSP-14]")
    void deleteOfWorkspaceWithNoFeatureFlagReturns204AndNeverAsksForNames() {
        when(workspaceRepository.removeById(WORKSPACE_ID)).thenReturn(Mono.just(1L));

        client.delete()
                .uri(WORKSPACE_PATH)
                .exchange()
                .expectStatus().isNoContent();

        verifyNoInteractions(featureFlagService);
    }

    @Test
    @org.junit.jupiter.api.DisplayName("unknown workspace before stale tag [WST-WSP-16]")
    void staleIfMatchOnUnknownWorkspaceReturns404NotPreconditionFailed() {
        when(workspaceRepository.deleteByIdAndVersion(UNKNOWN_WORKSPACE_ID, 1L)).thenReturn(Mono.just(0L));
        when(workspaceRepository.existsById(UNKNOWN_WORKSPACE_ID)).thenReturn(Mono.just(false));

        EntityExchangeResult<byte[]> result = client.delete()
                .uri(UNKNOWN_PATH)
                .headers(headers -> headers.setIfMatch("\"1\""))
                .exchange()
                .expectBody()
                .returnResult();

        assertEquals(404, result.getStatus().value());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, result.getResponseHeaders().getContentType());
    }

    @Test
    @org.junit.jupiter.api.DisplayName("delete of an unknown workspace is 404 [WST-WSP-15]")
    void deleteOfUnknownWorkspaceReturns404WithNoRowRemovedAndNoNamesRead() {
        when(workspaceRepository.removeById(UNKNOWN_WORKSPACE_ID)).thenReturn(Mono.just(0L));
        when(workspaceRepository.existsById(UNKNOWN_WORKSPACE_ID)).thenReturn(Mono.just(false));

        EntityExchangeResult<byte[]> result = client.delete()
                .uri(UNKNOWN_PATH)
                .exchange()
                .expectBody()
                .returnResult();

        assertEquals(404, result.getStatus().value());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, result.getResponseHeaders().getContentType());
        verify(workspaceRepository, times(1)).removeById(UNKNOWN_WORKSPACE_ID);
        verifyNoInteractions(featureFlagService);
    }

    @Test
    @org.junit.jupiter.api.DisplayName("stale tag before in-use [WST-WSP-21]")
    void staleIfMatchReturns412WithTheWorkspaceStillPresentAndNoNamesRead() {
        when(workspaceRepository.deleteByIdAndVersion(WORKSPACE_ID, 1L)).thenReturn(Mono.just(0L));
        when(workspaceRepository.existsById(WORKSPACE_ID)).thenReturn(Mono.just(true));

        EntityExchangeResult<byte[]> result = client.delete()
                .uri(WORKSPACE_PATH)
                .headers(headers -> headers.setIfMatch("\"1\""))
                .exchange()
                .expectBody()
                .returnResult();

        assertEquals(412, result.getStatus().value());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, result.getResponseHeaders().getContentType());
        verify(workspaceRepository, times(1)).deleteByIdAndVersion(WORKSPACE_ID, 1L);
        verify(workspaceRepository, times(1)).existsById(WORKSPACE_ID);
        verifyNoInteractions(featureFlagService);
    }

    @Test
    @org.junit.jupiter.api.DisplayName("a workspace that owns a flag is 409 [WST-WSP-17]")
    void deleteOfWorkspaceThatOwnsAFlagReturns409NamingIt() {
        when(workspaceRepository.removeById(WORKSPACE_ID))
                .thenReturn(Mono.error(foreignKeyViolation(FeatureFlagWorkspaceForeignKey.OWNER_CONSTRAINT)));
        when(featureFlagService.namesUsingWorkspace(WORKSPACE_ID)).thenReturn(Mono.just(List.of("PAY-API")));

        EntityExchangeResult<byte[]> result = client.delete()
                .uri(WORKSPACE_PATH)
                .exchange()
                .expectBody()
                .returnResult();

        JsonNode body = read(result);
        assertEquals(409, result.getStatus().value());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, result.getResponseHeaders().getContentType());
        assertEquals(IN_USE_TYPE, body.path("type").asString());
        assertEquals("Workspace in use", body.path("title").asString());
        assertTrue(body.path("detail").asString().contains("PAY-API"), body.path("detail").asString());
        assertEquals(WORKSPACE_PATH, body.path("instance").asString());
        verify(workspaceRepository, times(1)).removeById(WORKSPACE_ID);
    }

    @Test
    @org.junit.jupiter.api.DisplayName("a workspace with a flag shared into it is 409 [WST-WSP-18]")
    void deleteOfWorkspaceSharedAFlagReturns409NamingIt() {
        when(workspaceRepository.removeById(WORKSPACE_ID))
                .thenReturn(Mono.error(foreignKeyViolation(FeatureFlagWorkspaceForeignKey.SHARE_CONSTRAINT)));
        when(featureFlagService.namesUsingWorkspace(WORKSPACE_ID)).thenReturn(Mono.just(List.of("SHARED-TOGGLE")));

        EntityExchangeResult<byte[]> result = client.delete()
                .uri(WORKSPACE_PATH)
                .exchange()
                .expectBody()
                .returnResult();

        JsonNode body = read(result);
        assertEquals(409, result.getStatus().value());
        assertEquals("Workspace in use", body.path("title").asString());
        assertTrue(body.path("detail").asString().contains("SHARED-TOGGLE"), body.path("detail").asString());
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Global is refused before in-use [WST-WSP-22]")
    void globalIsRefusedWithoutADeleteOrANamesQuery() {
        when(workspaceRepository.findById(WorkspaceRules.GLOBAL_ID))
                .thenReturn(Mono.just(new WorkspaceEntity(WorkspaceRules.GLOBAL_ID, WorkspaceRules.GLOBAL_NAME,
                        "Global workspace", WORKFLOW_ID, NOW, NOW, 1L)));

        EntityExchangeResult<byte[]> result = client.delete()
                .uri(GLOBAL_PATH)
                .exchange()
                .expectBody()
                .returnResult();

        JsonNode body = read(result);
        assertEquals(409, result.getStatus().value());
        assertTrue(body.path("detail").asString().contains("cannot be deleted"), body.path("detail").asString());
        verify(workspaceRepository, never()).removeById(any());
        verify(workspaceRepository, never()).deleteByIdAndVersion(any(), anyLong());
        verifyNoInteractions(featureFlagService);
    }

    @Test
    void retriesAreRepeatedWhenTheBlockerWasRemovedBeforeTheNamesRead() {
        AtomicInteger attempts = new AtomicInteger();
        when(workspaceRepository.removeById(WORKSPACE_ID)).thenAnswer(invocation ->
                Mono.<Long>defer(() -> attempts.incrementAndGet() == 1
                        ? Mono.<Long>error(foreignKeyViolation(FeatureFlagWorkspaceForeignKey.OWNER_CONSTRAINT))
                        : Mono.just(1L)));
        when(featureFlagService.namesUsingWorkspace(WORKSPACE_ID)).thenReturn(Mono.just(List.of()));

        client.delete()
                .uri(WORKSPACE_PATH)
                .exchange()
                .expectStatus().isNoContent();

        assertEquals(2, attempts.get());
        verify(featureFlagService, times(1)).namesUsingWorkspace(WORKSPACE_ID);
    }

    @Test
    @org.junit.jupiter.api.DisplayName("retries exhausted [WST-WSP-23]")
    void exhaustedRetriesReturn409ConcurrentUpdateNamingNoFlag() {
        AtomicInteger attempts = new AtomicInteger();
        when(workspaceRepository.removeById(WORKSPACE_ID)).thenAnswer(invocation ->
                Mono.<Long>defer(() -> {
                    attempts.incrementAndGet();
                    return Mono.error(foreignKeyViolation(FeatureFlagWorkspaceForeignKey.OWNER_CONSTRAINT));
                }));
        when(featureFlagService.namesUsingWorkspace(WORKSPACE_ID)).thenReturn(Mono.just(List.of()));

        EntityExchangeResult<byte[]> result = client.delete()
                .uri(WORKSPACE_PATH)
                .exchange()
                .expectBody()
                .returnResult();

        JsonNode body = read(result);
        assertEquals(409, result.getStatus().value());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, result.getResponseHeaders().getContentType());
        assertEquals("Concurrent update conflict", body.path("title").asString());
        assertFalse(body.path("detail").asString().contains("PAY-API"), body.path("detail").asString());
        assertEquals(11, attempts.get());
        verify(workspaceRepository, times(11)).removeById(WORKSPACE_ID);
        verify(featureFlagService, times(11)).namesUsingWorkspace(WORKSPACE_ID);
    }

    @Test
    void otherForeignKeyFailureOnWorkspaceDeleteIsNotReportedAsInUse() {
        when(workspaceRepository.removeById(WORKSPACE_ID))
                .thenReturn(Mono.error(foreignKeyViolation(WorkspaceDefaultWorkflowForeignKey.CONSTRAINT)));

        EntityExchangeResult<byte[]> result = client.delete()
                .uri(WORKSPACE_PATH)
                .exchange()
                .expectBody()
                .returnResult();

        assertNotEquals(204, result.getStatus().value());
        byte[] bytes = result.getResponseBody();
        if (bytes != null && bytes.length > 0) {
            assertNotEquals("Workspace in use", jsonMapper.readTree(bytes).path("title").asString());
        }
        verifyNoInteractions(featureFlagService);
    }

    @Test
    @org.junit.jupiter.api.DisplayName("WST-D-23 a violation of the team foreign key is not recognised as a flag in use")
    void teamForeignKeyIsNotAFlagInUse() {
        DataIntegrityViolationException team = foreignKeyViolation("fk_workspace_team_assignments_workspace");
        assertEquals(false, FeatureFlagWorkspaceForeignKey.isViolatedBy(team));
        when(workspaceRepository.removeById(WORKSPACE_ID)).thenReturn(Mono.error(team));

        EntityExchangeResult<byte[]> result = client.delete().uri(WORKSPACE_PATH).exchange().expectBody()
                .returnResult();

        assertNotEquals(204, result.getStatus().value());
        assertNotEquals(409, result.getStatus().value());
        verify(workspaceRepository, times(1)).removeById(WORKSPACE_ID);
        verifyNoInteractions(featureFlagService);
    }

    private static DataIntegrityViolationException foreignKeyViolation(String constraint) {
        String message = "update or delete on table \"workspaces\" violates foreign key constraint \""
                + constraint + "\"";
        return new DataIntegrityViolationException("foreign key",
                new R2dbcDataIntegrityViolationException(message, "23503"));
    }

    private JsonNode read(EntityExchangeResult<byte[]> result) {
        return jsonMapper.readTree(result.getResponseBody());
    }
}
