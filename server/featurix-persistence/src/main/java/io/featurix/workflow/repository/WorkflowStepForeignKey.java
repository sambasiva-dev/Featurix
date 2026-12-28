package io.featurix.workflow.repository;

/**
 * Recognises the one failure an environment delete can hit because a workflow still uses it: the foreign key from
 * workflow steps. The check reads the SQLSTATE and the constraint name from the driver error, so an unrelated integrity
 * failure is never reported as a workflow conflict.
 */
public final class WorkflowStepForeignKey {

    /** Name of the foreign key from {@code workflow_steps} to {@code environments}. */
    public static final String CONSTRAINT = "fk_workflow_steps_environment";

    private WorkflowStepForeignKey() {
    }

    /**
     * Tells whether a failure, or one of its causes, is a violation of the workflow step foreign key.
     *
     * @param failure failure raised by a delete
     * @return {@code true} when the step foreign key was violated
     */
    public static boolean isViolatedBy(Throwable failure) {
        return ForeignKeyViolation.isViolationOf(failure, CONSTRAINT);
    }
}
