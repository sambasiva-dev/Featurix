package io.featurix.workflow.repository;

import io.r2dbc.spi.R2dbcException;

/**
 * Recognises a foreign key violation of one named constraint in a driver error. The check reads the SQLSTATE and the
 * constraint name from the driver error, so an unrelated integrity failure is never mistaken for the named one.
 */
public final class ForeignKeyViolation {

    /** SQLSTATE for a foreign key violation. */
    private static final String FOREIGN_KEY_VIOLATION = "23503";

    /** Causes are followed this far at most, so a malformed cause chain cannot loop. */
    private static final int MAX_CAUSE_DEPTH = 32;

    private ForeignKeyViolation() {
    }

    /**
     * Tells whether a failure, or one of its causes, is a foreign key violation of the named constraint.
     *
     * @param failure failure raised by a statement, may be {@code null}
     * @param constraint name of the foreign key constraint to look for
     * @return {@code true} when the named foreign key was violated
     */
    public static boolean isViolationOf(Throwable failure, String constraint) {
        Throwable current = failure;
        for (int depth = 0; current != null && depth < MAX_CAUSE_DEPTH; depth++) {
            if (current instanceof R2dbcException driverError
                    && FOREIGN_KEY_VIOLATION.equals(driverError.getSqlState())
                    && driverError.getMessage() != null
                    && driverError.getMessage().contains("\"" + constraint + "\"")) {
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
