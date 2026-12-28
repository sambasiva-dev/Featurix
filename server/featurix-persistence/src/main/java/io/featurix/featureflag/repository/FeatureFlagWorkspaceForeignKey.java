package io.featurix.featureflag.repository;

import io.featurix.workflow.repository.ForeignKeyViolation;

/**
 * Recognises the failure a workspace delete hits because a feature flag still uses the workspace: the foreign key from
 * {@code feature_flags} (ownership) or from {@code feature_flag_shares} (sharing). Each named constraint is checked by a
 * separate call to {@link ForeignKeyViolation#isViolationOf}. An unrelated integrity failure is never reported as a
 * feature flag conflict.
 */
public final class FeatureFlagWorkspaceForeignKey {

    /** Name of the foreign key from {@code feature_flags.workspace_id} to {@code workspaces}. */
    public static final String OWNER_CONSTRAINT = "fk_feature_flags_workspace";

    /** Name of the foreign key from {@code feature_flag_shares.workspace_id} to {@code workspaces}. */
    public static final String SHARE_CONSTRAINT = "fk_feature_flag_shares_workspace";

    private FeatureFlagWorkspaceForeignKey() {
    }

    /**
     * Tells whether a failure, or one of its causes, is a violation of either feature flag workspace foreign key.
     *
     * @param failure failure raised by a workspace delete, may be {@code null}
     * @return {@code true} when a flag still owns or is shared into the workspace
     */
    public static boolean isViolatedBy(Throwable failure) {
        return ForeignKeyViolation.isViolationOf(failure, OWNER_CONSTRAINT)
                || ForeignKeyViolation.isViolationOf(failure, SHARE_CONSTRAINT);
    }
}
