package io.featurix.workspace.model;

import java.time.Instant;
import java.util.UUID;

/**
 * HTTP representation of a workspace. The concurrency version is exposed only through the {@code ETag} header.
 *
 * @param id workspace identifier
 * @param name workspace name
 * @param description workspace description
 * @param defaultWorkflow the default workflow with its current name
 * @param createdAt creation timestamp
 * @param updatedAt last modification timestamp
 */
public record WorkspaceResponse(
        UUID id,
        String name,
        String description,
        DefaultWorkflowResponse defaultWorkflow,
        Instant createdAt,
        Instant updatedAt) {
}
