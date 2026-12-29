package io.featurix.role.model;

/**
 * HTTP representation of one grant: a responsibility held on an environment.
 *
 * @param responsibility responsibility name, for example {@code Manage-Flag}
 * @param environment the environment the responsibility applies to
 */
public record GrantResponse(String responsibility, GrantEnvironmentResponse environment) {
}
