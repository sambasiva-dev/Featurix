package io.featurix.core.role;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class ResponsibilityTest {

    @Test
    void implicationTableIsFlatAndPinned() {
        assertEquals(List.of(Responsibility.EDIT_FLAG, Responsibility.VIEW_FLAG), Responsibility.MANAGE_FLAG.implies());
        assertEquals(List.of(Responsibility.VIEW_WORKSPACE), Responsibility.MANAGE_WORKSPACE.implies());
        for (Responsibility responsibility : Responsibility.values()) {
            if (responsibility != Responsibility.MANAGE_FLAG && responsibility != Responsibility.MANAGE_WORKSPACE) {
                assertEquals(List.of(), responsibility.implies(), responsibility.wireName());
            }
            for (Responsibility implied : responsibility.implies()) {
                assertEquals(List.of(), implied.implies(), "nested implication under " + responsibility.wireName());
            }
        }
        assertThrows(UnsupportedOperationException.class,
                () -> Responsibility.MANAGE_FLAG.implies().add(Responsibility.VIEW_WORKFLOW));
    }

    @Test
    void fromNameMatchesExactlyAndCaseSensitively() {
        assertEquals(Optional.of(Responsibility.MANAGE_FLAG), Responsibility.fromName("Manage-Flag"));
        for (Responsibility responsibility : Responsibility.values()) {
            assertEquals(Optional.of(responsibility), Responsibility.fromName(responsibility.wireName()));
        }
        for (String wrong : List.of("manage-flag", "MANAGE-FLAG", " Manage-Flag", "Manage-Flag ", "Manage-Flags",
                "Manage-Falg", "Delete-Flag", "MANAGE_FLAG")) {
            assertEquals(Optional.empty(), Responsibility.fromName(wrong), wrong);
        }
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void fromNameIsEmptyForNullAndBlank(String name) {
        assertEquals(Optional.empty(), Responsibility.fromName(name));
    }

    @Test
    void declarationOrderEqualsAscendingOrderIgnoringCase() {
        List<String> declared = Arrays.stream(Responsibility.values()).map(Responsibility::wireName).toList();

        assertEquals(List.of("Approve-Propagation", "Edit-Flag", "Manage-Flag", "Manage-Workspace",
                "View-Environment", "View-Flag", "View-Workflow", "View-Workspace"), declared);
        assertEquals(declared, declared.stream().sorted(Comparator.comparing(String::toLowerCase)).toList());
        assertTrue(declared.size() == 8);
    }
}
