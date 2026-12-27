package io.featurix.core.environment;

import io.featurix.core.exception.FeaturixDomainException;

import java.util.Objects;

/**
 * Raised when an environment name is already used by another environment.
 */
public class DuplicateEnvironmentNameException extends FeaturixDomainException {

    private final String name;

    /**
     * Creates the exception for the conflicting environment name.
     *
     * @param name environment name that already exists
     */
    public DuplicateEnvironmentNameException(String name) {
        super("Environment name already exists: " + Objects.requireNonNull(name, "name"));
        this.name = name;
    }

    /**
     * Returns the conflicting environment name.
     *
     * @return duplicate environment name
     */
    public String name() {
        return name;
    }
}
