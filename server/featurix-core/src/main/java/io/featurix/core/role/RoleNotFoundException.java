package io.featurix.core.role;

import io.featurix.core.exception.FeaturixDomainException;

import java.util.Objects;
import java.util.UUID;

/**
 * Raised when a role identified by id does not exist.
 */
public class RoleNotFoundException extends FeaturixDomainException {

    private final UUID roleId;

    /**
     * Creates the exception for the missing role identifier.
     *
     * @param roleId identifier that was not found
     */
    public RoleNotFoundException(UUID roleId) {
        super("Role " + Objects.requireNonNull(roleId, "roleId") + " was not found");
        this.roleId = roleId;
    }

    /**
     * Returns the identifier that was not found.
     *
     * @return missing role identifier
     */
    public UUID roleId() {
        return roleId;
    }
}
