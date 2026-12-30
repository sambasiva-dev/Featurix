package io.featurix.featureflag.repository;

import java.time.Instant;
import java.util.UUID;

import io.r2dbc.postgresql.codec.Json;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

/**
 * Persistence row mapped to the {@code feature_flags} table. Shares live in {@code feature_flag_shares} and are written
 * by {@link FeatureFlagShareWriter}.
 *
 * <p>The value is held as the driver's {@link Json} type. Writers build it with {@code Json.of(text)} from the text core
 * produced; readers take the stored text with {@code asString()}. Nothing here validates the value.
 *
 * @param id primary key, a UUIDv7 assigned by the caller
 * @param workspaceId owning workspace
 * @param environmentId environment the flag lives in; fixed when the flag is created
 * @param name stored uppercase name
 * @param description stored description, exactly as submitted
 * @param type stored type name
 * @param value stored JSON object
 * @param status whether the flag is on
 * @param createdAt creation timestamp
 * @param updatedAt last modification timestamp
 * @param version optimistic concurrency version; zero marks a new row
 */
@Table("feature_flags")
public record FeatureFlagEntity(
        @Id UUID id,
        @Column("workspace_id") UUID workspaceId,
        @Column("environment_id") UUID environmentId,
        String name,
        String description,
        String type,
        Json value,
        boolean status,
        @Column("created_at") Instant createdAt,
        @Column("updated_at") Instant updatedAt,
        @Version long version) {
}
