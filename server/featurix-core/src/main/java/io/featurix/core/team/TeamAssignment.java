package io.featurix.core.team;

import java.util.Objects;
import java.util.UUID;

/**
 * One assignment held through a workspace team, by identifier, with the current names the API shows.
 *
 * @param userId the assigned user
 * @param identity the user's identity
 * @param roleId the assigned role
 * @param roleName the role's current name
 * @param environmentId the environment the role applies on
 * @param environmentName the environment's current name
 */
public record TeamAssignment(UUID userId, String identity, UUID roleId, String roleName, UUID environmentId,
        String environmentName) {

    /**
     * Checks every value is present.
     *
     * @throws NullPointerException when a value is missing
     */
    public TeamAssignment {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(identity, "identity");
        Objects.requireNonNull(roleId, "roleId");
        Objects.requireNonNull(roleName, "roleName");
        Objects.requireNonNull(environmentId, "environmentId");
        Objects.requireNonNull(environmentName, "environmentName");
    }
}
