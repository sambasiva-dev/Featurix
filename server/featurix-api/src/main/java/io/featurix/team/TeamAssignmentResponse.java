package io.featurix.team;

import io.featurix.user.model.IdNameResponse;

/**
 * One assignment of a workspace team: the user, the role and the environment, with current names.
 *
 * @param user the assigned user
 * @param role the assigned role
 * @param environment the environment the role applies on
 */
public record TeamAssignmentResponse(TeamUserResponse user, IdNameResponse role, IdNameResponse environment) {
}
