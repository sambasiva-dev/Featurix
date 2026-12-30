package io.featurix.core.team;

import java.util.Objects;
import java.util.UUID;

/**
 * One assignment held through a workspace team, by identifier.
 *
 * @param userId the assigned user
 * @param roleId the assigned role
 * @param environmentId the environment the role applies on
 */
public record TeamAssignment(UUID userId, UUID roleId, UUID environmentId) {

    /**
     * Checks every value is present.
     *
     * @throws NullPointerException when a value is missing
     */
    public TeamAssignment {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(roleId, "roleId");
        Objects.requireNonNull(environmentId, "environmentId");
    }
}
