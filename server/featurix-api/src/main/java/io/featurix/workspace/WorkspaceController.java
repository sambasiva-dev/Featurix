package io.featurix.workspace;

import java.net.URI;
import java.util.UUID;

import io.featurix.http.ETag;
import io.featurix.workspace.model.WorkspaceRequest;
import io.featurix.workspace.model.WorkspaceResponse;
import io.featurix.workspace.service.WorkspaceService;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * HTTP endpoints for workspaces under {@code /api/v1/workspaces}. Controllers only translate HTTP to service calls.
 */
@RestController
@RequestMapping("/api/v1/workspaces")
public class WorkspaceController {

    private static final String RESOURCE_PATH = "/api/v1/workspaces/";

    private final WorkspaceService workspaceService;
    private final WorkspaceMapper workspaceMapper;

    /**
     * Creates the controller.
     *
     * @param workspaceService workspace use-case service
     * @param workspaceMapper response mapper
     */
    public WorkspaceController(WorkspaceService workspaceService, WorkspaceMapper workspaceMapper) {
        this.workspaceService = workspaceService;
        this.workspaceMapper = workspaceMapper;
    }

    /**
     * Lists all workspaces ordered by name ignoring case.
     *
     * @return workspace responses
     */
    @GetMapping
    public Flux<WorkspaceResponse> list() {
        return workspaceService.list().map(workspaceMapper::toResponse);
    }

    /**
     * Creates a workspace.
     *
     * @param request validated create request
     * @return 201 response with location and ETag headers
     */
    @PostMapping
    public Mono<ResponseEntity<WorkspaceResponse>> create(@Valid @RequestBody WorkspaceRequest request) {
        return workspaceService.create(request)
                .map(created -> ResponseEntity.created(URI.create(RESOURCE_PATH + created.id()))
                        .header(HttpHeaders.ETAG, ETag.of(created.version()))
                        .body(workspaceMapper.toResponse(created)));
    }

    /**
     * Retrieves one workspace.
     *
     * @param workspaceId workspace identifier
     * @return 200 response with ETag header
     */
    @GetMapping("/{workspaceId}")
    public Mono<ResponseEntity<WorkspaceResponse>> get(@PathVariable UUID workspaceId) {
        return workspaceService.get(workspaceId)
                .map(workspace -> ResponseEntity.ok()
                        .header(HttpHeaders.ETAG, ETag.of(workspace.version()))
                        .body(workspaceMapper.toResponse(workspace)));
    }

    /**
     * Replaces a workspace, optionally enforcing {@code If-Match}.
     *
     * @param workspaceId workspace identifier
     * @param ifMatch optional quoted-decimal {@code If-Match} header
     * @param request validated update request
     * @return 200 response with the new ETag header
     */
    @PutMapping("/{workspaceId}")
    public Mono<ResponseEntity<WorkspaceResponse>> update(
            @PathVariable UUID workspaceId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) @Nullable String ifMatch,
            @Valid @RequestBody WorkspaceRequest request) {
        return workspaceService.update(workspaceId, request, ifMatch)
                .map(updated -> ResponseEntity.ok()
                        .header(HttpHeaders.ETAG, ETag.of(updated.version()))
                        .body(workspaceMapper.toResponse(updated)));
    }

    /**
     * Deletes a workspace, optionally enforcing {@code If-Match}. The workflow it used is not affected.
     *
     * @param workspaceId workspace identifier
     * @param ifMatch optional quoted-decimal precondition header
     * @return 204 empty response
     */
    @DeleteMapping("/{workspaceId}")
    public Mono<ResponseEntity<Void>> delete(
            @PathVariable UUID workspaceId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) @Nullable String ifMatch) {
        return workspaceService.delete(workspaceId, ifMatch)
                .thenReturn(ResponseEntity.noContent().build());
    }
}
