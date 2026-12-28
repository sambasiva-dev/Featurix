package io.featurix.core.workspace;

import io.featurix.core.exception.FeaturixDomainException;

/**
 * Raised when a delete targets the Global workspace. Global is never deleted.
 */
public class GlobalWorkspaceDeletionException extends FeaturixDomainException {

    /**
     * Creates the exception.
     */
    public GlobalWorkspaceDeletionException() {
        super("The " + WorkspaceRules.GLOBAL_NAME + " workspace cannot be deleted");
    }
}
