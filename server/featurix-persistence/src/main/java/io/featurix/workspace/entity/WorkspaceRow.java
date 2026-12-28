package io.featurix.workspace.entity;

import java.time.Instant;
import java.util.UUID;

import org.springframework.data.relational.core.mapping.Column;

/**
 * One workspace joined with its default workflow, read in a single statement so the workspace body, its version and
 * the workflow's current name always come from the same snapshot.
 *
 * @param id workspace identifier
 * @param name workspace name
 * @param description workspace description
 * @param defaultWorkflowId identifier of the default workflow
 * @param version workspace version
 * @param createdAt workspace creation timestamp
 * @param updatedAt workspace last modification timestamp
 * @param defaultWorkflowName current name of the default workflow, joined at read time
 */
public record WorkspaceRow(
        @Column("id") UUID id,
        @Column("name") String name,
        @Column("description") String description,
        @Column("default_workflow_id") UUID defaultWorkflowId,
        @Column("version") long version,
        @Column("created_at") Instant createdAt,
        @Column("updated_at") Instant updatedAt,
        @Column("default_workflow_name") String defaultWorkflowName) {
}
