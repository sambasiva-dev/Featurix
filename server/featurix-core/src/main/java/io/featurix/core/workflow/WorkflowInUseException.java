package io.featurix.core.workflow;

import io.featurix.core.exception.FeaturixDomainException;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Raised when a workflow cannot be deleted because one or more workspaces use it as their default workflow. The
 * workspace names are carried so the refusal can say which workspaces to change first.
 */
public class WorkflowInUseException extends FeaturixDomainException {

    private final UUID workflowId;
    private final List<String> workspaceNames;

    /**
     * Creates the exception.
     *
     * @param workflowId workflow that is still in use
     * @param workspaceNames names of the workspaces that use it as their default, ordered by name
     */
    public WorkflowInUseException(UUID workflowId, List<String> workspaceNames) {
        super("Workflow " + Objects.requireNonNull(workflowId, "workflowId") + " is the default of workspaces");
        this.workflowId = workflowId;
        this.workspaceNames = List.copyOf(workspaceNames);
    }

    /**
     * Returns the workflow that is still in use.
     *
     * @return workflow identifier
     */
    public UUID workflowId() {
        return workflowId;
    }

    /**
     * Returns the names of the workspaces that use the workflow as their default.
     *
     * @return workspace names ordered by name
     */
    public List<String> workspaceNames() {
        return workspaceNames;
    }
}
