package io.featurix.user.repository;

import io.featurix.workflow.repository.ForeignKeyViolation;

/**
 * Recognises the failures an assignment insert can hit when its role or environment disappears under it: the foreign
 * keys from {@code user_role_assignments} to {@code roles} and to {@code environments}. The check reads the SQLSTATE
 * and the constraint name from the driver error, so an unrelated integrity failure is never reported as a missing
 * role or environment.
 */
public final class AssignmentForeignKey {

    /** Name of the foreign key from {@code user_role_assignments.role_id} to {@code roles}. */
    public static final String ROLE_CONSTRAINT = "fk_user_role_assignments_role";

    /** Name of the foreign key from {@code user_role_assignments.environment_id} to {@code environments}. */
    public static final String ENVIRONMENT_CONSTRAINT = "fk_user_role_assignments_environment";

    /** Name of the foreign key from {@code user_role_assignments.user_id} to {@code users}. */
    public static final String USER_CONSTRAINT = "fk_user_role_assignments_user";

    private AssignmentForeignKey() {
    }

    /**
     * Tells whether a failure is a violation of the assignment's role foreign key.
     *
     * @param failure failure raised by an assignment insert, may be {@code null}
     * @return {@code true} when the role foreign key was violated
     */
    public static boolean isRoleViolation(Throwable failure) {
        return ForeignKeyViolation.isViolationOf(failure, ROLE_CONSTRAINT);
    }

    /**
     * Tells whether a failure is a violation of the assignment's environment foreign key.
     *
     * @param failure failure raised by an assignment insert, may be {@code null}
     * @return {@code true} when the environment foreign key was violated
     */
    public static boolean isEnvironmentViolation(Throwable failure) {
        return ForeignKeyViolation.isViolationOf(failure, ENVIRONMENT_CONSTRAINT);
    }

    /**
     * Tells whether a failure is a violation of the assignment's user foreign key.
     *
     * @param failure failure raised by an assignment insert, may be {@code null}
     * @return {@code true} when the user foreign key was violated
     */
    public static boolean isUserViolation(Throwable failure) {
        return ForeignKeyViolation.isViolationOf(failure, USER_CONSTRAINT);
    }
}
