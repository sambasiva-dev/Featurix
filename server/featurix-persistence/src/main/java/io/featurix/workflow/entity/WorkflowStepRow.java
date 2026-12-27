package io.featurix.workflow.entity;

import java.time.Instant;
import java.util.UUID;

import org.springframework.data.relational.core.mapping.Column;

/**
 * One flattened row of a workflow joined with one of its steps. Reads return one row per step, so a workflow body and
 * its version always come from the same statement. The step's environment name is joined from the environments table
 * in that same statement and is not stored on the step.
 *
 * @param workflowId workflow identifier
 * @param name workflow name
 * @param description workflow description
 * @param createdAt workflow creation timestamp
 * @param updatedAt workflow last modification timestamp
 * @param version workflow version
 * @param position zero-based position of the step
 * @param environmentId environment identifier the step points at
 * @param environmentName current name of that environment, joined at read time
 */
public record WorkflowStepRow(
        @Column("workflow_id") UUID workflowId,
        @Column("name") String name,
        @Column("description") String description,
        @Column("created_at") Instant createdAt,
        @Column("updated_at") Instant updatedAt,
        @Column("version") long version,
        @Column("position") int position,
        @Column("environment_id") UUID environmentId,
        @Column("environment_name") String environmentName) {
}
