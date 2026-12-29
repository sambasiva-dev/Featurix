package io.featurix.role.repository;

import java.util.UUID;

/**
 * One grant row to insert for a role: a responsibility name on an environment.
 *
 * @param responsibility responsibility name as stored
 * @param environmentId environment identifier
 */
public record RoleGrantInsert(String responsibility, UUID environmentId) {
}
