package io.featurix.workflow.entity;

import java.time.Instant;
import java.util.UUID;

import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

/**
 * Persistence row mapped to the {@code workflows} table. Steps live in {@code workflow_steps}.
 *
 * @param id primary key
 * @param name workflow name, unique ignoring case
 * @param description workflow description
 * @param createdAt creation timestamp
 * @param updatedAt last modification timestamp
 * @param version optimistic concurrency version
 */
@Table("workflows")
public record WorkflowEntity(
        @Id UUID id,
        String name,
        String description,
        @Column("created_at") Instant createdAt,
        @Column("updated_at") Instant updatedAt,
        @Version long version) {
}
