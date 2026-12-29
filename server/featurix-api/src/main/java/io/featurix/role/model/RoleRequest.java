package io.featurix.role.model;

import io.featurix.core.role.RoleRules;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Create and update payload for a role. Only {@code name} and {@code description} are accepted: unknown properties,
 * including {@code grants} and {@code effectiveGrants}, are rejected by the strict JSON codec. The limits come from
 * {@link RoleRules}.
 *
 * @param name role name: letters, digits and hyphens, 3 to 35 characters
 * @param description required description, not blank, at most 255 characters, without U+0000
 */
public record RoleRequest(
        @NotBlank @Size(min = RoleRules.NAME_MIN_LENGTH, max = RoleRules.NAME_MAX_LENGTH)
        @Pattern(regexp = RoleRules.NAME_PATTERN) String name,
        @NotBlank @Size(max = RoleRules.DESCRIPTION_MAX_LENGTH)
        @Pattern(regexp = "^[^\\u0000]*$") String description) {
}
