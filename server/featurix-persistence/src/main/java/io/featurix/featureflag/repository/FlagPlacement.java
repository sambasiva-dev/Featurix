package io.featurix.featureflag.repository;

import java.util.UUID;

import org.springframework.data.relational.core.mapping.Column;

/**
 * Where a stored feature flag lives: its environment and its owning workspace. It carries facts only; the access
 * decision made from them belongs to the caller.
 *
 * @param environmentId the flag's environment
 * @param workspaceId the flag's owning workspace (shares are not consulted)
 */
public record FlagPlacement(
        @Column("environment_id") UUID environmentId,
        @Column("workspace_id") UUID workspaceId) {
}
