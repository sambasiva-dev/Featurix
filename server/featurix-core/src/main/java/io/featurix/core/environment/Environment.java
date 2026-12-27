package io.featurix.core.environment;

import java.time.Instant;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * Framework-free domain representation of a Featurix environment.
 *
 * @param id unique environment identifier
 * @param name display name, unique case-sensitively
 * @param description optional description
 * @param createdAt creation timestamp
 * @param updatedAt last modification timestamp
 * @param version optimistic concurrency version backing the ETag
 */
public record Environment(
        UUID id,
        String name,
        @Nullable String description,
        Instant createdAt,
        Instant updatedAt,
        long version) {
}
