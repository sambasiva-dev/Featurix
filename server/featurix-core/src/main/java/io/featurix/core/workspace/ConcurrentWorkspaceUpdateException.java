package io.featurix.core.workspace;

import io.featurix.core.exception.FeaturixDomainException;

import java.util.UUID;

/**
 * Raised when an update without a precondition keeps losing to concurrent changes and gives up. The message names no
 * workspace, so it is safe to return to any caller.
 */
public class ConcurrentWorkspaceUpdateException extends FeaturixDomainException {

    /**
     * Creates the exception.
     *
     * @param workspaceId workspace that could not be updated
     * @param cause last optimistic locking failure
     */
    public ConcurrentWorkspaceUpdateException(UUID workspaceId, Throwable cause) {
        super("Workspace " + workspaceId + " was changed concurrently", cause);
    }
}
