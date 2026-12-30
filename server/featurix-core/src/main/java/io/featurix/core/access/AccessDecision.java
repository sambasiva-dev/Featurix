package io.featurix.core.access;

import java.util.Objects;

/**
 * The answer of an access rule: allowed, or denied with the reason.
 *
 * @param allowed whether the action may go ahead
 * @param reason why it may not; {@code null} exactly when allowed
 */
public record AccessDecision(boolean allowed, DenialReason reason) {

    private static final AccessDecision ALLOW = new AccessDecision(true, null);

    /**
     * Checks that a refusal carries a reason and an approval does not.
     *
     * @throws IllegalArgumentException when allowed and reason disagree
     */
    public AccessDecision {
        if (allowed == (reason != null)) {
            throw new IllegalArgumentException("A decision carries a reason exactly when it denies");
        }
    }

    /**
     * Returns the approval.
     *
     * @return an allowed decision
     */
    public static AccessDecision allow() {
        return ALLOW;
    }

    /**
     * Returns a refusal.
     *
     * @param reason why the action is refused
     * @return a denied decision
     */
    public static AccessDecision deny(DenialReason reason) {
        return new AccessDecision(false, Objects.requireNonNull(reason, "reason"));
    }
}
