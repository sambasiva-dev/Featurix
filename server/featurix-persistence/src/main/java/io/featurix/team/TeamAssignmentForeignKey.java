package io.featurix.team;

import io.featurix.workflow.repository.ForeignKeyViolation;

/**
 * Recognises a team assignment insert that lost a parent row to a concurrent delete: the foreign keys from
 * {@code workspace_team_assignments} to its workspace, user, role and environment. The check reads the SQLSTATE and the
 * constraint name from the driver error, so an unrelated integrity failure is never reported as a missing parent.
 */
public final class TeamAssignmentForeignKey {

    /** Constraint name of the workspace foreign key. */
    public static final String WORKSPACE_CONSTRAINT = "fk_workspace_team_assignments_workspace";

    /** Constraint name of the user foreign key. */
    public static final String USER_CONSTRAINT = "fk_workspace_team_assignments_user";

    /** Constraint name of the role foreign key. */
    public static final String ROLE_CONSTRAINT = "fk_workspace_team_assignments_role";

    /** Constraint name of the environment foreign key. */
    public static final String ENVIRONMENT_CONSTRAINT = "fk_workspace_team_assignments_environment";

    private TeamAssignmentForeignKey() {
    }

    /**
     * Tells whether a failure is a violation of the workspace foreign key.
     *
     * @param failure failure raised by a team assignment insert, may be {@code null}
     * @return {@code true} when that key was violated
     */
    public static boolean isWorkspaceViolation(Throwable failure) {
        return ForeignKeyViolation.isViolationOf(failure, WORKSPACE_CONSTRAINT);
    }

    /**
     * Tells whether a failure is a violation of the user foreign key.
     *
     * @param failure failure raised by a team assignment insert, may be {@code null}
     * @return {@code true} when that key was violated
     */
    public static boolean isUserViolation(Throwable failure) {
        return ForeignKeyViolation.isViolationOf(failure, USER_CONSTRAINT);
    }

    /**
     * Tells whether a failure is a violation of the role foreign key.
     *
     * @param failure failure raised by a team assignment insert, may be {@code null}
     * @return {@code true} when that key was violated
     */
    public static boolean isRoleViolation(Throwable failure) {
        return ForeignKeyViolation.isViolationOf(failure, ROLE_CONSTRAINT);
    }

    /**
     * Tells whether a failure is a violation of the environment foreign key.
     *
     * @param failure failure raised by a team assignment insert, may be {@code null}
     * @return {@code true} when that key was violated
     */
    public static boolean isEnvironmentViolation(Throwable failure) {
        return ForeignKeyViolation.isViolationOf(failure, ENVIRONMENT_CONSTRAINT);
    }
}
