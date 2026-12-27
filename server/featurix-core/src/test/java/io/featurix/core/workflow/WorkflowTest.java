package io.featurix.core.workflow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class WorkflowTest {

    private static final UUID ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final Instant CREATED_AT = Instant.parse("2026-12-27T00:00:00Z");

    @Test
    void acceptsTheLimitsExactly() {
        List<WorkflowStep> ten = steps(WorkflowRules.SEQUENCE_MAX);

        Workflow workflow = workflow("Release path", "Main route", ten);

        assertEquals(WorkflowRules.SEQUENCE_MAX, workflow.steps().size());
    }

    @Test
    void rejectsElevenSteps() {
        assertThrows(IllegalArgumentException.class,
                () -> workflow("Release path", "Main route", steps(WorkflowRules.SEQUENCE_MAX + 1)));
    }

    @Test
    void rejectsOneStep() {
        assertThrows(IllegalArgumentException.class, () -> workflow("Release path", "Main route", steps(1)));
    }

    @Test
    void rejectsAnEnvironmentListedTwice() {
        List<WorkflowStep> repeated = List.of(step(UUID.randomUUID()), step(UUID.randomUUID()));
        List<WorkflowStep> withRepeat = new ArrayList<>(repeated);
        withRepeat.add(repeated.get(0));

        assertThrows(IllegalArgumentException.class, () -> workflow("Release path", "Main route", withRepeat));
    }

    @ParameterizedTest
    @ValueSource(strings = {"abcd", "Bad!name", " Release", "Release ", "Release path that is far beyond the limit"})
    void rejectsNamesOutsideTheRules(String name) {
        assertThrows(IllegalArgumentException.class, () -> workflow(name, "Main route", steps(2)));
    }

    @Test
    void rejectsBlankOrNulDescriptions() {
        assertThrows(IllegalArgumentException.class, () -> workflow("Release path", "   ", steps(2)));
        assertThrows(IllegalArgumentException.class, () -> workflow("Release path", "a\u0000b", steps(2)));
    }

    @Test
    void rejectsMissingValues() {
        assertThrows(NullPointerException.class, () -> workflow(null, "Main route", steps(2)));
        assertThrows(NullPointerException.class, () -> workflow("Release path", null, steps(2)));
    }

    @Test
    void stepsCannotBeChangedThroughTheListPassedIn() {
        List<WorkflowStep> source = new ArrayList<>(steps(2));
        Workflow workflow = workflow("Release path", "Main route", source);

        source.add(step(UUID.randomUUID()));

        assertEquals(2, workflow.steps().size());
    }

    private static Workflow workflow(String name, String description, List<WorkflowStep> steps) {
        return new Workflow(ID, name, description, steps, CREATED_AT, CREATED_AT, 1L);
    }

    private static List<WorkflowStep> steps(int count) {
        List<WorkflowStep> steps = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            steps.add(step(UUID.randomUUID()));
        }
        return steps;
    }

    private static WorkflowStep step(UUID environmentId) {
        return new WorkflowStep(environmentId, "Env");
    }
}
