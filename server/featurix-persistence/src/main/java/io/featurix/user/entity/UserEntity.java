package io.featurix.user.entity;

import java.time.Instant;
import java.util.UUID;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

/**
 * Persistence row mapped to the {@code users} table. Assignments are not part of the entity: they live in
 * {@code user_role_assignments}, which has a composite key and is written through the assignment writer. Rows are
 * inserted and touched through {@code UserWriter}, because the table has no version column.
 *
 * @param id primary key
 * @param identity token claim value that identifies the user, unique exactly
 * @param createdAt creation timestamp
 * @param updatedAt last modification timestamp
 */
@Table("users")
public record UserEntity(
        @Id UUID id,
        String identity,
        @Column("created_at") Instant createdAt,
        @Column("updated_at") Instant updatedAt) {
}
