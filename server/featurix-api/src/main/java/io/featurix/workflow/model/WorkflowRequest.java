package io.featurix.workflow.model;

import java.util.List;

import io.featurix.core.workflow.WorkflowRules;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Create and update payload for a workflow. Identifiers are bound as strings so that a malformed entry is reported at
 * its own index instead of stopping the whole request. The limits come from {@link WorkflowRules}, the same source the
 * domain record and the database checks use.
 *
 * @param name workflow name: letters, digits, spaces or hyphens, starting and ending with a letter or digit
 * @param description required description, not blank, without U+0000
 * @param environmentIds ordered environment identifiers of the propagation path, between two and ten
 */
public record WorkflowRequest(
        @NotBlank @Size(min = WorkflowRules.NAME_MIN_LENGTH, max = WorkflowRules.NAME_MAX_LENGTH)
        @Pattern(regexp = WorkflowRules.NAME_PATTERN) String name,
        @NotBlank @Size(max = WorkflowRules.DESCRIPTION_MAX_LENGTH)
        @Pattern(regexp = "^[^\\u0000]*$") String description,
        @NotNull @Size(min = WorkflowRules.SEQUENCE_MIN, max = WorkflowRules.SEQUENCE_MAX)
        List<@NotNull @Pattern(regexp = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-"
                + "[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$") String> environmentIds) {
}
