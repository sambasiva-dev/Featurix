package io.featurix.core.featureflag;

import org.jspecify.annotations.Nullable;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The naming, description and sharing limits of a feature flag, defined once. Every rule that decides whether a feature
 * flag request is valid lives here or in the classes that call it; the persistence and API layers hold none.
 */
public final class FeatureFlagRules {

    /** Shortest allowed feature flag name. */
    public static final int NAME_MIN_LENGTH = 3;

    /** Longest allowed feature flag name. */
    public static final int NAME_MAX_LENGTH = 64;

    /**
     * Name characters: letters, digits and hyphens, starting and ending with a letter or digit. Consecutive hyphens are
     * allowed. The anchors are {@code \A} and {@code \z}, so a trailing line terminator is never accepted.
     */
    public static final String NAME_PATTERN = "\\A[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?\\z";

    /** Longest allowed description, counted in UTF-16 code units. */
    public static final int DESCRIPTION_MAX_LENGTH = 255;

    /** Largest number of workspaces a feature flag may be shared with. */
    public static final int MAX_SHARED_WORKSPACES = 50;

    private static final Pattern NAME = Pattern.compile(NAME_PATTERN);

    private FeatureFlagRules() {
    }

    /**
     * Tells whether a description is present, not blank, within the length limit, and free of the NUL character. The
     * text is judged as submitted; it is never trimmed.
     *
     * @param description candidate description, may be {@code null}
     * @return {@code true} when the description is allowed
     */
    public static boolean isValidDescription(@Nullable String description) {
        return description != null
                && !description.isBlank()
                && description.length() <= DESCRIPTION_MAX_LENGTH
                && description.indexOf('\u0000') < 0;
    }

    /**
     * Checks a submitted description.
     *
     * @param description submitted description, may be {@code null}
     * @return the violation on {@code description}, or empty when the description is allowed
     */
    public static Optional<FieldViolation> descriptionViolation(@Nullable String description) {
        if (description == null) {
            return Optional.of(new FieldViolation("description", FieldViolation.REQUIRED,
                    "Description is required."));
        }
        if (!isValidDescription(description)) {
            return Optional.of(new FieldViolation("description", FieldViolation.INVALID,
                    "Description must not be blank, must be at most 255 characters and must not contain U+0000."));
        }
        return Optional.empty();
    }

    /**
     * Tells whether a name meets the length and character rules. Case is not considered.
     *
     * @param name candidate name, may be {@code null}
     * @return {@code true} when the name is allowed
     */
    public static boolean isValidName(@Nullable String name) {
        return name != null
                && name.length() >= NAME_MIN_LENGTH
                && name.length() <= NAME_MAX_LENGTH
                && NAME.matcher(name).matches();
    }

    /**
     * Checks a submitted name.
     *
     * @param name submitted name, may be {@code null}
     * @return the violation on {@code name}, or empty when the name is allowed
     */
    public static Optional<FieldViolation> nameViolation(@Nullable String name) {
        if (name == null) {
            return Optional.of(new FieldViolation("name", FieldViolation.REQUIRED, "Name is required."));
        }
        if (!isValidName(name)) {
            return Optional.of(new FieldViolation("name", FieldViolation.INVALID,
                    "Name must be 3 to 64 characters of letters, digits and hyphens, starting and ending with a "
                            + "letter or digit."));
        }
        return Optional.empty();
    }

    /**
     * Checks the number of submitted shared workspaces.
     *
     * @param count number of entries in {@code sharedWorkspaces}
     * @return the violation on {@code sharedWorkspaces}, or empty when the count is within the limit
     */
    public static Optional<FieldViolation> sharedWorkspacesLengthViolation(int count) {
        if (count > MAX_SHARED_WORKSPACES) {
            return Optional.of(new FieldViolation("sharedWorkspaces", FieldViolation.INVALID_LENGTH,
                    "At most 50 workspaces may be shared with a feature flag."));
        }
        return Optional.empty();
    }

    /**
     * Returns the form in which a valid name is stored and returned: uppercase, using {@link Locale#ROOT} so the
     * result does not depend on the default locale.
     *
     * @param validName a name that passed {@link #isValidName(String)}
     * @return the uppercase name
     */
    public static String storedName(String validName) {
        return validName.toUpperCase(Locale.ROOT);
    }
}
