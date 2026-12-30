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
 * @param assignments the user's direct, organization-wide assignments; empty when not registered
 * @param teamAssignments the assignments the user holds through workspace teams, each valid for one workspace only;
 *     empty when not registered
 */
public record AccessProfile(boolean registered, List<AssignedRole> assignments, List<TeamAssignedRole> teamAssignments) {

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
     * One assignment held through a workspace team: like {@link AssignedRole} but valid for that workspace's flags
     * and team only.
     *
     * @param workspaceId identifier of the workspace whose team holds the assignment
     * @param roleId identifier of the assigned role
     * @param environmentId identifier of the assigned environment
     * @param grants responsibilities the role holds explicitly on {@code environmentId}, before implications
     */
    public record TeamAssignedRole(UUID workspaceId, UUID roleId, UUID environmentId, Set<Responsibility> grants) {

        /**
         * Checks every value is present and copies the grants immutably.
         *
         * @throws NullPointerException when a value is missing
         */
        public TeamAssignedRole {
            Objects.requireNonNull(workspaceId, "workspaceId");
            Objects.requireNonNull(roleId, "roleId");
            Objects.requireNonNull(environmentId, "environmentId");
            grants = Set.copyOf(Objects.requireNonNull(grants, "grants"));
        }
    }

    /**
     * Creates a profile with direct assignments only and no team assignments.
     *
     * @param registered whether the identity matches a registered user
     * @param assignments the user's direct assignments
     */
    public AccessProfile(boolean registered, List<AssignedRole> assignments) {
        this(registered, assignments, List.of());
    }

    /**
     * Copies both lists immutably. An unregistered profile has none.
     *
     * @throws NullPointerException when a list is missing
     * @throws IllegalArgumentException when an unregistered profile carries assignments
     */
    public AccessProfile {
        assignments = List.copyOf(Objects.requireNonNull(assignments, "assignments"));
        teamAssignments = List.copyOf(Objects.requireNonNull(teamAssignments, "teamAssignments"));
        if (!registered && (!assignments.isEmpty() || !teamAssignments.isEmpty())) {
            throw new IllegalArgumentException("An unregistered identity holds no assignments");
        }
    }
}
