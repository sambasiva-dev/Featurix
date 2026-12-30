package io.featurix.user.entity;

import java.time.Instant;
import java.util.UUID;

import org.springframework.data.relational.core.mapping.Column;

/**
 * One flattened row of a user joined with one grant of one of its assigned roles. Reads return one row per grant, so
 * a user body and the current role and environment names all come from one statement. A user with no assignments
 * comes back as exactly one row whose assignment columns are {@code null}; an assignment whose role holds nothing on
 * the assigned environment comes back as one row whose {@code responsibility} is {@code null}.
 *
 * @param userId user identifier
 * @param identity user identity
 * @param createdAt user creation timestamp
 * @param updatedAt user last modification timestamp
 * @param roleId assigned role, {@code null} when the user has no assignments
 * @param roleName current name of that role
 * @param environmentId assigned environment, {@code null} when the user has no assignments
 * @param environmentName current name of that environment
 * @param responsibility a responsibility the role holds on exactly the assigned environment, {@code null} when none
 */
public record UserAssignmentRow(
        @Column("user_id") UUID userId,
        @Column("identity") String identity,
        @Column("created_at") Instant createdAt,
        @Column("updated_at") Instant updatedAt,
        @Column("role_id") UUID roleId,
        @Column("role_name") String roleName,
        @Column("environment_id") UUID environmentId,
        @Column("environment_name") String environmentName,
        @Column("responsibility") String responsibility) {
}
