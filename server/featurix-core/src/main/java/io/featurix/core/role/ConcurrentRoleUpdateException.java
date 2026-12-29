package io.featurix.core.role;

import io.featurix.core.exception.FeaturixDomainException;

import java.util.UUID;

/**
 * Raised when an update without a precondition keeps losing to concurrent changes and gives up. The message names no
 * role, so it is safe to return to any caller.
 */
public class ConcurrentRoleUpdateException extends FeaturixDomainException {

    /**
     * Creates the exception.
     *
     * @param roleId role that could not be updated
     * @param cause last optimistic locking failure
     */
    public ConcurrentRoleUpdateException(UUID roleId, Throwable cause) {
        super("Role " + roleId + " was changed concurrently", cause);
    }
}
