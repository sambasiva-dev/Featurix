package io.featurix.featureflag.repository;

import io.featurix.workflow.repository.ForeignKeyViolation;

/**
 * Recognises the failures that name the foreign key from {@code feature_flags.environment_id} to {@code environments}:
 * an environment delete that a flag still blocks, and a flag insert whose environment vanished under it. The check
 * reads the SQLSTATE and the constraint name from the driver error, so an unrelated integrity failure is never
 * reported as an environment conflict.
 */
public final class FeatureFlagEnvironmentForeignKey {

    /** Name of the foreign key from {@code feature_flags.environment_id} to {@code environments}. */
    public static final String CONSTRAINT = "fk_feature_flags_environment";

    private FeatureFlagEnvironmentForeignKey() {
    }

    /**
     * Tells whether a failure, or one of its causes, is a violation of the flag environment foreign key.
     *
     * @param failure failure raised by an insert or a delete, may be {@code null}
     * @return {@code true} when the flag environment foreign key was violated
     */
    public static boolean isViolatedBy(Throwable failure) {
        return ForeignKeyViolation.isViolationOf(failure, CONSTRAINT);
    }
}
