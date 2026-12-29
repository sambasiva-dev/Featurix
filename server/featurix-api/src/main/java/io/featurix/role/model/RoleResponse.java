package io.featurix.role.model;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * HTTP representation of a role. The concurrency version is exposed only through the {@code ETag} header.
 *
 * @param id role identifier
 * @param name role name
 * @param description role description
 * @param grants the explicit grants
 * @param effectiveGrants the explicit grants plus the grants they imply on the same environment
 * @param createdAt creation timestamp
 * @param updatedAt last modification timestamp
 */
public record RoleResponse(
        UUID id,
        String name,
        String description,
        List<GrantResponse> grants,
        List<GrantResponse> effectiveGrants,
        Instant createdAt,
        Instant updatedAt) {
}
