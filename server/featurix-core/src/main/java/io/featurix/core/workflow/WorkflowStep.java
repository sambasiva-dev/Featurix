package io.featurix.core.workflow;

import java.util.UUID;

/**
 * One environment in a workflow's ordered sequence, with the environment's current name.
 *
 * @param environmentId identifier of the environment
 * @param environmentName current name of the environment
 */
public record WorkflowStep(UUID environmentId, String environmentName) {
}
