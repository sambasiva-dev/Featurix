package io.featurix.core.environment;

import io.featurix.core.exception.FeaturixDomainException;

import java.util.UUID;

/**
 * Raised when an update without a precondition keeps losing to concurrent changes and gives up.
 */
public class ConcurrentEnvironmentUpdateException extends FeaturixDomainException {

    /**
     * Creates the exception.
     *
     * @param environmentId environment that could not be updated
     * @param cause last optimistic locking failure
     */
    public ConcurrentEnvironmentUpdateException(UUID environmentId, Throwable cause) {
        super("Environment " + environmentId + " was changed concurrently", cause);
    }
}
