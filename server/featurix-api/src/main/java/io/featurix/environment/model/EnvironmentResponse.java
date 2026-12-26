package io.featurix.environment.model;

import java.time.Instant;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * HTTP representation of an environment. The optimistic concurrency version is exposed only via the
 * {@code ETag} header and is deliberately absent from this response body.
 *
 * @param id environment identifier
 * @param name environment name
 * @param description optional description
 * @param createdAt creation timestamp
 * @param updatedAt last modification timestamp
 */
public record EnvironmentResponse(
        UUID id,
        String name,
        @Nullable String description,
        Instant createdAt,
        Instant updatedAt) {
}
