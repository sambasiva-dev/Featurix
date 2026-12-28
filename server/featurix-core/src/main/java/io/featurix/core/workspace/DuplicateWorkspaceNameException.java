package io.featurix.core.workspace;

import io.featurix.core.exception.FeaturixDomainException;

import java.util.Objects;

/**
 * Raised when a workspace name is already used by another workspace, ignoring case.
 */
public class DuplicateWorkspaceNameException extends FeaturixDomainException {

    private final String name;

    /**
     * Creates the exception for the conflicting name.
     *
     * @param name workspace name that already exists
     */
    public DuplicateWorkspaceNameException(String name) {
        super("Workspace name already exists: " + Objects.requireNonNull(name, "name"));
        this.name = name;
    }

    /**
     * Returns the conflicting name as submitted.
     *
     * @return duplicate workspace name
     */
    public String name() {
        return name;
    }
}
