package io.featurix.core.featureflag;

import java.util.Objects;

/**
 * One rule a feature flag request breaks, attributed to the field that broke it.
 *
 * @param field the request field, such as {@code name}, {@code value}, {@code sharedWorkspaces[1]} or an unknown
 *     property name
 * @param code machine-readable reason, such as {@link #REQUIRED}, {@link #INVALID}, {@link #INVALID_LENGTH} or
 *     {@link #UNKNOWN_PROPERTY}
 * @param message human-readable explanation
 */
public record FieldViolation(String field, String code, String message) {

    /** A required value is missing or null. */
    public static final String REQUIRED = "REQUIRED";

    /** A value is present but breaks a rule. */
    public static final String INVALID = "INVALID";

    /** A list has more entries than allowed. */
    public static final String INVALID_LENGTH = "INVALID_LENGTH";

    /** The body carries a property that is not part of the request. */
    public static final String UNKNOWN_PROPERTY = "UNKNOWN_PROPERTY";

    /**
     * Checks that every part is present.
     */
    public FieldViolation {
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(message, "message");
    }
}
