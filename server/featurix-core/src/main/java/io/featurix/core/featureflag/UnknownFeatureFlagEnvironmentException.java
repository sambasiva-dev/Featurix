package io.featurix.core.featureflag;

import io.featurix.core.exception.FeaturixDomainException;

/**
 * Raised when the environment named by {@code environmentId} is not an existing environment. The API reports it as
 * {@code UNKNOWN_ENVIRONMENT} on the field {@code environmentId}.
 */
public class UnknownFeatureFlagEnvironmentException extends FeaturixDomainException {

    /** Creates the exception. */
    public UnknownFeatureFlagEnvironmentException() {
        super("Environment named by environmentId does not exist");
    }
}
