package io.featurix.user.entity;

import java.util.UUID;

import org.springframework.data.relational.core.mapping.Column;

/**
 * One row of the access lookup for one identity: the user, one assignment, and one responsibility the assigned role
 * holds on exactly the assigned environment. No role name and no environment name is read, because access is decided
 * by identifier. An identity with no stored user returns no row at all.
 *
 * @param userId the registered user
 * @param roleId assigned role, {@code null} when the user has no assignments
 * @param environmentId assigned environment, {@code null} when the user has no assignments
 * @param responsibility responsibility the role holds on that environment, {@code null} when it holds none
 */
public record AccessRow(
        @Column("user_id") UUID userId,
        @Column("role_id") UUID roleId,
        @Column("environment_id") UUID environmentId,
        @Column("responsibility") String responsibility,
        @Column("workspace_id") UUID workspaceId) {

    /**
     * Creates a direct row, one that does not come from a workspace team.
     *
     * @param userId the registered user
     * @param roleId the assigned role, null for a user with no assignment
     * @param environmentId the assigned environment, null for a user with no assignment
     * @param responsibility one grant of the role on that environment, null when it holds none
     */
    public AccessRow(UUID userId, UUID roleId, UUID environmentId, String responsibility) {
        this(userId, roleId, environmentId, responsibility, null);
    }
}
