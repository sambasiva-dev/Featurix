package io.featurix.featureflag.controller;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import io.featurix.featureflag.dto.FeatureFlagResponse;
import io.featurix.featureflag.mapper.FeatureFlagMapper;
import io.featurix.featureflag.service.FeatureFlagService;
import io.featurix.http.ETag;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;

/**
 * HTTP endpoints for feature flags under {@code /api/v1/features}. The body is validated by core inside the service,
 * so the controller only translates HTTP to service calls. Deletion is not offered: {@code DELETE} answers 405.
 */
@RestController
@RequestMapping("/api/v1/features")
public class FeatureFlagController {

    private static final String RESOURCE_PATH = "/api/v1/features/";

    private final FeatureFlagService featureFlagService;
    private final FeatureFlagMapper featureFlagMapper;

    /**
     * Creates the controller.
     *
     * @param featureFlagService feature flag use-case service
     * @param featureFlagMapper response mapper
     */
    public FeatureFlagController(FeatureFlagService featureFlagService, FeatureFlagMapper featureFlagMapper) {
        this.featureFlagService = featureFlagService;
        this.featureFlagMapper = featureFlagMapper;
    }

    /**
     * Lists the feature flags a workspace owns or has shared into it, ordered by name. Without a filter the workspace
     * is Global.
     *
     * @param workspaceName optional workspace name filter, matched ignoring letter case
     * @return feature flag responses
     */
    @GetMapping
    public Mono<List<FeatureFlagResponse>> list(
            @RequestParam(name = "workspaceName", required = false) @Nullable String workspaceName) {
        return featureFlagService.list(workspaceName).map(featureFlagMapper::toResponses);
    }

    /**
     * Creates a feature flag.
     *
     * @param body the JSON request body, validated by core
     * @return 201 response with location and ETag headers
     */
    @PostMapping
    public Mono<ResponseEntity<FeatureFlagResponse>> create(@RequestBody JsonNode body) {
        return featureFlagService.create(body)
                .map(created -> ResponseEntity.created(URI.create(RESOURCE_PATH + created.id()))
                        .header(HttpHeaders.ETAG, ETag.of(created.version()))
                        .body(featureFlagMapper.toResponse(created)));
    }

    /**
     * Retrieves one feature flag.
     *
     * @param featureId feature flag identifier
     * @return 200 response with ETag header
     */
    @GetMapping("/{featureId}")
    public Mono<ResponseEntity<FeatureFlagResponse>> get(@PathVariable UUID featureId) {
        return featureFlagService.get(featureId)
                .map(rows -> ResponseEntity.ok()
                        .header(HttpHeaders.ETAG, ETag.of(rows.get(0).version()))
                        .body(featureFlagMapper.toResponses(rows).get(0)));
    }

    /**
     * Replaces a feature flag's fields, optionally enforcing {@code If-Match}.
     *
     * @param featureId feature flag identifier
     * @param ifMatch optional quoted-decimal {@code If-Match} header
     * @param body the JSON request body, validated by core
     * @return 200 response with the new ETag header
     */
    @PutMapping("/{featureId}")
    public Mono<ResponseEntity<FeatureFlagResponse>> update(
            @PathVariable UUID featureId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) @Nullable String ifMatch,
            @RequestBody JsonNode body) {
        return featureFlagService.update(featureId, body, ifMatch)
                .map(updated -> ResponseEntity.ok()
                        .header(HttpHeaders.ETAG, ETag.of(updated.version()))
                        .body(featureFlagMapper.toResponse(updated)));
    }
}
