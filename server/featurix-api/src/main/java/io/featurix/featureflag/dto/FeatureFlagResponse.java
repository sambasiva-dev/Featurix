package io.featurix.featureflag.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import tools.jackson.databind.JsonNode;

/**
 * HTTP representation of a feature flag. The concurrency version is exposed only through the {@code ETag} header.
 *
 * @param id feature flag identifier
 * @param name stored uppercase name
 * @param description stored description
 * @param workspaceId owning workspace
 * @param environment environment the flag lives in, by identifier and current name
 * @param sharedWorkspaces shared workspace identifiers in submitted order, empty when none
 * @param type wire name of the type, such as {@code ROLE-BASED}
 * @param value normalised value tree
 * @param status whether the flag is on
 * @param createdAt creation timestamp
 * @param updatedAt last modification timestamp
 */
public record FeatureFlagResponse(
        UUID id,
        String name,
        String description,
        UUID workspaceId,
        FlagEnvironmentResponse environment,
        List<UUID> sharedWorkspaces,
        String type,
        JsonNode value,
        boolean status,
        Instant createdAt,
        Instant updatedAt) {
}
