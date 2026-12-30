package io.featurix.featureflag.dto;

import java.util.UUID;

/**
 * The environment of a feature flag as the API reports it. The name is the environment's current name, so a rename
 * shows without any flag being written.
 *
 * @param id environment identifier
 * @param name current environment name
 */
public record FlagEnvironmentResponse(UUID id, String name) {
}
