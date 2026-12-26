package io.featurix.environment.entity;

import java.time.Instant;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

/**
 * Persistence row mapped to the {@code environments} table.
 *
 * @param id primary key
 * @param name unique case-sensitive environment name
 * @param description optional description
 * @param createdAt creation timestamp
 * @param updatedAt last modification timestamp
 * @param version optimistic concurrency version
 */
@Table("environments")
public record EnvironmentEntity(
        @Id UUID id,
        String name,
        @Nullable @Column("description") String description,
        @Column("created_at") Instant createdAt,
        @Column("updated_at") Instant updatedAt,
        @Version long version) {
}
