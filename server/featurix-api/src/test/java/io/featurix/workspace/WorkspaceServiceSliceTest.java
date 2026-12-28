package io.featurix.workspace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import io.featurix.config.WebJsonConfiguration;
import io.featurix.core.workspace.WorkspaceRules;
import io.featurix.exception.ApiExceptionHandler;
import io.featurix.workflow.entity.WorkflowEntity;
import io.featurix.workflow.repository.WorkflowRepository;
import io.featurix.workspace.entity.WorkspaceEntity;
import io.featurix.workspace.entity.WorkspaceRow;
import io.featurix.workspace.repository.WorkspaceRepository;
import io.featurix.featureflag.service.FeatureFlagService;
import io.featurix.workspace.service.WorkspaceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

/**
 * Slice tests for the workspace HTTP path: the real controller, exception handler, JSON codecs, service and mapper,
 * with the repositories and the transaction boundary replaced by mocks.
 */
@ExtendWith(MockitoExtension.class)
class WorkspaceServiceSliceTest {

    private static final Instant NOW = Instant.parse("2026-12-28T12:00:00Z");
    private static final String COLLECTION_PATH = "/api/v1/workspaces";
    private static final UUID WORKSPACE_ID = UUID.fromString("cccccccc-cccc-cccc-cccc-cccccccccccc");
    private static final UUID WORKFLOW_ID = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final UUID UNKNOWN_WORKSPACE_ID = UUID.fromString("99999999-9999-9999-9999-999999999999");
    private static final UUID UNKNOWN_WORKFLOW_ID = UUID.fromString("88888888-8888-8888-8888-888888888888");
    private static final String VALID_BODY = "{\"name\":\"Team alpha\",\"description\":\"Main team\","
            + "\"defaultWorkflowId\":\"" + WORKFLOW_ID + "\"}";

    @Mock
    private WorkspaceRepository workspaceRepository;

    @Mock
    private WorkflowRepository workflowRepository;

    @Mock
    private TransactionalOperator transactionalOperator;

    @Mock
    private FeatureFlagService featureFlagService;

