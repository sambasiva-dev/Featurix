package io.featurix.core.workflow;

import io.featurix.core.exception.FeaturixDomainException;

import java.util.Objects;
import java.util.UUID;

/**
 * Raised when a workflow identified by id does not exist.
 */
public class WorkflowNotFoundException extends FeaturixDomainException {

    private final UUID workflowId;

    /**
     * Creates the exception for the missing workflow identifier.
     *
     * @param workflowId identifier that was not found
     */
    public WorkflowNotFoundException(UUID workflowId) {
        super("Workflow " + Objects.requireNonNull(workflowId, "workflowId") + " was not found");
        this.workflowId = workflowId;
    }

    /**
     * Returns the identifier that was not found.
     *
     * @return missing workflow identifier
     */
    public UUID workflowId() {
        return workflowId;
    }
}
