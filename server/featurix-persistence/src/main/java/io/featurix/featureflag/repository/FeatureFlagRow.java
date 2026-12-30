package io.featurix.featureflag.repository;

import java.time.Instant;
import java.util.UUID;

import io.r2dbc.postgresql.codec.Json;
import org.springframework.data.relational.core.mapping.Column;

/**
 * One flattened row of a feature flag joined with one of its shares. A flag with no shares has one row whose share
 * columns are {@code null}. The mapper groups rows by flag identifier and keeps shares in position order.
 *
 * @param id flag identifier
 * @param workspaceId owning workspace
 * @param environmentId environment of the flag
 * @param environmentName current name of that environment
 * @param name stored name
 * @param description stored description
 * @param type stored type name
 * @param value stored JSON object
 * @param status whether the flag is on
 * @param version flag version
 * @param createdAt flag creation timestamp
 * @param updatedAt flag last modification timestamp
 * @param sharedWorkspaceId identifier of one workspace the flag is shared into, {@code null} when none
 * @param sharePosition zero-based position of that share, {@code null} when none
 */
public record FeatureFlagRow(
        @Column("id") UUID id,
        @Column("workspace_id") UUID workspaceId,
        @Column("environment_id") UUID environmentId,
        @Column("environment_name") String environmentName,
        @Column("name") String name,
        @Column("description") String description,
        @Column("type") String type,
        @Column("value") Json value,
        @Column("status") boolean status,
        @Column("version") long version,
        @Column("created_at") Instant createdAt,
        @Column("updated_at") Instant updatedAt,
        @Column("shared_workspace_id") UUID sharedWorkspaceId,
        @Column("share_position") Integer sharePosition) {
}
