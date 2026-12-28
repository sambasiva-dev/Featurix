package io.featurix.workspace;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.featurix.workflow.repository.WorkflowStepForeignKey;
import io.featurix.workspace.repository.WorkspaceDefaultWorkflowForeignKey;
import io.r2dbc.spi.R2dbcDataIntegrityViolationException;
import org.junit.jupiter.api.Test;

class WorkspaceDefaultWorkflowForeignKeyTest {

    @Test
    void foreignKeyRecogniserMatchesOnlyTheWorkspaceConstraint() {
        assertTrue(WorkspaceDefaultWorkflowForeignKey.isViolatedBy(fk("fk_workspaces_default_workflow")));
        assertTrue(WorkspaceDefaultWorkflowForeignKey.isViolatedBy(new RuntimeException("wrapper",
                fk("fk_workspaces_default_workflow"))));
        assertFalse(WorkspaceDefaultWorkflowForeignKey.isViolatedBy(fk("fk_workflow_steps_environment")));
        assertFalse(WorkspaceDefaultWorkflowForeignKey.isViolatedBy(
                new R2dbcDataIntegrityViolationException("duplicate \"fk_workspaces_default_workflow\"", "23505", 0)));
        assertFalse(WorkspaceDefaultWorkflowForeignKey.isViolatedBy(
                new R2dbcDataIntegrityViolationException("check \"fk_workspaces_default_workflow\"", "23001", 0)));
        assertFalse(WorkspaceDefaultWorkflowForeignKey.isViolatedBy(null));
    }

    @Test
    void workflowStepRecogniserStillMatchesItsOwnConstraintOnly() {
        assertTrue(WorkflowStepForeignKey.isViolatedBy(fk("fk_workflow_steps_environment")));
        assertFalse(WorkflowStepForeignKey.isViolatedBy(fk("fk_workspaces_default_workflow")));
    }

    private static R2dbcDataIntegrityViolationException fk(String constraint) {
        return new R2dbcDataIntegrityViolationException("update or delete violates foreign key constraint \""
                + constraint + "\"", "23503", 0);
    }
}
