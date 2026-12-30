package io.featurix.team;

import java.util.UUID;

/**
 * A user as shown in a team assignment.
 *
 * @param id user identifier
 * @param identity the user's identity
 */
public record TeamUserResponse(UUID id, String identity) {
}
