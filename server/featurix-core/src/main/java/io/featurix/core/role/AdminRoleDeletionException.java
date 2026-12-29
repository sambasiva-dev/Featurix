package io.featurix.core.role;

import io.featurix.core.exception.FeaturixDomainException;

/**
 * Raised when a delete targets the Admin role. Admin is never deleted.
 */
public class AdminRoleDeletionException extends FeaturixDomainException {

    /**
     * Creates the exception.
     */
    public AdminRoleDeletionException() {
        super(RoleRules.ADMIN_NAME + " cannot be deleted");
    }
}
