package io.featurix.user.model;

import java.util.UUID;

/**
 * A role or an environment as a user body reports it: its identifier and current name.
 *
 * @param id identifier
 * @param name current name
 */
public record IdNameResponse(UUID id, String name) {
}
