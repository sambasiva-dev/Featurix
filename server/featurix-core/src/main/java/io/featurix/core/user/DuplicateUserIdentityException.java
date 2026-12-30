package io.featurix.core.user;

import io.featurix.core.exception.FeaturixDomainException;

/**
 * Raised when an identity is already registered. The match is exact, including letter case and padding.
 */
public class DuplicateUserIdentityException extends FeaturixDomainException {

    /** Creates the exception. The identity is not repeated in the message. */
    public DuplicateUserIdentityException() {
        super("A user with that identity is already registered");
    }
}
