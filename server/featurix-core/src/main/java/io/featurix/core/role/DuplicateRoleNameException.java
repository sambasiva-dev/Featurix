package io.featurix.core.role;

import io.featurix.core.exception.FeaturixDomainException;

import java.util.Objects;

/**
 * Raised when a role name is already used by another role, ignoring case.
 */
public class DuplicateRoleNameException extends FeaturixDomainException {

    private final String name;

    /**
     * Creates the exception for the conflicting name.
     *
     * @param name role name that already exists
     */
    public DuplicateRoleNameException(String name) {
        super("Role name already exists: " + Objects.requireNonNull(name, "name"));
        this.name = name;
    }

    /**
     * Returns the conflicting name as submitted.
     *
     * @return duplicate role name
     */
    public String name() {
        return name;
    }
}
