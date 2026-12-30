package io.featurix.core.featureflag;

import io.featurix.core.exception.FeaturixDomainException;

/**
 * Raised when an update names an environment other than the one the flag was created in. A flag's environment is fixed
 * for its life. The API reports it as {@code ENVIRONMENT_IMMUTABLE} on the field {@code environmentId}.
 */
public class FeatureFlagEnvironmentChangeException extends FeaturixDomainException {

    /** Creates the exception. */
    public FeatureFlagEnvironmentChangeException() {
        super("The environment of a feature flag cannot be changed");
    }
}
