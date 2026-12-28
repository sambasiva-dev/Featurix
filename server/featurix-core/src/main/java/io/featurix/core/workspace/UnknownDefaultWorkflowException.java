package io.featurix.core.workspace;

import io.featurix.core.exception.FeaturixDomainException;

import java.util.Objects;
import java.util.UUID;

/**
 * Raised when a workspace names a default workflow that does not exist.
 */
public class UnknownDefaultWorkflowException extends FeaturixDomainException {

    private final UUID workflowId;

    /**
     * Creates the exception for the unknown workflow identifier.
     *
     * @param workflowId identifier of the workflow that does not exist
     */
    public UnknownDefaultWorkflowException(UUID workflowId) {
        super("Default workflow " + Objects.requireNonNull(workflowId, "workflowId") + " was not found");
        this.workflowId = workflowId;
    }

    /**
     * Returns the identifier of the workflow that does not exist.
     *
     * @return unknown workflow identifier
     */
    public UUID workflowId() {
        return workflowId;
    }
}
