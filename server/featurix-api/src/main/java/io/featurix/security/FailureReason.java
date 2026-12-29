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
    /** The caller is authenticated but lacks the {@code featurix-admin} authority. */
    MISSING_ADMIN_ROLE("missing role featurix-admin");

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
