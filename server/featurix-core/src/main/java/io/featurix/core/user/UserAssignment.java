package io.featurix.core.user;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import io.featurix.core.role.Responsibility;

/**
 * One role held on one environment. Role and environment are referred to by identifier; the names are the current
 * names at read time. The grants are what the role holds explicitly on exactly this environment; a role's grants on
 * other environments never count here.
 *
 * @param roleId identifier of the role
 * @param roleName current name of the role
 * @param environmentId identifier of the environment
 * @param environmentName current name of the environment
 * @param grants responsibilities the role holds explicitly on {@code environmentId}, before implications
 */
public record UserAssignment(UUID roleId, String roleName, UUID environmentId, String environmentName,
        Set<Responsibility> grants) {

    /**
     * Checks that every value is present and copies the grants immutably.
     *
     * @throws NullPointerException when a value is missing
     */
    public UserAssignment {
        Objects.requireNonNull(roleId, "roleId");
        Objects.requireNonNull(roleName, "roleName");
        Objects.requireNonNull(environmentId, "environmentId");
        Objects.requireNonNull(environmentName, "environmentName");
        grants = Set.copyOf(Objects.requireNonNull(grants, "grants"));
    }
}
