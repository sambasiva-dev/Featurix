package io.featurix.core.workflow;

import java.util.regex.Pattern;

/**
 * The naming and sequence rules of a workflow, defined once. The API validates requests against these constants, the
 * {@link Workflow} record refuses to exist outside them, and the database checks repeat the name and description rules.
 */
public final class WorkflowRules {

    /** Shortest allowed workflow name. */
    public static final int NAME_MIN_LENGTH = 5;

    /** Longest allowed workflow name. */
    public static final int NAME_MAX_LENGTH = 35;

    /** Name characters: letters, digits, spaces and hyphens, starting and ending with a letter or digit. */
    public static final String NAME_PATTERN = "^[A-Za-z0-9]([A-Za-z0-9 -]*[A-Za-z0-9])?$";

    /** Longest allowed description, counted in UTF-16 code units. */
    public static final int DESCRIPTION_MAX_LENGTH = 255;

    /** Fewest environments in one workflow. */
    public static final int SEQUENCE_MIN = 2;

    /** Most environments in one workflow. */
    public static final int SEQUENCE_MAX = 10;

    private static final Pattern NAME = Pattern.compile(NAME_PATTERN);

    private WorkflowRules() {
    }

    /**
     * Tells whether a name meets the length and character rules. Names are compared as stored, so this does not
     * consider uniqueness.
     *
     * @param name candidate name
     * @return {@code true} when the name is allowed
     */
    public static boolean isValidName(String name) {
        return name.length() >= NAME_MIN_LENGTH && name.length() <= NAME_MAX_LENGTH && NAME.matcher(name).matches();
    }

    /**
     * Tells whether a description is present, within the length limit, and free of the NUL character.
     *
     * @param description candidate description
     * @return {@code true} when the description is allowed
     */
    public static boolean isValidDescription(String description) {
        return !description.isBlank()
                && description.length() <= DESCRIPTION_MAX_LENGTH
                && description.indexOf('\u0000') < 0;
    }
}
