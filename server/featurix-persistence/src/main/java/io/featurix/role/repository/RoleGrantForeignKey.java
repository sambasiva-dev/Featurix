package io.featurix.role.repository;

import io.featurix.workflow.repository.ForeignKeyViolation;

/**
 * Recognises the one failure a grant insert can hit when its environment disappears under it: the foreign key from
 * {@code role_grants} to {@code environments}. The check reads the SQLSTATE and the constraint name from the driver
 * error, so an unrelated integrity failure, including the role foreign key, is never reported as an unknown
 * environment.
 */
public final class RoleGrantForeignKey {

    /** Name of the foreign key from {@code role_grants.environment_id} to {@code environments}. */
    public static final String ENVIRONMENT_CONSTRAINT = "fk_role_grants_environment";

    private RoleGrantForeignKey() {
    }

    /**
     * Tells whether a failure, or one of its causes, is a violation of the grant environment foreign key.
     *
     * @param failure failure raised by a grant insert, may be {@code null}
     * @return {@code true} when the environment foreign key was violated
     */
    public static boolean isViolatedBy(Throwable failure) {
        return ForeignKeyViolation.isViolationOf(failure, ENVIRONMENT_CONSTRAINT);
    }
}
