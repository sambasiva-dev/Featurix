package io.featurix.workspace.model;

import io.featurix.core.workspace.WorkspaceRules;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Create and update payload for a workspace. The default workflow is bound as a string so that a malformed identifier
 * is reported as that field, not as an unreadable body. The limits come from {@link WorkspaceRules}.
 *
 * @param name workspace name: letters, digits, spaces or hyphens, starting and ending with a letter or digit
 * @param description required description, not blank, without U+0000
 * @param defaultWorkflowId identifier of the workflow the workspace uses by default
 */
public record WorkspaceRequest(
        @NotBlank @Size(min = WorkspaceRules.NAME_MIN_LENGTH, max = WorkspaceRules.NAME_MAX_LENGTH)
        @Pattern(regexp = WorkspaceRules.NAME_PATTERN) String name,
        @NotBlank @Size(max = WorkspaceRules.DESCRIPTION_MAX_LENGTH)
        @Pattern(regexp = "^[^\\u0000]*$") String description,
        @NotNull @Pattern(regexp = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-"
                + "[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$") String defaultWorkflowId) {
}
