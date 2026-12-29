package io.featurix.core.role;

import io.featurix.core.exception.FeaturixDomainException;

/**
 * Raised when an update tries to change the name of the Admin role. The name is matched exactly, so a change of letter
 * case only is refused too.
 */
public class AdminRoleNameLockedException extends FeaturixDomainException {

    /**
     * Creates the exception.
     */
    public AdminRoleNameLockedException() {
        super("The name of " + RoleRules.ADMIN_NAME + " cannot be changed");
    }
}
