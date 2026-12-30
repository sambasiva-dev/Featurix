package io.featurix.security;

/**
 * The closed set of reasons a request is rejected by the security chain. Only these fixed texts are ever logged for a
 * rejection; token content and exception messages are not.
 */
public enum FailureReason {

    /** No bearer token was sent. */
    MISSING_TOKEN("missing token"),
    /** The signature does not verify against the published keys. */
    INVALID_SIGNATURE("invalid signature"),
    /** The token's {@code exp} lies beyond the allowed leeway in the past. */
    EXPIRED("expired"),
    /** The token's {@code nbf} lies beyond the allowed leeway in the future. */
    NOT_YET_VALID("not yet valid"),
    /** The {@code iss} claim is not the configured issuer. */
    ISSUER_MISMATCH("issuer mismatch"),
    /** The audience claim does not contain the configured audience. */
    AUDIENCE_MISMATCH("audience mismatch"),
    /** The tenant claim is not the configured tenant. */
    TENANT_MISMATCH("tenant mismatch"),
    /** The token was rejected for another reason, such as being malformed. */
    INVALID_TOKEN("invalid token"),
    /** The caller is authenticated but is not an administrator, on a route only administrators may use. */
    NOT_AN_ADMINISTRATOR("not an administrator"),
    /** The caller is authenticated but its identity is not a registered user. */
    USER_NOT_REGISTERED("user not registered"),
    /** The caller is a registered user who holds no grant that allows the action. */
    MISSING_GRANT("missing grant");

    private final String text;

    FailureReason(String text) {
        this.text = text;
    }

    /**
     * Returns the fixed log text of this reason.
     *
     * @return reason text
     */
    public String text() {
        return text;
    }
}
