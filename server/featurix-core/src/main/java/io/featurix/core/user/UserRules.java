package io.featurix.core.user;

/**
 * The identity rule of a registered user, defined once. The identity is the value of the configured token claim, so it
 * is stored exactly as submitted: padding and letter case are kept and nothing is normalised.
 */
public final class UserRules {

    /** Longest allowed identity, counted in UTF-16 code units. */
    public static final int IDENTITY_MAX_LENGTH = 255;

    private UserRules() {
    }

    /**
     * Tells whether an identity is present, has at least one non-space character, and is within the length limit.
     * Uniqueness is not considered.
     *
     * @param identity candidate identity, may be {@code null}
     * @return {@code true} when the identity is allowed
     */
    public static boolean isValidIdentity(String identity) {
        return identity != null && !identity.isBlank() && identity.length() <= IDENTITY_MAX_LENGTH;
    }
}
