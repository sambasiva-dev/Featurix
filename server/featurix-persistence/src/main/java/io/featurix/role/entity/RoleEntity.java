package io.featurix.role.entity;

import java.time.Instant;
import java.util.UUID;

import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

/**
 * Persistence row mapped to the {@code roles} table. Grants are not part of the entity: they live in
 * {@code role_grants}, which has a composite key and is written through the grant writer.
 *
 * @param id primary key
 * @param name role name, unique ignoring case
 * @param description role description
 * @param createdAt creation timestamp
 * @param updatedAt last modification timestamp
 * @param version optimistic concurrency version; zero marks a new row
 */
@Table("roles")
public record RoleEntity(
        @Id UUID id,
        String name,
        String description,
        @Column("created_at") Instant createdAt,
        @Column("updated_at") Instant updatedAt,
        @Version long version) {
}
