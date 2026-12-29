package io.featurix.role;

import java.net.URI;
import java.util.UUID;

import io.featurix.http.ETag;
import io.featurix.role.model.RoleRequest;
import io.featurix.role.model.RoleResponse;
import io.featurix.role.service.RoleService;
import jakarta.validation.Valid;
import org.jspecify.annotations.Nullable;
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
 * HTTP endpoints for roles under {@code /api/v1/roles}. Controllers only translate HTTP to service calls.
 */
@RestController
@RequestMapping("/api/v1/roles")
public class RoleController {

    private static final String RESOURCE_PATH = "/api/v1/roles/";

    private final RoleService roleService;
    private final RoleMapper roleMapper;

    /**
     * Creates the controller.
     *
     * @param roleService role use-case service
     * @param roleMapper response mapper
     */
    public RoleController(RoleService roleService, RoleMapper roleMapper) {
        this.roleService = roleService;
        this.roleMapper = roleMapper;
    }

    /**
     * Lists all roles ordered by name ignoring case.
     *
     * @return role responses
     */
    @GetMapping
    public Flux<RoleResponse> list() {
        return roleService.list().map(roleMapper::toResponse);
    }

    /**
     * Creates a role with the default view grants.
     *
     * @param request validated create request
     * @return 201 response with location and ETag headers
     */
    @PostMapping
    public Mono<ResponseEntity<RoleResponse>> create(@Valid @RequestBody RoleRequest request) {
        return roleService.create(request)
                .map(created -> ResponseEntity.created(URI.create(RESOURCE_PATH + created.id()))
                        .header(HttpHeaders.ETAG, ETag.of(created.version()))
                        .body(roleMapper.toResponse(created)));
    }

    /**
     * Retrieves one role.
     *
     * @param roleId role identifier
     * @return 200 response with ETag header
     */
    @GetMapping("/{roleId}")
    public Mono<ResponseEntity<RoleResponse>> get(@PathVariable UUID roleId) {
        return roleService.get(roleId)
                .map(role -> ResponseEntity.ok()
                        .header(HttpHeaders.ETAG, ETag.of(role.version()))
                        .body(roleMapper.toResponse(role)));
    }

    /**
     * Replaces a role's name and description, optionally enforcing {@code If-Match}. Grants are not touched.
     *
     * @param roleId role identifier
     * @param ifMatch optional quoted-decimal {@code If-Match} header
     * @param request validated update request
     * @return 200 response with the new ETag header
     */
    @PutMapping("/{roleId}")
    public Mono<ResponseEntity<RoleResponse>> update(
            @PathVariable UUID roleId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) @Nullable String ifMatch,
            @Valid @RequestBody RoleRequest request) {
        return roleService.update(roleId, request, ifMatch)
                .map(updated -> ResponseEntity.ok()
                        .header(HttpHeaders.ETAG, ETag.of(updated.version()))
                        .body(roleMapper.toResponse(updated)));
    }

    /**
     * Deletes a role together with its grants, optionally enforcing {@code If-Match}.
     *
     * @param roleId role identifier
     * @param ifMatch optional quoted-decimal precondition header
     * @return 204 empty response
     */
    @DeleteMapping("/{roleId}")
    public Mono<ResponseEntity<Void>> delete(
            @PathVariable UUID roleId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) @Nullable String ifMatch) {
        return roleService.delete(roleId, ifMatch)
                .thenReturn(ResponseEntity.noContent().build());
    }

    /**
     * Adds one grant to a role, optionally enforcing {@code If-Match}. Adding a grant the role already holds changes
     * nothing.
     *
     * @param roleId role identifier
     * @param responsibility responsibility name, matched exactly and case-sensitively by the service
     * @param environmentId environment identifier
     * @param ifMatch optional quoted-decimal {@code If-Match} header
     * @return 200 response with the role and its current ETag header
     */
    @PutMapping("/{roleId}/grants/{responsibility}/environments/{environmentId}")
    public Mono<ResponseEntity<RoleResponse>> addGrant(
            @PathVariable UUID roleId,
            @PathVariable String responsibility,
            @PathVariable UUID environmentId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) @Nullable String ifMatch) {
        return roleService.addGrant(roleId, responsibility, environmentId, ifMatch)
                .map(role -> ResponseEntity.ok()
                        .header(HttpHeaders.ETAG, ETag.of(role.version()))
                        .body(roleMapper.toResponse(role)));
    }

    /**
     * Removes one grant from a role, optionally enforcing {@code If-Match}. Removing a grant the role does not hold
     * changes nothing; Admin is refused either way.
     *
     * @param roleId role identifier
     * @param responsibility responsibility name, matched exactly and case-sensitively by the service
     * @param environmentId environment identifier
     * @param ifMatch optional quoted-decimal {@code If-Match} header
     * @return 200 response with the role and its current ETag header
     */
    @DeleteMapping("/{roleId}/grants/{responsibility}/environments/{environmentId}")
    public Mono<ResponseEntity<RoleResponse>> removeGrant(
            @PathVariable UUID roleId,
            @PathVariable String responsibility,
            @PathVariable UUID environmentId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) @Nullable String ifMatch) {
        return roleService.removeGrant(roleId, responsibility, environmentId, ifMatch)
                .map(role -> ResponseEntity.ok()
                        .header(HttpHeaders.ETAG, ETag.of(role.version()))
                        .body(roleMapper.toResponse(role)));
    }
}
