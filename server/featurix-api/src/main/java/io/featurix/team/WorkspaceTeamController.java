package io.featurix.team;

import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

/**
 * Reads and changes the team of one workspace. The team has no identifier of its own, so every route sits under its
 * workspace; the controller holds no rule.
 */
@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}/team")
public class WorkspaceTeamController {

    private final WorkspaceTeamService service;
    private final TeamMapper mapper;

    /**
     * Creates the controller.
     *
     * @param service team service
     * @param mapper maps domain teams to transport models
     */
    public WorkspaceTeamController(WorkspaceTeamService service, TeamMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    /**
     * Reads the team of a workspace.
     *
     * @param workspaceId workspace identifier
     * @return 200 response with the team and no {@code ETag}
     */
    @GetMapping
    public Mono<ResponseEntity<TeamResponse>> get(@PathVariable UUID workspaceId) {
        return service.get(workspaceId).map(team -> ResponseEntity.ok(mapper.toResponse(team)));
    }

    /**
     * Adds one assignment to the team. Adding one the team already holds changes nothing.
     *
     * @param workspaceId workspace identifier
     * @param userId user identifier
     * @param roleId role identifier
     * @param environmentId environment identifier
     * @return 200 response with the team
     */
    @PutMapping("/assignments/{userId}/{roleId}/environments/{environmentId}")
    public Mono<ResponseEntity<TeamResponse>> add(@PathVariable UUID workspaceId, @PathVariable UUID userId,
            @PathVariable UUID roleId, @PathVariable UUID environmentId) {
        return service.add(workspaceId, userId, roleId, environmentId)
                .map(team -> ResponseEntity.ok(mapper.toResponse(team)));
    }

    /**
     * Removes one assignment from the team. Removing one the team does not hold changes nothing.
     *
     * @param workspaceId workspace identifier
     * @param userId user identifier
     * @param roleId role identifier
     * @param environmentId environment identifier
     * @return 200 response with the team
     */
    @DeleteMapping("/assignments/{userId}/{roleId}/environments/{environmentId}")
    public Mono<ResponseEntity<TeamResponse>> remove(@PathVariable UUID workspaceId, @PathVariable UUID userId,
            @PathVariable UUID roleId, @PathVariable UUID environmentId) {
        return service.remove(workspaceId, userId, roleId, environmentId)
                .map(team -> ResponseEntity.ok(mapper.toResponse(team)));
    }
}
