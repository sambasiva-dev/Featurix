package io.featurix.role.entity;

import java.time.Instant;
import java.util.UUID;

import org.springframework.data.relational.core.mapping.Column;

/**
 * One flattened row of a role joined with one of its grants. Reads return one row per grant, so a role body, its
 * version and the environment names all come from the same statement. A role with no grants comes back as exactly one
 * row whose three grant columns are {@code null}. The environment name is joined from the environments table in that
 * same statement and is not stored on the grant.
 *
 * @param roleId role identifier
 * @param name role name
 * @param description role description
 * @param createdAt role creation timestamp
 * @param updatedAt role last modification timestamp
 * @param version role version
 * @param responsibility granted responsibility name, {@code null} when the role has no grants
 * @param environmentId environment the grant applies to, {@code null} when the role has no grants
 * @param environmentName current name of that environment, {@code null} when the role has no grants
 */
public record RoleGrantRow(
        @Column("role_id") UUID roleId,
        @Column("name") String name,
        @Column("description") String description,
        @Column("created_at") Instant createdAt,
        @Column("updated_at") Instant updatedAt,
        @Column("version") long version,
        @Column("responsibility") String responsibility,
        @Column("environment_id") UUID environmentId,
        @Column("environment_name") String environmentName) {
}
