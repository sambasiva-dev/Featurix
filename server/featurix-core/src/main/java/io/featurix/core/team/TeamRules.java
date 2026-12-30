package io.featurix.core.team;

import java.util.Objects;
import java.util.UUID;

import io.featurix.core.role.RoleRules;

/** Rules for assigning roles through a workspace team. */
public final class TeamRules {

    private TeamRules() {
    }

    /**
     * Refuses the fixed Admin role, which is organization-wide and held directly only.
     *
     * @param roleId the role about to be assigned
     * @throws AdminNotAssignableToTeamException when the role is Admin
     */
    public static void requireAssignable(UUID roleId) {
        Objects.requireNonNull(roleId, "roleId");
        if (RoleRules.isAdmin(roleId)) {
            throw new AdminNotAssignableToTeamException();
        }
    }
}
