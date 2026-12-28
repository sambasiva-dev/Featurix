package io.featurix.core.workspace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class WorkspaceTest {

    private static final UUID ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final DefaultWorkflow DEFAULT_WORKFLOW =
            new DefaultWorkflow(UUID.fromString("33333333-3333-3333-3333-333333333333"), "Release path");
    private static final Instant CREATED_AT = Instant.parse("2026-12-27T00:00:00Z");

    @Test
    void acceptsTheLimitsExactly() {
        Workspace workspace = workspace("a".repeat(35), "d".repeat(255));

        assertEquals("a".repeat(35), workspace.name());
        assertEquals("d".repeat(255), workspace.description());
        assertEquals(DEFAULT_WORKFLOW, workspace.defaultWorkflow());
    }

    @Test
    void rejectsANameOneCharacterTooShort() {
        assertThrows(IllegalArgumentException.class, () -> workspace("abcd", "Main route"));
    }

    @Test
    void rejectsANameOneCharacterTooLong() {
        assertThrows(IllegalArgumentException.class, () -> workspace("a".repeat(36), "Main route"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc_def", " abcde", "abcde-"})
    void rejectsNamesOutsideTheCharacterRules(String name) {
        assertThrows(IllegalArgumentException.class, () -> workspace(name, "Main route"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void rejectsBlankDescriptions(String description) {
        assertThrows(IllegalArgumentException.class, () -> workspace("Team alpha", description));
    }

    @Test
    void rejectsADescriptionOneCharacterTooLong() {
        assertThrows(IllegalArgumentException.class, () -> workspace("Team alpha", "d".repeat(256)));
    }

    @Test
    void rejectsMissingValues() {
        assertThrows(NullPointerException.class, () -> new Workspace(null, "Team alpha", "Main", DEFAULT_WORKFLOW,
                CREATED_AT, CREATED_AT, 1L));
        assertThrows(NullPointerException.class, () -> workspace(null, "Main route"));
        assertThrows(NullPointerException.class, () -> workspace("Team alpha", null));
        assertThrows(NullPointerException.class, () -> new Workspace(ID, "Team alpha", "Main", null, CREATED_AT,
                CREATED_AT, 1L));
    }

    @Test
    void holdsTheDefaultWorkflowAsGiven() {
        Workspace workspace = workspace("Team alpha", "Main route");

        assertEquals(DEFAULT_WORKFLOW.name(), workspace.defaultWorkflow().name());
        assertEquals(1L, workspace.version());
    }

    private static Workspace workspace(String name, String description) {
        return new Workspace(ID, name, description, DEFAULT_WORKFLOW, CREATED_AT, CREATED_AT, 1L);
    }
}
