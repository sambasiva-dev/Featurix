package io.featurix.team;

import java.util.List;
import java.util.UUID;

/**
 * A workspace team. It has no name, description, identifier or timestamps of its own.
 *
 * @param workspaceId the workspace the team belongs to
 * @param assignments the team's assignments, in the documented order
 */
public record TeamResponse(UUID workspaceId, List<TeamAssignmentResponse> assignments) {
}
