package io.featurix.security;

/**
 * Raised when the access check itself could not run, such as a failed profile lookup. It carries no message of its
 * own, so nothing quoted from a token or a query can leak through it. The request is refused with a server error and
 * is never allowed: failing to decide is not a decision to allow.
 */
public final class AccessCheckFailedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Wraps the failure of an access lookup.
     *
     * @param cause the original failure
     */
    public AccessCheckFailedException(Throwable cause) {
        super("The access check could not be completed.", cause);
    }
}
