package io.featurix.core.role;

import io.featurix.core.exception.FeaturixDomainException;

/**
 * Raised when a grant path names a responsibility that is not exactly one of the eight fixed names. The match is
 * case-sensitive, so {@code manage-flag} is unknown.
 */
public class UnknownResponsibilityException extends FeaturixDomainException {

    /**
     * Creates the exception. The message names no submitted value, so it is safe to return to any caller.
     */
    public UnknownResponsibilityException() {
        super("The responsibility is not one of the predefined responsibilities");
    }
}
