package io.featurix.core.workspace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class WorkspaceInUseExceptionTest {

    private static final String WORKSPACE_ID = "44444444-4444-4444-4444-444444444444";

    @Test
    void carriesStringsOnlyAndDetailListsEveryNameInTheGivenOrder() {
        List<String> names = new ArrayList<>(List.of("PAY-API", "SHARED-TOGGLE", "A-FLAG"));

        WorkspaceInUseException exception = new WorkspaceInUseException(WORKSPACE_ID, names);

        String identifier = exception.workspaceId();
        List<String> reported = exception.flagNames();
        assertEquals(WORKSPACE_ID, identifier);
        assertEquals(List.of("PAY-API", "SHARED-TOGGLE", "A-FLAG"), reported);

        String detail = exception.getMessage();
        assertTrue(detail.contains(WORKSPACE_ID), detail);
        int first = detail.indexOf("PAY-API");
        int second = detail.indexOf("SHARED-TOGGLE");
        int third = detail.indexOf("A-FLAG");
        assertTrue(first >= 0 && first < second && second < third, detail);
    }

    @Test
    void theCarriedNamesAreACopyAndCannotBeChanged() {
        List<String> names = new ArrayList<>(List.of("PAY-API"));

        WorkspaceInUseException exception = new WorkspaceInUseException(WORKSPACE_ID, names);
        names.add("LATER-ADDED");

        assertEquals(List.of("PAY-API"), exception.flagNames());
        assertThrows(UnsupportedOperationException.class, () -> exception.flagNames().add("OTHER"));
    }
}
