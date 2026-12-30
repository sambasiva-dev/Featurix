package io.featurix.core.access;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import io.featurix.core.role.Responsibility;

/**
 * What the system knows about the caller's identity: whether it is a registered user and which roles the user holds on
 * which environments. It is built from stored rows by the API layer and never from the token alone.
 *
 * @param registered whether the identity matches a registered user
 * @param assignments the user's assignments; empty when not registered
 */
public record AccessProfile(boolean registered, List<AssignedRole> assignments) {

    /** The profile of an identity that is not a registered user. */
    public static final AccessProfile UNREGISTERED = new AccessProfile(false, List.of());

    /**
     * One assignment of a role on an environment, with the grants that role holds on exactly that environment.
     *
     * @param roleId identifier of the assigned role
     * @param environmentId identifier of the assigned environment
     * @param grants responsibilities the role holds explicitly on {@code environmentId}, before implications
     */
    public record AssignedRole(UUID roleId, UUID environmentId, Set<Responsibility> grants) {

        /**
         * Checks every value is present and copies the grants immutably.
         *
         * @throws NullPointerException when a value is missing
         */
        public AssignedRole {
            Objects.requireNonNull(roleId, "roleId");
            Objects.requireNonNull(environmentId, "environmentId");
            grants = Set.copyOf(Objects.requireNonNull(grants, "grants"));
        }
    }

    /**
     * Copies the assignments immutably. An unregistered profile has none.
     *
     * @throws NullPointerException when the assignments are missing
     * @throws IllegalArgumentException when an unregistered profile carries assignments
     */
    public AccessProfile {
        assignments = List.copyOf(Objects.requireNonNull(assignments, "assignments"));
        if (!registered && !assignments.isEmpty()) {
            throw new IllegalArgumentException("An unregistered identity holds no assignments");
        }
    }
}
