package io.featurix.team;

import java.util.UUID;

import org.springframework.data.relational.core.mapping.Column;

/**
 * One row of a workspace's team read: the workspace, and when the team is not empty one assignment with the current
 * names. A workspace with an empty team yields a single row whose user, role and environment are all null.
 *
 * @param workspaceId the workspace read
 * @param userId the assigned user, null for an empty team
 * @param identity the user's identity, null for an empty team
 * @param roleId the assigned role, null for an empty team
 * @param roleName the role's current name, null for an empty team
 * @param environmentId the assigned environment, null for an empty team
 * @param environmentName the environment's current name, null for an empty team
 */
public record TeamRow(
        @Column("workspace_id") UUID workspaceId,
        @Column("user_id") UUID userId,
        @Column("identity") String identity,
        @Column("role_id") UUID roleId,
        @Column("role_name") String roleName,
        @Column("environment_id") UUID environmentId,
        @Column("environment_name") String environmentName) {
}
