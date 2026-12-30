package io.featurix.core.user;

import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import io.featurix.core.role.Responsibility;
import io.featurix.core.role.RoleGrant;

/**
 * Framework-free representation of a registered user: an identity and the roles the user holds on environments. The
 * record exists only when the identity meets {@link UserRules}.
 *
 * @param id unique user identifier
 * @param identity the token claim value that identifies the user, exactly as registered
 * @param assignments the user's assignments, sorted by role name ignoring case, then environment name, then ids
 * @param createdAt creation timestamp
 * @param updatedAt last modification timestamp
 */
public record User(UUID id, String identity, List<UserAssignment> assignments, Instant createdAt, Instant updatedAt) {

    /** Total order of assignments: role name ignoring case, then environment name, then role id, then environment id. */
    private static final Comparator<UserAssignment> ASSIGNMENT_ORDER = Comparator
            .comparing((UserAssignment assignment) -> assignment.roleName(), String.CASE_INSENSITIVE_ORDER)
            .thenComparing(UserAssignment::environmentName)
            .thenComparing(UserAssignment::roleId)
            .thenComparing(UserAssignment::environmentId);

    /** Total order of grants: responsibility name ignoring case, then environment name, then environment id. */
    private static final Comparator<RoleGrant> GRANT_ORDER = Comparator
            .comparing((RoleGrant grant) -> grant.responsibility().wireName(), String.CASE_INSENSITIVE_ORDER)
            .thenComparing(RoleGrant::environmentName)
            .thenComparing(RoleGrant::environmentId);

    /**
     * Checks the invariants and copies the assignments into an immutable, sorted list.
     *
     * @throws IllegalArgumentException when the identity breaks a user rule
     * @throws NullPointerException when a required value is missing
     */
    public User {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(identity, "identity");
        Objects.requireNonNull(assignments, "assignments");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
        if (!UserRules.isValidIdentity(identity)) {
            throw new IllegalArgumentException("User identity breaks the identity rules");
        }
        assignments = assignments.stream().sorted(ASSIGNMENT_ORDER).toList();
    }

    /**
     * Returns what the user may do: for every assignment, the role's explicit grants on the assigned environment plus
     * the grants they imply in one step on that same environment. Assignments are unioned and duplicates removed. A
     * role's grants on any other environment add nothing.
     *
     * @return an immutable list sorted by responsibility name ignoring case, then environment name, then environment id
     */
    public List<RoleGrant> effectiveGrants() {
        Set<RoleGrant> effective = new LinkedHashSet<>();
        for (UserAssignment assignment : assignments) {
            for (Responsibility explicit : assignment.grants()) {
                effective.add(new RoleGrant(explicit, assignment.environmentId(), assignment.environmentName()));
                for (Responsibility implied : explicit.implies()) {
                    effective.add(new RoleGrant(implied, assignment.environmentId(), assignment.environmentName()));
                }
            }
        }
        return effective.stream().sorted(GRANT_ORDER).toList();
    }
}
