package io.featurix.workspace.repository;

import io.featurix.workflow.repository.ForeignKeyViolation;

/**
 * Recognises the one failure a workflow delete can hit because a workspace still uses the workflow as its default:
 * the foreign key from {@code workspaces} to {@code workflows}. An unrelated integrity failure is never reported as a
 * workspace conflict.
 */
public final class WorkspaceDefaultWorkflowForeignKey {

    /** Name of the foreign key from {@code workspaces.default_workflow_id} to {@code workflows}. */
    public static final String CONSTRAINT = "fk_workspaces_default_workflow";

    private WorkspaceDefaultWorkflowForeignKey() {
    }

    /**
     * Tells whether a failure, or one of its causes, is a violation of the workspace default workflow foreign key.
     *
     * @param failure failure raised by a delete, may be {@code null}
     * @return {@code true} when the default workflow foreign key was violated
     */
    public static boolean isViolatedBy(Throwable failure) {
        return ForeignKeyViolation.isViolationOf(failure, CONSTRAINT);
    }
}
