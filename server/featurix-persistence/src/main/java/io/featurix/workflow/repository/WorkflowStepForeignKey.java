package io.featurix.workflow.repository;

import io.r2dbc.spi.R2dbcException;

/**
 * Recognises the one failure an environment delete can hit because a workflow still uses it: the foreign key from
 * workflow steps. The check reads the SQLSTATE and the constraint name from the driver error, so an unrelated integrity
 * failure is never reported as a workflow conflict.
 */
public final class WorkflowStepForeignKey {

    /** Name of the foreign key from {@code workflow_steps} to {@code environments}. */
    public static final String CONSTRAINT = "fk_workflow_steps_environment";

    /** SQLSTATE for a foreign key violation. */
    private static final String FOREIGN_KEY_VIOLATION = "23503";

    /** Causes are followed this far at most, so a malformed cause chain cannot loop. */
    private static final int MAX_CAUSE_DEPTH = 32;

    private WorkflowStepForeignKey() {
    }

    /**
     * Tells whether a failure, or one of its causes, is a violation of the workflow step foreign key.
     *
     * @param failure failure raised by a delete
     * @return {@code true} when the step foreign key was violated
     */
    public static boolean isViolatedBy(Throwable failure) {
        Throwable current = failure;
        for (int depth = 0; current != null && depth < MAX_CAUSE_DEPTH; depth++) {
            if (current instanceof R2dbcException driverError
                    && FOREIGN_KEY_VIOLATION.equals(driverError.getSqlState())
                    && driverError.getMessage() != null
                    && driverError.getMessage().contains("\"" + CONSTRAINT + "\"")) {
                return true;
            }
            if (current.getCause() == current) {
                break;
            }
            current = current.getCause();
        }
        return false;
    }
}
