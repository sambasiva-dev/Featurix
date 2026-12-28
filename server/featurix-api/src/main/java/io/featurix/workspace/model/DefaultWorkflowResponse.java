package io.featurix.workspace.model;

import java.util.UUID;

/**
 * The default workflow of a workspace as the API reports it: its identifier and current name.
 *
 * @param id workflow identifier
 * @param name current workflow name
 */
public record DefaultWorkflowResponse(UUID id, String name) {
}
