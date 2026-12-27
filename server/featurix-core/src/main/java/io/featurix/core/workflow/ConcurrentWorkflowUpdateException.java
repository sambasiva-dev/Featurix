package io.featurix.core.workflow;

import io.featurix.core.exception.FeaturixDomainException;

import java.util.UUID;

/**
 * Raised when an update without a precondition keeps losing to concurrent changes and gives up.
 */
public class ConcurrentWorkflowUpdateException extends FeaturixDomainException {

    /**
     * Creates the exception.
     *
     * @param workflowId workflow that could not be updated
     * @param cause last optimistic locking failure
     */
    public ConcurrentWorkflowUpdateException(UUID workflowId, Throwable cause) {
        super("Workflow " + workflowId + " was changed concurrently", cause);
    }
}
