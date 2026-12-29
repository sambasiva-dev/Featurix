package io.featurix.role;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.featurix.role.repository.RoleGrantForeignKey;
import io.featurix.workflow.repository.WorkflowStepForeignKey;
import io.r2dbc.spi.R2dbcDataIntegrityViolationException;
import org.junit.jupiter.api.Test;

class RoleGrantForeignKeyTest {

    @Test
    void foreignKeyRecogniserMatchesOnlyTheRoleGrantConstraints() {
        assertTrue(RoleGrantForeignKey.isViolatedBy(fk("fk_role_grants_environment")));
        assertTrue(RoleGrantForeignKey.isViolatedBy(new RuntimeException("wrapper", fk("fk_role_grants_environment"))));
        assertFalse(RoleGrantForeignKey.isViolatedBy(fk("fk_role_grants_role")));
        assertFalse(RoleGrantForeignKey.isViolatedBy(fk("fk_workflow_steps_environment")));
        assertFalse(RoleGrantForeignKey.isViolatedBy(
                new R2dbcDataIntegrityViolationException("duplicate \"fk_role_grants_environment\"", "23505", 0)));
        assertFalse(RoleGrantForeignKey.isViolatedBy(new RuntimeException("no driver cause")));
        assertFalse(RoleGrantForeignKey.isViolatedBy(null));
    }

    @Test
    void workflowStepRecogniserStillMatchesItsOwnConstraintOnly() {
        assertTrue(WorkflowStepForeignKey.isViolatedBy(fk("fk_workflow_steps_environment")));
        assertFalse(WorkflowStepForeignKey.isViolatedBy(fk("fk_role_grants_environment")));
    }

    private static R2dbcDataIntegrityViolationException fk(String constraint) {
        return new R2dbcDataIntegrityViolationException("insert or update violates foreign key constraint \""
                + constraint + "\"", "23503", 0);
    }
}
