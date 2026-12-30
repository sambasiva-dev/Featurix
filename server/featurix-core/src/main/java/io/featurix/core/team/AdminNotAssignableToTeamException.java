package io.featurix.core.team;

import io.featurix.core.exception.FeaturixDomainException;

/** Raised when the fixed Admin role is assigned through a workspace team; Admin is organization-wide and direct only. */
public class AdminNotAssignableToTeamException extends FeaturixDomainException {

    /** Creates the exception. */
    public AdminNotAssignableToTeamException() {
        super("The Admin role cannot be assigned through a workspace team");
    }
}
