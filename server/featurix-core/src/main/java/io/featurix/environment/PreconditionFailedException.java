package io.featurix.environment;

/**
 * Raised when an optional {@code If-Match} precondition is malformed or does not match the current version.
 */
public class PreconditionFailedException extends FeaturixDomainException {

    /**
     * Creates the exception with a fixed precondition-failed message.
     */
    public PreconditionFailedException() {
        super("If-Match precondition failed");
    }
}
