package io.featurix.environment.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

/**
 * Create/update payload for an environment.
 *
 * @param name environment name, required and 1-36 characters
 * @param description optional description, at most 500 characters
 */
public record EnvironmentRequest(
        @NotBlank @Size(min = 1, max = 36) String name,
        @Size(max = 500) @Nullable String description) {
}
