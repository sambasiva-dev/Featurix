package io.featurix.core.role;

import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * The naming and description rules of a role, the identity of the protected Admin role, and the default grants of a
 * new role, defined once.
 *
 * <p>The limits are deliberately copied rather than shared with the workspace or workflow rules: the rule sets may
 * diverge.
 */
public final class RoleRules {

    /** Shortest allowed role name. */
    public static final int NAME_MIN_LENGTH = 3;

    /** Longest allowed role name. */
    public static final int NAME_MAX_LENGTH = 35;

    /**
     * Name characters: ASCII letters, digits and hyphens, matched as a whole string. The anchors are {@code \A} and
     * {@code \z}, so a trailing line terminator is never accepted.
     */
    public static final String NAME_PATTERN = "\\A[A-Za-z0-9-]+\\z";

    /** Longest allowed description, counted in UTF-16 code units. */
    public static final int DESCRIPTION_MAX_LENGTH = 255;

    /**
     * Fixed identifier of the Admin role. Seeded by the migration, written again in the Admin guard trigger, and never
     * changed after release.
     */
    public static final UUID ADMIN_ID = UUID.fromString("fb7de667-1ce0-42a8-9cf3-1f6b48bde174");

    /** Name of the Admin role, matched exactly. */
    public static final String ADMIN_NAME = "Admin";

    /** The four view responsibilities every new role starts with on every environment. */
    public static final List<Responsibility> DEFAULT_RESPONSIBILITIES = List.of(
            Responsibility.VIEW_ENVIRONMENT,
            Responsibility.VIEW_FLAG,
            Responsibility.VIEW_WORKFLOW,
            Responsibility.VIEW_WORKSPACE);

    private static final Pattern NAME = Pattern.compile(NAME_PATTERN);

    private RoleRules() {
    }

    /**
     * Tells whether a name meets the length and character rules. Uniqueness is not considered.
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
     * Tells whether an identifier is the fixed identifier of the Admin role.
     *
     * @param roleId candidate identifier, may be {@code null}
     * @return {@code true} only for {@link #ADMIN_ID}
     */
    public static boolean isAdmin(UUID roleId) {
        return ADMIN_ID.equals(roleId);
    }
}
