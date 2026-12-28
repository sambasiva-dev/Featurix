package io.featurix.core.featureflag;

import io.featurix.core.exception.FeaturixDomainException;

import java.util.Objects;
import java.util.UUID;

/**
 * Raised when a feature flag identified by id does not exist.
 */
public class FeatureFlagNotFoundException extends FeaturixDomainException {

    private final UUID featureFlagId;

    /**
     * Creates the exception for the missing feature flag identifier.
     *
     * @param featureFlagId identifier that was not found
     */
    public FeatureFlagNotFoundException(UUID featureFlagId) {
        super("Feature flag " + Objects.requireNonNull(featureFlagId, "featureFlagId") + " was not found");
        this.featureFlagId = featureFlagId;
    }

    /**
     * Returns the identifier that was not found.
     *
     * @return missing feature flag identifier
     */
    public UUID featureFlagId() {
        return featureFlagId;
    }
}
