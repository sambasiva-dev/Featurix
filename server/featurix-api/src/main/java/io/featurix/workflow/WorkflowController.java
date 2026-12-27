package io.featurix.workflow;

import java.net.URI;
import java.util.UUID;

import io.featurix.workflow.model.WorkflowRequest;
import io.featurix.workflow.model.WorkflowResponse;
import io.featurix.workflow.service.WorkflowService;
import jakarta.validation.Valid;
import org.jspecify.annotations.Nullable;
import io.featurix.http.ETag;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * HTTP endpoints for workflows under {@code /api/v1/workflows}. Controllers only translate HTTP to service calls.
 */
@RestController
@RequestMapping("/api/v1/workflows")
public class WorkflowController {

    private static final String RESOURCE_PATH = "/api/v1/workflows/";

    private final WorkflowService workflowService;
    private final WorkflowMapper workflowMapper;

    /**
     * Creates the controller.
     *
     * @param workflowService workflow use-case service
     * @param workflowMapper response mapper
     */
    public WorkflowController(WorkflowService workflowService, WorkflowMapper workflowMapper) {
        this.workflowService = workflowService;
        this.workflowMapper = workflowMapper;
    }

    /**
     * Lists all workflows ordered by name.
     *
     * @return workflow responses
     */
    @GetMapping
    public Flux<WorkflowResponse> list() {
        return workflowService.list().map(workflowMapper::toResponse);
    }

    /**
     * Creates a workflow.
     *
     * @param request validated create request
     * @return 201 response with location and ETag headers
     */
    @PostMapping
    public Mono<ResponseEntity<WorkflowResponse>> create(@Valid @RequestBody WorkflowRequest request) {
        return workflowService.create(request)
                .map(created -> ResponseEntity.created(URI.create(RESOURCE_PATH + created.id()))
                        .header(HttpHeaders.ETAG, ETag.of(created.version()))
                        .body(workflowMapper.toResponse(created)));
    }

    /**
     * Retrieves one workflow.
     *
     * @param workflowId workflow identifier
     * @return 200 response with ETag header
     */
    @GetMapping("/{workflowId}")
    public Mono<ResponseEntity<WorkflowResponse>> get(@PathVariable UUID workflowId) {
        return workflowService.get(workflowId)
                .map(workflow -> ResponseEntity.ok()
                        .header(HttpHeaders.ETAG, ETag.of(workflow.version()))
                        .body(workflowMapper.toResponse(workflow)));
    }

    /**
     * Replaces a workflow, optionally enforcing {@code If-Match}.
     *
     * @param workflowId workflow identifier
     * @param ifMatch optional quoted-decimal {@code If-Match} header
     * @param request validated update request
     * @return 200 response with the new ETag header
     */
    @PutMapping("/{workflowId}")
    public Mono<ResponseEntity<WorkflowResponse>> update(
            @PathVariable UUID workflowId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) @Nullable String ifMatch,
            @Valid @RequestBody WorkflowRequest request) {
        return workflowService.update(workflowId, request, ifMatch)
                .map(updated -> ResponseEntity.ok()
                        .header(HttpHeaders.ETAG, ETag.of(updated.version()))
                        .body(workflowMapper.toResponse(updated)));
    }

    /**
     * Deletes a workflow, optionally enforcing {@code If-Match}. Environments are not affected.
     *
     * @param workflowId workflow identifier
     * @param ifMatch optional quoted-decimal precondition header
     * @return 204 empty response
     */
    @DeleteMapping("/{workflowId}")
    public Mono<ResponseEntity<Void>> delete(
            @PathVariable UUID workflowId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) @Nullable String ifMatch) {
        return workflowService.delete(workflowId, ifMatch)
                .thenReturn(ResponseEntity.noContent().build());
    }
}
