package io.featurix.core.workflow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class WorkflowInUseExceptionTest {

    private static final UUID WORKFLOW_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");

    @Test
    void workflowInUseExceptionCopiesAndExposesTheNames() {
        List<String> names = new ArrayList<>(List.of("Global", "Team alpha"));

        WorkflowInUseException exception = new WorkflowInUseException(WORKFLOW_ID, names);
        names.add("Added later");

        assertEquals(WORKFLOW_ID, exception.workflowId());
        assertEquals(List.of("Global", "Team alpha"), exception.workspaceNames());
    }

    @Test
    void theExposedNamesCannotBeChanged() {
        WorkflowInUseException exception = new WorkflowInUseException(WORKFLOW_ID, List.of("Global"));

        assertThrows(UnsupportedOperationException.class, () -> exception.workspaceNames().add("Other"));
    }
}
