package io.featurix.team;

import io.featurix.core.team.TeamAssignment;
import io.featurix.core.team.WorkspaceTeam;
import io.featurix.user.model.IdNameResponse;
import org.springframework.stereotype.Component;

/** Maps a domain workspace team to its transport model. The order is already fixed by the service. */
@Component
public class TeamMapper {

    /**
     * Maps a team to its HTTP representation.
     *
     * @param team domain team
     * @return response with the workspace identifier and the assignments
     */
    public TeamResponse toResponse(WorkspaceTeam team) {
        return new TeamResponse(team.workspaceId(), team.assignments().stream().map(this::toAssignment).toList());
    }

    private TeamAssignmentResponse toAssignment(TeamAssignment assignment) {
        return new TeamAssignmentResponse(new TeamUserResponse(assignment.userId(), assignment.identity()),
                new IdNameResponse(assignment.roleId(), assignment.roleName()),
                new IdNameResponse(assignment.environmentId(), assignment.environmentName()));
    }
}
