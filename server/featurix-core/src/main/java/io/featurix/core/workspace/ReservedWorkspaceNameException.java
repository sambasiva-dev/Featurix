package io.featurix.core.workspace;

import io.featurix.core.exception.FeaturixDomainException;

/**
 * Raised when a workspace other than Global would take the reserved name of Global, in any letter case.
 */
public class ReservedWorkspaceNameException extends FeaturixDomainException {

    /**
     * Creates the exception.
     */
    public ReservedWorkspaceNameException() {
        super("The name " + WorkspaceRules.GLOBAL_NAME + " is reserved");
    }
}
