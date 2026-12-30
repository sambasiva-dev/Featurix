package io.featurix.user.model;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import io.featurix.role.model.GrantResponse;

/**
 * HTTP representation of a user. Users carry no version, so no {@code ETag} accompanies this body.
 *
 * @param id user identifier
 * @param identity the registered identity, exactly as stored
 * @param assignments roles held on environments
 * @param effectiveGrants the grants of the assigned roles on the assigned environments, with implied grants
 * @param createdAt creation timestamp
 * @param updatedAt last modification timestamp
 */
public record UserResponse(
        UUID id,
        String identity,
        List<UserAssignmentResponse> assignments,
        List<GrantResponse> effectiveGrants,
        Instant createdAt,
        Instant updatedAt) {
}
