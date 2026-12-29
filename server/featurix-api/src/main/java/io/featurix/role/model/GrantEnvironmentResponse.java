package io.featurix.role.model;

import java.util.UUID;

/**
 * The environment of a grant as the API reports it: its identifier and current name.
 *
 * @param id environment identifier
 * @param name current environment name
 */
public record GrantEnvironmentResponse(UUID id, String name) {
}
