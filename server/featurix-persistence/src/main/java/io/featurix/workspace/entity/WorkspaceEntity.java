package io.featurix.workspace.entity;

import java.time.Instant;
import java.util.UUID;

import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

/**
 * Persistence row mapped to the {@code workspaces} table. The default workflow is stored by identifier only; its name
 * is read through a join when a workspace is returned.
 *
 * @param id primary key
 * @param name workspace name, unique ignoring case
 * @param description workspace description
 * @param defaultWorkflowId identifier of the default workflow
 * @param createdAt creation timestamp
 * @param updatedAt last modification timestamp
 * @param version optimistic concurrency version; zero marks a new row
 */
@Table("workspaces")
public record WorkspaceEntity(
        @Id UUID id,
        String name,
        String description,
        @Column("default_workflow_id") UUID defaultWorkflowId,
        @Column("created_at") Instant createdAt,
        @Column("updated_at") Instant updatedAt,
        @Version long version) {
}
