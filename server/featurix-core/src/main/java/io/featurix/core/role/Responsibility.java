package io.featurix.core.role;

import java.util.List;
import java.util.Optional;

/**
 * The fixed list of responsibilities a role can hold on an environment. The constants are declared in ascending order
 * of name ignoring case, which is also the order the API lists them in.
 *
 * <p>Implications are direct and flat: {@link #MANAGE_FLAG} implies {@link #EDIT_FLAG} and {@link #VIEW_FLAG},
 * {@link #MANAGE_WORKSPACE} implies {@link #VIEW_WORKSPACE}, and nothing else implies anything. Expansion is one step.
 */
public enum Responsibility {

    /** Approve the propagation of a flag value to an environment. */
    APPROVE_PROPAGATION("Approve-Propagation"),

    /** Edit a feature flag. */
    EDIT_FLAG("Edit-Flag"),

    /** Create, edit and delete feature flags. */
    MANAGE_FLAG("Manage-Flag"),

    /** Create, edit and delete workspaces. */
    MANAGE_WORKSPACE("Manage-Workspace"),

    /** View environments. */
    VIEW_ENVIRONMENT("View-Environment"),

    /** View feature flags. */
    VIEW_FLAG("View-Flag"),

    /** View workflows. */
    VIEW_WORKFLOW("View-Workflow"),

    /** View workspaces. */
    VIEW_WORKSPACE("View-Workspace");

    private final String wireName;

    Responsibility(String wireName) {
        this.wireName = wireName;
    }

    /**
     * Returns the name used on the wire and in storage, for example {@code Manage-Flag}.
     *
     * @return the responsibility name
     */
    public String wireName() {
        return wireName;
    }

    /**
     * Returns the responsibilities this one covers directly, in a fixed order.
     *
     * @return an immutable list, empty when this responsibility implies nothing
     */
    public List<Responsibility> implies() {
        return switch (this) {
            case MANAGE_FLAG -> List.of(EDIT_FLAG, VIEW_FLAG);
            case MANAGE_WORKSPACE -> List.of(VIEW_WORKSPACE);
            default -> List.of();
        };
    }

    /**
     * Finds a responsibility by its wire name. The match is exact and case-sensitive.
     *
     * @param name candidate name, may be {@code null}
     * @return the responsibility, empty for anything that is not exactly one of the eight names
     */
    public static Optional<Responsibility> fromName(String name) {
        if (name == null) {
            return Optional.empty();
        }
        for (Responsibility responsibility : values()) {
            if (responsibility.wireName.equals(name)) {
                return Optional.of(responsibility);
            }
        }
        return Optional.empty();
    }
}
