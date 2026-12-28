package io.featurix.core.featureflag;

import io.featurix.core.exception.FeaturixDomainException;

import java.util.Objects;

/**
 * Raised when a feature flag name is already owned by the same workspace. The name is the stored, uppercase form.
 */
public class DuplicateFeatureFlagNameException extends FeaturixDomainException {

    private final String name;

    /**
     * Creates the exception for the conflicting stored name.
     *
     * @param name stored feature flag name that already exists in the owning workspace
     */
    public DuplicateFeatureFlagNameException(String name) {
        super("Feature flag name already exists in the owning workspace: " + Objects.requireNonNull(name, "name"));
        this.name = name;
    }

    /**
     * Returns the conflicting stored name.
     *
     * @return duplicate feature flag name
     */
    public String name() {
        return name;
    }
}
