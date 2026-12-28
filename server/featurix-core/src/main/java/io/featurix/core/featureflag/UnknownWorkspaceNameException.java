package io.featurix.core.featureflag;

import io.featurix.core.exception.FeaturixDomainException;

import java.util.Objects;

/**
 * Raised when the {@code workspaceName} filter of the feature flag list matches no workspace name. The API reports it
 * as a 404 problem with {@code UNKNOWN_WORKSPACE} on {@code workspaceName}.
 */
public class UnknownWorkspaceNameException extends FeaturixDomainException {

    private final String workspaceName;

    /**
     * Creates the exception for the workspace name that matched no workspace.
     *
     * @param workspaceName the filter value that matched no workspace name
     */
    public UnknownWorkspaceNameException(String workspaceName) {
        super("No workspace is named " + Objects.requireNonNull(workspaceName, "workspaceName"));
        this.workspaceName = workspaceName;
    }

    /**
     * Returns the filter value that matched no workspace name.
     *
     * @return the unmatched workspace name
     */
    public String workspaceName() {
        return workspaceName;
    }
}
