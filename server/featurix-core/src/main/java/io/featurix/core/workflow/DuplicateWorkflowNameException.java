package io.featurix.core.workflow;

import io.featurix.core.exception.FeaturixDomainException;

import java.util.Objects;

/**
 * Raised when a workflow name is already used by another workflow, ignoring case.
 */
public class DuplicateWorkflowNameException extends FeaturixDomainException {

    private final String name;

    /**
     * Creates the exception for the conflicting name.
     *
     * @param name workflow name that already exists
     */
    public DuplicateWorkflowNameException(String name) {
        super("Workflow name already exists: " + Objects.requireNonNull(name, "name"));
        this.name = name;
    }

    /**
     * Returns the conflicting name as submitted.
     *
     * @return duplicate workflow name
     */
    public String name() {
        return name;
    }
}
