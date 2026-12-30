package io.featurix.core.team;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * The team of one workspace. It has no name, no description and no identifier of its own: it is the set of
 * assignments held through the workspace.
 *
 * @param workspaceId the workspace the team belongs to
 * @param assignments the team's assignments, in the order given
 */
public record WorkspaceTeam(UUID workspaceId, List<TeamAssignment> assignments) {

    /**
     * Checks the workspace is present and copies the assignments immutably.
     *
     * @throws NullPointerException when a value is missing
     */
    public WorkspaceTeam {
        Objects.requireNonNull(workspaceId, "workspaceId");
        assignments = List.copyOf(Objects.requireNonNull(assignments, "assignments"));
    }
}
