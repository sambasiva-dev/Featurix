package io.featurix.core.role;

import io.featurix.core.exception.FeaturixDomainException;

/**
 * Raised when a request tries to remove a grant from the Admin role, whether or not Admin holds that grant.
 */
public class AdminRoleGrantRemovalException extends FeaturixDomainException {

    /**
     * Creates the exception.
     */
    public AdminRoleGrantRemovalException() {
        super(RoleRules.ADMIN_NAME + " cannot lose grants");
    }
}
