package io.featurix.workflow.model;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * HTTP representation of a workflow. The concurrency version is exposed only through the {@code ETag} header.
 *
 * @param id workflow identifier
 * @param name workflow name
 * @param description workflow description
 * @param steps ordered environments with their current names
 * @param createdAt creation timestamp
 * @param updatedAt last modification timestamp
 */
public record WorkflowResponse(
        UUID id,
        String name,
        String description,
        List<WorkflowStepResponse> steps,
        Instant createdAt,
        Instant updatedAt) {
}