    private WebTestClient client;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        lenient().when(transactionalOperator.transactional(any(Mono.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        WorkspaceService service = new WorkspaceService(workspaceRepository, workflowRepository,
                transactionalOperator, clock, featureFlagService);
        JsonMapper jsonMapper = WebJsonConfiguration.createJsonMapper();
        client = WebTestClient
                .bindToController(new WorkspaceController(service, new WorkspaceMapperImpl()))
                .controllerAdvice(new ApiExceptionHandler())
                .httpMessageCodecs(configurer -> WebJsonConfiguration.configureCodecs(configurer, jsonMapper))
                .build();
    }

    @Test
    void retrieveOfUnknownWorkspaceReturns404() {
        when(workspaceRepository.findJoinedById(UNKNOWN_WORKSPACE_ID)).thenReturn(Mono.empty());

        client.get().uri(COLLECTION_PATH + "/" + UNKNOWN_WORKSPACE_ID)
                .exchange()
                .expectStatus().isNotFound()
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .jsonPath("$.title").isEqualTo("Workspace not found")
                .jsonPath("$.status").isEqualTo(404)
                .jsonPath("$.instance").isEqualTo(COLLECTION_PATH + "/" + UNKNOWN_WORKSPACE_ID);
    }

    @Test
    void retrieveOfKnownWorkspaceReturnsItsDefaultWorkflowName() {
        when(workspaceRepository.findJoinedById(WORKSPACE_ID)).thenReturn(Mono.just(
                new WorkspaceRow(WORKSPACE_ID, "Team alpha", "Main team", WORKFLOW_ID, 1L, NOW, NOW,
                        "Release path")));

        client.get().uri(COLLECTION_PATH + "/" + WORKSPACE_ID)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("ETag", "\"1\"")
                .expectBody()
                .jsonPath("$.defaultWorkflow.name").isEqualTo("Release path")
                .jsonPath("$.version").doesNotExist();
    }

    @Test
    void unknownDefaultWorkflowIsReportedAsUnknownWorkflow() {
        when(workflowRepository.lockById(WORKFLOW_ID)).thenReturn(Mono.empty());

        client.post().uri(COLLECTION_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(VALID_BODY)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.errors[0].field").isEqualTo("defaultWorkflowId")
                .jsonPath("$.errors[0].code").isEqualTo("UNKNOWN_WORKFLOW");
        verify(workspaceRepository, never()).save(any(WorkspaceEntity.class));
    }

    @Test
    void unknownWorkflowIsReportedBeforeAReservedNameOnCreate() {
        when(workflowRepository.lockById(UNKNOWN_WORKFLOW_ID)).thenReturn(Mono.empty());

        client.post().uri(COLLECTION_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"Global\",\"description\":\"Main team\",\"defaultWorkflowId\":\""
                        + UNKNOWN_WORKFLOW_ID + "\"}")
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.errors[0].code").isEqualTo("UNKNOWN_WORKFLOW");
        verify(workspaceRepository, never()).save(any(WorkspaceEntity.class));
    }

    @Test
    void reservedNameOnCreateIsReportedAsReserved() {
        when(workflowRepository.lockById(WORKFLOW_ID)).thenReturn(Mono.just(
                new WorkflowEntity(WORKFLOW_ID, "Release path", "Main route", NOW, NOW, 1L)));

        client.post().uri(COLLECTION_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"Global\",\"description\":\"Main team\",\"defaultWorkflowId\":\""
                        + WORKFLOW_ID + "\"}")
                .exchange()
                .expectStatus().isEqualTo(409)
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .jsonPath("$.title").isEqualTo("Reserved workspace name")
                .jsonPath("$.detail").isEqualTo("The name Global is reserved.");
        verify(workspaceRepository, never()).save(any(WorkspaceEntity.class));
    }

    @Test
    void createGlobalInOtherLetterCaseReturns409AndStoresNothing() {
        when(workflowRepository.lockById(WORKFLOW_ID)).thenReturn(Mono.just(
                new WorkflowEntity(WORKFLOW_ID, "Release path", "Main route", NOW, NOW, 1L)));

        client.post().uri(COLLECTION_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"gLoBaL\",\"description\":\"Main team\",\"defaultWorkflowId\":\""
                        + WORKFLOW_ID + "\"}")
                .exchange()
                .expectStatus().isEqualTo(409)
                .expectBody()
                .jsonPath("$.title").isEqualTo("Reserved workspace name");
        verify(workspaceRepository, never()).save(any(WorkspaceEntity.class));
    }

    @Test
    void updateOfUnknownWorkspaceReturns404() {
        when(workspaceRepository.findById(UNKNOWN_WORKSPACE_ID)).thenReturn(Mono.empty());

        client.put().uri(COLLECTION_PATH + "/" + UNKNOWN_WORKSPACE_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(VALID_BODY)
                .exchange()
                .expectStatus().isNotFound()
                .expectBody()
                .jsonPath("$.title").isEqualTo("Workspace not found");
    }

    @Test
    void unknownWorkspaceIsReportedBeforeStaleTagAndBadWorkflow() {
        when(workspaceRepository.findById(UNKNOWN_WORKSPACE_ID)).thenReturn(Mono.empty());

        client.put().uri(COLLECTION_PATH + "/" + UNKNOWN_WORKSPACE_ID)
                .header("If-Match", "\"1\"")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"Team alpha\",\"description\":\"Main team\",\"defaultWorkflowId\":\""
                        + UNKNOWN_WORKFLOW_ID + "\"}")
                .exchange()
                .expectStatus().isNotFound();
        verify(workflowRepository, never()).lockById(any());
    }

    @Test
    void staleTagIsReportedBeforeABadWorkflow() {
        when(workspaceRepository.findById(WORKSPACE_ID)).thenReturn(Mono.just(new WorkspaceEntity(WORKSPACE_ID,
                "Team alpha", "Main team", WORKFLOW_ID, NOW, NOW, 2L)));

        client.put().uri(COLLECTION_PATH + "/" + WORKSPACE_ID)
                .header("If-Match", "\"1\"")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"Team alpha\",\"description\":\"Main team\",\"defaultWorkflowId\":\""
                        + UNKNOWN_WORKFLOW_ID + "\"}")
                .exchange()
                .expectStatus().isEqualTo(412)
                .expectBody()
                .jsonPath("$.title").isEqualTo("Precondition failed");
        verify(workflowRepository, never()).lockById(any());
    }

    @Test
    void malformedIfMatchOnUpdateOfUnknownWorkspaceReturns412() {
        client.put().uri(COLLECTION_PATH + "/" + UNKNOWN_WORKSPACE_ID)
                .header("If-Match", "1")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(VALID_BODY)
                .exchange()
                .expectStatus().isEqualTo(412);
        verify(workspaceRepository, never()).findById(any(UUID.class));
    }

    @Test
    void exhaustedUpdateRetriesReturn409() {
        when(workspaceRepository.findById(WORKSPACE_ID)).thenReturn(Mono.just(new WorkspaceEntity(WORKSPACE_ID,
                "Team alpha", "Main team", WORKFLOW_ID, NOW, NOW, 1L)));
        when(workflowRepository.lockById(WORKFLOW_ID)).thenReturn(Mono.just(
                new WorkflowEntity(WORKFLOW_ID, "Release path", "Main route", NOW, NOW, 1L)));
        doReturn(Mono.error(new OptimisticLockingFailureException("lost race")))
                .when(workspaceRepository).save(any(WorkspaceEntity.class));

        client.put().uri(COLLECTION_PATH + "/" + WORKSPACE_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(VALID_BODY)
                .exchange()
                .expectStatus().isEqualTo(409)
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .jsonPath("$.title").isEqualTo("Concurrent update conflict")
                .jsonPath("$.detail").value(detail -> org.junit.jupiter.api.Assertions.assertFalse(
                        String.valueOf(detail).contains(WORKSPACE_ID.toString())));
        verify(workspaceRepository, times(11)).save(any(WorkspaceEntity.class));
        verify(transactionalOperator, times(11)).transactional(any(Mono.class));
    }

    @Test
    void malformedIfMatchOnDeleteOfUnknownWorkspaceReturns412() {
        client.delete().uri(COLLECTION_PATH + "/" + UNKNOWN_WORKSPACE_ID)
                .header("If-Match", "1")
                .exchange()
                .expectStatus().isEqualTo(412);
        verifyNoInteractions(workspaceRepository);
    }

    @Test
    void deleteOfUnknownWorkspaceReturns404() {
        when(workspaceRepository.removeById(UNKNOWN_WORKSPACE_ID)).thenReturn(Mono.just(0L));
        when(workspaceRepository.existsById(UNKNOWN_WORKSPACE_ID)).thenReturn(Mono.just(false));

        client.delete().uri(COLLECTION_PATH + "/" + UNKNOWN_WORKSPACE_ID)
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void unknownWorkspaceIsReportedBeforeAStaleTagOnDelete() {
        when(workspaceRepository.deleteByIdAndVersion(UNKNOWN_WORKSPACE_ID, 9L)).thenReturn(Mono.just(0L));
        when(workspaceRepository.existsById(UNKNOWN_WORKSPACE_ID)).thenReturn(Mono.just(false));

        client.delete().uri(COLLECTION_PATH + "/" + UNKNOWN_WORKSPACE_ID)
                .header("If-Match", "\"9\"")
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void renamingGlobalIsRefused() {
        stubGlobalAndStandardWorkflow();

        client.put().uri(COLLECTION_PATH + "/" + WorkspaceRules.GLOBAL_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body("Renamed team", "Shared", WORKFLOW_ID))
                .exchange()
                .expectStatus().isEqualTo(409)
                .expectBody()
                .jsonPath("$.title").isEqualTo("Workspace name locked");
        verify(workspaceRepository, never()).save(any(WorkspaceEntity.class));
    }

    @Test
    void changingOnlyTheCaseOfGlobalsNameIsRefused() {
        stubGlobalAndStandardWorkflow();

        client.put().uri(COLLECTION_PATH + "/" + WorkspaceRules.GLOBAL_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body("GLOBAL", "Shared", WORKFLOW_ID))
                .exchange()
                .expectStatus().isEqualTo(409)
                .expectBody()
                .jsonPath("$.title").isEqualTo("Workspace name locked");
        verify(workspaceRepository, never()).save(any(WorkspaceEntity.class));
    }

    @Test
    void renamingAnotherWorkspaceToGlobalIsRefused() {
        when(workspaceRepository.findById(WORKSPACE_ID)).thenReturn(Mono.just(new WorkspaceEntity(WORKSPACE_ID,
                "Team alpha", "Main team", WORKFLOW_ID, NOW, NOW, 1L)));
        when(workflowRepository.lockById(WORKFLOW_ID)).thenReturn(Mono.just(
                new WorkflowEntity(WORKFLOW_ID, "Release path", "Main route", NOW, NOW, 1L)));

        client.put().uri(COLLECTION_PATH + "/" + WORKSPACE_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body("global", "Main team", WORKFLOW_ID))
                .exchange()
                .expectStatus().isEqualTo(409)
                .expectBody()
                .jsonPath("$.title").isEqualTo("Reserved workspace name");
        verify(workspaceRepository, never()).save(any(WorkspaceEntity.class));
    }

    @Test
    void staleIfMatchOnDeleteOfGlobalReturns412() {
        when(workspaceRepository.findById(WorkspaceRules.GLOBAL_ID)).thenReturn(Mono.just(
                new WorkspaceEntity(WorkspaceRules.GLOBAL_ID, "Global", "Shared", WORKFLOW_ID, NOW, NOW, 1L)));

        client.delete().uri(COLLECTION_PATH + "/" + WorkspaceRules.GLOBAL_ID)
                .header("If-Match", "\"9\"")
                .exchange()
                .expectStatus().isEqualTo(412);
        verify(workspaceRepository, never()).removeById(any(UUID.class));
        verify(workspaceRepository, never()).deleteByIdAndVersion(any(UUID.class), anyLong());
    }

    @Test
    void badWorkflowIsReportedBeforeALockedGlobalName() {
        when(workspaceRepository.findById(WorkspaceRules.GLOBAL_ID)).thenReturn(Mono.just(
                new WorkspaceEntity(WorkspaceRules.GLOBAL_ID, "Global", "Shared", WORKFLOW_ID, NOW, NOW, 1L)));
        when(workflowRepository.lockById(UNKNOWN_WORKFLOW_ID)).thenReturn(Mono.empty());

        client.put().uri(COLLECTION_PATH + "/" + WorkspaceRules.GLOBAL_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body("Renamed team", "Shared", UNKNOWN_WORKFLOW_ID))
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.errors[0].code").isEqualTo("UNKNOWN_WORKFLOW");
        verify(workspaceRepository, never()).save(any(WorkspaceEntity.class));
    }

    @Test
    void lockedGlobalNameIsReportedBeforeADuplicateName() {
        stubGlobalAndStandardWorkflow();

        client.put().uri(COLLECTION_PATH + "/" + WorkspaceRules.GLOBAL_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body("Team alpha", "Shared", WORKFLOW_ID))
                .exchange()
                .expectStatus().isEqualTo(409)
                .expectBody()
                .jsonPath("$.title").isEqualTo("Workspace name locked");
        verify(workspaceRepository, never()).save(any(WorkspaceEntity.class));
    }

    @Test
    void deleteOfGlobalNeverIssuesADeleteStatement() {
        when(workspaceRepository.findById(WorkspaceRules.GLOBAL_ID)).thenReturn(Mono.just(
                new WorkspaceEntity(WorkspaceRules.GLOBAL_ID, "Global", "Shared", WORKFLOW_ID, NOW, NOW, 1L)));

        client.delete().uri(COLLECTION_PATH + "/" + WorkspaceRules.GLOBAL_ID)
                .exchange()
                .expectStatus().isEqualTo(409)
                .expectBody()
                .jsonPath("$.title").isEqualTo("Global workspace undeletable");
        verify(workspaceRepository, never()).removeById(any(UUID.class));
        verify(workspaceRepository, never()).deleteByIdAndVersion(any(UUID.class), anyLong());
    }

    private void stubGlobalAndStandardWorkflow() {
        when(workspaceRepository.findById(WorkspaceRules.GLOBAL_ID)).thenReturn(Mono.just(
                new WorkspaceEntity(WorkspaceRules.GLOBAL_ID, "Global", "Shared", WORKFLOW_ID, NOW, NOW, 1L)));
        when(workflowRepository.lockById(WORKFLOW_ID)).thenReturn(Mono.just(
                new WorkflowEntity(WORKFLOW_ID, "Release path", "Main route", NOW, NOW, 1L)));
    }

    private static String body(String name, String description, UUID workflow) {
        return "{\"name\":\"" + name + "\",\"description\":\"" + description + "\",\"defaultWorkflowId\":\""
                + workflow + "\"}";
    }
}
