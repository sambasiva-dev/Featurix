package io.featurix.core.access;

/**
 * Why a write or a read was refused. The set is closed: the API maps each constant to one fixed log text and never
 * writes the caller's identity or token.
 */
public enum DenialReason {

    /** The caller is not an administrator, on a route only administrators may use. */
    NOT_AN_ADMINISTRATOR,

    /** The caller's identity is not a registered user, so it holds no assignments. */
    USER_NOT_REGISTERED,

    /** The caller is registered but holds no grant that allows the action. */
    MISSING_GRANT
}
