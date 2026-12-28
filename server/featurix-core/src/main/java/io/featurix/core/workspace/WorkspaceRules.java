package io.featurix.core.workspace;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * The naming and description rules of a workspace, plus the identity of the protected Global workspace, defined once.
 *
 * <p>The five limits and the name pattern are deliberately copied rather than shared with
 * {@code io.featurix.core.workflow.WorkflowRules}: the two rule sets may diverge, and a change to workflow names must
 * not silently change workspace names.
 */
public final class WorkspaceRules {

    /** Shortest allowed workspace name. */
    public static final int NAME_MIN_LENGTH = 5;

    /** Longest allowed workspace name. */
    public static final int NAME_MAX_LENGTH = 35;

    /**
     * Name characters: letters, digits, spaces and hyphens, starting and ending with a letter or digit. The anchors
     * are {@code \A} and {@code \z}, so a trailing line terminator is never accepted.
     */
    public static final String NAME_PATTERN = "\\A[A-Za-z0-9]([A-Za-z0-9 -]*[A-Za-z0-9])?\\z";

    /** Longest allowed description, counted in UTF-16 code units. */
    public static final int DESCRIPTION_MAX_LENGTH = 255;

    /** Fixed identifier of the Global workspace. Seeded by the migration and never changed after release. */
    public static final UUID GLOBAL_ID = UUID.fromString("01a2b0c4-5b00-7001-9c42-2b6e8d14f0a7");

    /** Name of the Global workspace, reserved for it alone. */
    public static final String GLOBAL_NAME = "Global";

    private static final Pattern NAME = Pattern.compile(NAME_PATTERN);

    private WorkspaceRules() {
    }

    /**
     * Tells whether a name meets the length and character rules. Names are compared as stored, so this does not
     * consider uniqueness or the reserved name.
     *
     * @param name candidate name, may be {@code null}
     * @return {@code true} when the name is allowed
     */
    public static boolean isValidName(String name) {
        return name != null
                && name.length() >= NAME_MIN_LENGTH
                && name.length() <= NAME_MAX_LENGTH
                && NAME.matcher(name).matches();
    }

    /**
     * Tells whether a description is present, within the length limit, and free of the NUL character.
     *
     * @param description candidate description, may be {@code null}
     * @return {@code true} when the description is allowed
     */
    public static boolean isValidDescription(String description) {
        return description != null
                && !description.isBlank()
                && description.length() <= DESCRIPTION_MAX_LENGTH
                && description.indexOf('\u0000') < 0;
    }

    /**
     * Tells whether an identifier is the fixed identifier of the Global workspace.
     *
     * @param workspaceId candidate identifier, may be {@code null}
     * @return {@code true} only for {@link #GLOBAL_ID}
     */
    public static boolean isGlobal(UUID workspaceId) {
        return GLOBAL_ID.equals(workspaceId);
    }

    /**
     * Tells whether a name is the reserved name of the Global workspace, in any ASCII letter case.
     *
     * @param name candidate name, may be {@code null}
     * @return {@code true} for {@code Global}, {@code GLOBAL} and {@code global}; {@code false} otherwise
     */
    public static boolean isReservedName(String name) {
        return name != null && GLOBAL_NAME.equalsIgnoreCase(name);
    }
}
