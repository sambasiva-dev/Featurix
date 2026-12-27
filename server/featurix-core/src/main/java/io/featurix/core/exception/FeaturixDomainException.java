package io.featurix.core.exception;

/**
 * Base type for typed domain failures surfaced by the Featurix core.
 */
public abstract class FeaturixDomainException extends RuntimeException {

    /**
     * Creates a domain exception with a human-readable message.
     *
     * @param message description of the domain failure
     */
    protected FeaturixDomainException(String message) {
        super(message);
    }

    /**
     * Creates a domain exception with a human-readable message and cause.
     *
     * @param message description of the domain failure
     * @param cause underlying failure
     */
    protected FeaturixDomainException(String message, Throwable cause) {
        super(message, cause);
    }
}
