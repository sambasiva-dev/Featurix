package io.featurix.team;

import java.util.List;
import java.util.UUID;

import io.featurix.core.environment.EnvironmentNotFoundException;
import io.featurix.core.role.RoleNotFoundException;
import io.featurix.core.team.TeamAssignment;
import io.featurix.core.team.TeamRules;
import io.featurix.core.team.WorkspaceTeam;
import io.featurix.core.user.UserNotFoundException;
import io.featurix.core.workspace.WorkspaceNotFoundException;
import io.featurix.environment.repository.EnvironmentRepository;
import io.featurix.role.repository.RoleRepository;
import io.featurix.user.repository.UserRepository;
import io.featurix.workspace.repository.WorkspaceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

/**
 * Reads and changes the team of one workspace. The team has no row of its own: it is the set of assignments held
 * through the workspace. A change never touches the workspace row, the user row or their versions or timestamps.
 * Holds no authorization rule; the security chain decided before this runs.
 */
@Service
public class WorkspaceTeamService {

    private final TeamRepository teamRepository;
    private final TeamAssignmentWriter writer;
    private final WorkspaceRepository workspaceRepository;
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final EnvironmentRepository environmentRepository;
    private final TransactionalOperator transactionalOperator;

    /**
     * Creates the service.
     *
     * @param teamRepository the joined read of one team
     * @param writer writer of team assignment rows
     * @param workspaceRepository workspace repository, used to lock the workspace in shared key mode
     * @param userRepository user repository, used to lock the user in shared key mode
     * @param roleRepository role repository, used to lock the role in shared key mode
     * @param environmentRepository environment repository, used to lock the environment in shared key mode
     * @param transactionalOperator transaction boundary for writes
     */
    public WorkspaceTeamService(TeamRepository teamRepository, TeamAssignmentWriter writer,
            WorkspaceRepository workspaceRepository, UserRepository userRepository, RoleRepository roleRepository,
            EnvironmentRepository environmentRepository, TransactionalOperator transactionalOperator) {
        this.teamRepository = teamRepository;
        this.writer = writer;
        this.workspaceRepository = workspaceRepository;
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.environmentRepository = environmentRepository;
        this.transactionalOperator = transactionalOperator;
    }

    /**
     * Reads one workspace's team.
     *
     * @param workspaceId workspace identifier
     * @return the team; an error for an unknown workspace
     */
    public Mono<WorkspaceTeam> get(UUID workspaceId) {
        return teamRepository.findByWorkspaceId(workspaceId).collectList().flatMap(rows -> {
            if (rows.isEmpty()) {
                return Mono.error(new WorkspaceNotFoundException(workspaceId));
            }
            List<TeamAssignment> assignments = rows.stream().filter(row -> row.userId() != null)
                    .map(row -> new TeamAssignment(row.userId(), row.identity(), row.roleId(), row.roleName(),
                            row.environmentId(), row.environmentName()))
                    .toList();
            return Mono.just(new WorkspaceTeam(workspaceId, assignments));
        });
    }

    /**
     * Adds one assignment to the team in one transaction. The parents are locked in shared key mode in a fixed order
     * (workspace, user, role, environment); an absent one is a 404 that comes before the Admin rule. Adding an
     * assignment already held changes nothing.
     *
     * @param workspaceId workspace identifier
     * @param userId user identifier
     * @param roleId role identifier
     * @param environmentId environment identifier
     * @return the team after the change
     */
    public Mono<WorkspaceTeam> add(UUID workspaceId, UUID userId, UUID roleId, UUID environmentId) {
        return Mono.defer(() -> transactionalOperator.transactional(
                lockParents(workspaceId, userId, roleId, environmentId)
                        .then(Mono.fromRunnable(() -> TeamRules.requireAssignable(roleId)))
                        .then(Mono.defer(() -> writer.insert(workspaceId, userId, roleId, environmentId)
                                .onErrorMap(TeamAssignmentForeignKey::isWorkspaceViolation,
                                        e -> new WorkspaceNotFoundException(workspaceId))
                                .onErrorMap(TeamAssignmentForeignKey::isUserViolation,
                                        e -> new UserNotFoundException(userId))
                                .onErrorMap(TeamAssignmentForeignKey::isRoleViolation,
                                        e -> new RoleNotFoundException(roleId))
                                .onErrorMap(TeamAssignmentForeignKey::isEnvironmentViolation,
                                        e -> new EnvironmentNotFoundException(environmentId))))
                        .then(Mono.defer(() -> get(workspaceId)))));
    }

    /**
     * Removes one assignment from the team in one transaction. The four parents must exist (404 otherwise); removing
     * an assignment the team does not hold changes nothing. A direct assignment of the user is never touched.
     *
     * @param workspaceId workspace identifier
     * @param userId user identifier
     * @param roleId role identifier
     * @param environmentId environment identifier
     * @return the team after the change
     */
    public Mono<WorkspaceTeam> remove(UUID workspaceId, UUID userId, UUID roleId, UUID environmentId) {
        return Mono.defer(() -> transactionalOperator.transactional(
                lockParents(workspaceId, userId, roleId, environmentId)
                        .then(Mono.defer(() -> writer.delete(workspaceId, userId, roleId, environmentId)))
                        .then(Mono.defer(() -> get(workspaceId)))));
    }

    private Mono<Object> lockParents(UUID workspaceId, UUID userId, UUID roleId, UUID environmentId) {
        return workspaceRepository.lockSharedById(workspaceId)
                .switchIfEmpty(Mono.error(new WorkspaceNotFoundException(workspaceId)))
                .then(Mono.defer(() -> userRepository.lockSharedById(userId)
                        .switchIfEmpty(Mono.error(new UserNotFoundException(userId)))))
                .then(Mono.defer(() -> roleRepository.lockSharedById(roleId)
                        .switchIfEmpty(Mono.error(new RoleNotFoundException(roleId)))))
                .then(Mono.defer(() -> environmentRepository.lockAllByIdIn(List.of(environmentId)).next()
                        .switchIfEmpty(Mono.error(new EnvironmentNotFoundException(environmentId)))))
                .cast(Object.class);
    }
}
