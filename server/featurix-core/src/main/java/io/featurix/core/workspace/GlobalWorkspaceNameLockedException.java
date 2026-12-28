package io.featurix.core.workspace;

import io.featurix.core.exception.FeaturixDomainException;

/**
 * Raised when an update tries to change the name of the Global workspace. Its name is fixed.
 */
public class GlobalWorkspaceNameLockedException extends FeaturixDomainException {

    /**
     * Creates the exception.
     */
    public GlobalWorkspaceNameLockedException() {
        super("The name of the " + WorkspaceRules.GLOBAL_NAME + " workspace cannot be changed");
    }
}
