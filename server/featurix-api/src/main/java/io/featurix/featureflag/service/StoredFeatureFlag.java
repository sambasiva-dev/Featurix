package io.featurix.featureflag.service;

import java.time.Instant;
import java.util.UUID;

import io.featurix.core.featureflag.FeatureFlag;

/**
 * A feature flag as the service has just stored it: its identifier, the validated content, the version the database
 * assigned and its timestamps. The controller uses the version for the {@code ETag} header.
 *
 * @param id feature flag identifier
 * @param flag validated content, with the stored name
 * @param environmentName current name of the flag's environment
 * @param version stored version
 * @param createdAt creation timestamp
 * @param updatedAt last modification timestamp
 */
public record StoredFeatureFlag(UUID id, FeatureFlag flag, String environmentName, long version, Instant createdAt, Instant updatedAt) {
}
