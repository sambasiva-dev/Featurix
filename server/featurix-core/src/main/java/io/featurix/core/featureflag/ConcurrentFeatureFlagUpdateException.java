package io.featurix.core.featureflag;

import io.featurix.core.exception.FeaturixDomainException;

import java.util.UUID;

/**
 * Raised when an update without a precondition keeps losing to concurrent changes and gives up. The message names no
 * flag name, so it is safe to return to any caller.
 */
public class ConcurrentFeatureFlagUpdateException extends FeaturixDomainException {

    /**
     * Creates the exception.
     *
     * @param featureFlagId feature flag that could not be updated
     * @param cause last optimistic locking failure
     */
    public ConcurrentFeatureFlagUpdateException(UUID featureFlagId, Throwable cause) {
        super("Feature flag " + featureFlagId + " was changed concurrently", cause);
    }
}
