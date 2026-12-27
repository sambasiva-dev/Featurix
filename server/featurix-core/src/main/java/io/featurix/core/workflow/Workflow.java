package io.featurix.core.workflow;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Framework-free representation of a workflow: a named, ordered propagation path through environments. The record
 * exists only when it meets {@link WorkflowRules}: a valid name and description, between two and ten steps, and no
 * environment twice.
 *
 * @param id unique workflow identifier
 * @param name display name, unique ignoring case
 * @param description required description
 * @param steps ordered environments of the propagation path
 * @param createdAt creation timestamp
 * @param updatedAt last modification timestamp
 * @param version optimistic concurrency version backing the ETag
 */
public record Workflow(
        UUID id,
        String name,
        String description,
        List<WorkflowStep> steps,
        Instant createdAt,
        Instant updatedAt,
        long version) {

    /**
     * Checks the invariants and copies the steps so the workflow cannot be changed through the list passed in.
     *
     * @throws IllegalArgumentException when a value breaks a workflow rule
     * @throws NullPointerException when a required value is missing
     */
    public Workflow {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
        steps = List.copyOf(steps);
        if (!WorkflowRules.isValidName(name)) {
            throw new IllegalArgumentException("Workflow name breaks the naming rules");
        }
        if (!WorkflowRules.isValidDescription(description)) {
            throw new IllegalArgumentException("Workflow description breaks the description rules");
        }
        if (steps.size() < WorkflowRules.SEQUENCE_MIN || steps.size() > WorkflowRules.SEQUENCE_MAX) {
            throw new IllegalArgumentException("Workflow must have between " + WorkflowRules.SEQUENCE_MIN + " and "
                    + WorkflowRules.SEQUENCE_MAX + " steps");
        }
        Set<UUID> environments = new HashSet<>();
        for (WorkflowStep step : steps) {
            if (!environments.add(step.environmentId())) {
                throw new IllegalArgumentException("Workflow lists an environment more than once");
            }
        }
    }
}
