package io.featurix.environment;

import java.net.URI;
import java.util.UUID;

import io.featurix.environment.model.EnvironmentRequest;
import io.featurix.environment.model.EnvironmentResponse;
import io.featurix.environment.service.EnvironmentService;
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
 * HTTP endpoints for environment management under {@code /api/v1/environments}.
 */
@RestController
@RequestMapping("/api/v1/environments")
public class EnvironmentController {

    private static final String RESOURCE_PATH = "/api/v1/environments/";

    private final EnvironmentService environmentService;
    private final EnvironmentMapper environmentMapper;

    /**
     * Creates the controller.
     *
     * @param environmentService environment use-case service
     * @param environmentMapper response mapper
     */
    public EnvironmentController(EnvironmentService environmentService, EnvironmentMapper environmentMapper) {
        this.environmentService = environmentService;
        this.environmentMapper = environmentMapper;
    }

    /**
     * Lists all environments ordered by name.
     *
     * @return environment responses
     */
    @GetMapping
    public Flux<EnvironmentResponse> list() {
        return environmentService.list();
    }

    /**
     * Creates a new environment.
     *
     * @param request validated create request
     * @return 201 response with location and ETag headers
     */
    @PostMapping
    public Mono<ResponseEntity<EnvironmentResponse>> create(@Valid @RequestBody EnvironmentRequest request) {
        return environmentService.create(request)
                .map(created -> ResponseEntity.created(URI.create(RESOURCE_PATH + created.id()))
                        .header(HttpHeaders.ETAG, quoteVersion(created.version()))
                        .body(environmentMapper.toResponse(created)));
    }

    /**
     * Retrieves one environment.
     *
     * @param environmentId environment identifier
     * @return 200 response with ETag header
     */
    @GetMapping("/{environmentId}")
    public Mono<ResponseEntity<EnvironmentResponse>> get(@PathVariable UUID environmentId) {
        return environmentService.get(environmentId)
                .map(environment -> ResponseEntity.ok()
                        .header(HttpHeaders.ETAG, quoteVersion(environment.version()))
                        .body(environmentMapper.toResponse(environment)));
    }

    /**
     * Replaces an existing environment, optionally enforcing {@code If-Match}.
     *
     * @param environmentId environment identifier
     * @param ifMatch optional quoted-decimal {@code If-Match} header
     * @param request validated update request
     * @return 200 response with the updated ETag header
     */
    @PutMapping("/{environmentId}")
    public Mono<ResponseEntity<EnvironmentResponse>> update(
            @PathVariable UUID environmentId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) @Nullable String ifMatch,
            @Valid @RequestBody EnvironmentRequest request) {
        return environmentService.update(environmentId, request, ifMatch)
                .map(updated -> ResponseEntity.ok()
                        .header(HttpHeaders.ETAG, quoteVersion(updated.version()))
                        .body(environmentMapper.toResponse(updated)));
    }

    /**
     * Deletes an environment, optionally enforcing {@code If-Match}.
     *
     * @param environmentId environment identifier
     * @param ifMatch optional quoted-decimal precondition header
     * @return 204 empty response
     */
    @DeleteMapping("/{environmentId}")
    public Mono<ResponseEntity<Void>> delete(
            @PathVariable UUID environmentId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) @Nullable String ifMatch) {
        return environmentService.delete(environmentId, ifMatch)
                .thenReturn(ResponseEntity.noContent().build());
    }

    private static String quoteVersion(long version) {
        return "\"" + version + "\"";
    }
}
