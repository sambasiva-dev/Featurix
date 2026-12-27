package io.featurix.workflow.model;

import java.util.UUID;

/**
 * One step of a workflow in the HTTP representation.
 *
 * @param environmentId environment identifier
 * @param name current environment name
 */
public record WorkflowStepResponse(UUID environmentId, String name) {
}
