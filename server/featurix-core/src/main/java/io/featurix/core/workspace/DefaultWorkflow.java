package io.featurix.core.workspace;

import java.util.Objects;
import java.util.UUID;

/**
 * The workflow a workspace uses by default, as the workspace reports it: its identifier and its current name. The name
 * is read from the workflow, so a workflow rename shows up here without any change to the workspace.
 *
 * @param id identifier of the default workflow
 * @param name current name of the default workflow
 */
public record DefaultWorkflow(UUID id, String name) {

    /**
     * Checks that both values are present.
     *
     * @throws NullPointerException when a value is missing
     */
    public DefaultWorkflow {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
    }
}
