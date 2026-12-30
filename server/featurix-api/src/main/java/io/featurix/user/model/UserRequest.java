package io.featurix.user.model;

import io.featurix.core.user.UserRules;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Registration payload for a user. Only {@code identity} is accepted: unknown properties, including
 * {@code assignments} and {@code effectiveGrants}, are rejected by the strict JSON codec. The identity is stored
 * exactly as submitted, so padding and letter case are kept.
 *
 * @param identity the token claim value that identifies the user: not blank, at most 255 characters
 */
public record UserRequest(@NotBlank @Size(max = UserRules.IDENTITY_MAX_LENGTH) String identity) {
}
