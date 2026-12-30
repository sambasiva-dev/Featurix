package io.featurix.user.model;

/**
 * One assignment as the API reports it: a role held on an environment.
 *
 * @param role the assigned role
 * @param environment the environment it is held on
 */
public record UserAssignmentResponse(IdNameResponse role, IdNameResponse environment) {
}
