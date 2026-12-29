package io.featurix.core.role;

import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Framework-free representation of a role: a named set of explicit grants, each a responsibility on an environment.
 * The record exists only when it meets {@link RoleRules}. Whether the role is Admin is decided by the service, because
 * the same record shape holds Admin too.
 *
 * @param id unique role identifier
 * @param name display name, unique ignoring case
 * @param description required description
 * @param grants the explicit grants, copied immutably and sorted in the order of {@link #effectiveGrants()}
 * @param createdAt creation timestamp
 * @param updatedAt last modification timestamp
 * @param version optimistic concurrency version backing the ETag
 */
public record Role(
        UUID id,
        String name,
        String description,
        List<RoleGrant> grants,
        Instant createdAt,
        Instant updatedAt,
        long version) {

    /** Total order of grants: responsibility name ignoring case, then environment name, then environment id. */
    private static final Comparator<RoleGrant> GRANT_ORDER = Comparator
            .comparing((RoleGrant grant) -> grant.responsibility().wireName(), String.CASE_INSENSITIVE_ORDER)
            .thenComparing(RoleGrant::environmentName)
            .thenComparing(RoleGrant::environmentId);

    /**
     * Checks the invariants, then copies the grants into an immutable list sorted by responsibility name ignoring
     * case, then environment name, then environment id.
     *
     * @throws IllegalArgumentException when a value breaks a role rule
     * @throws NullPointerException when a required value is missing
     */
    public Role {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(grants, "grants");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
        if (!RoleRules.isValidName(name)) {
            throw new IllegalArgumentException("Role name breaks the naming rules");
        }
        if (!RoleRules.isValidDescription(description)) {
            throw new IllegalArgumentException("Role description breaks the description rules");
        }
        grants = grants.stream().sorted(GRANT_ORDER).toList();
    }

    /**
     * Returns the explicit grants plus every grant they imply in one step on the same environment, without duplicates.
     * The result is sorted by responsibility name ignoring case, then environment name, then environment id.
     *
     * @return an immutable, ordered list of effective grants
     */
    public List<RoleGrant> effectiveGrants() {
        Set<RoleGrant> effective = new LinkedHashSet<>(grants);
        for (RoleGrant grant : grants) {
            for (Responsibility implied : grant.responsibility().implies()) {
                effective.add(new RoleGrant(implied, grant.environmentId(), grant.environmentName()));
            }
        }
        return effective.stream().sorted(GRANT_ORDER).toList();
    }
}
