package io.featurix.team;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import io.featurix.core.environment.EnvironmentNotFoundException;
import io.featurix.core.role.RoleNotFoundException;
import io.featurix.core.role.RoleRules;
import io.featurix.core.team.AdminNotAssignableToTeamException;
import io.featurix.core.user.UserNotFoundException;
import io.featurix.core.workspace.WorkspaceNotFoundException;
import io.featurix.environment.entity.EnvironmentEntity;
import io.featurix.environment.repository.EnvironmentRepository;
import io.featurix.role.entity.RoleEntity;
import io.featurix.role.repository.RoleRepository;
import io.featurix.user.entity.UserEntity;
import io.featurix.user.repository.UserRepository;
import io.featurix.workspace.entity.WorkspaceEntity;
import io.featurix.workspace.repository.WorkspaceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** The service's lock order, existence-before-Admin order and no-op behaviour, with the repositories mocked. */
class WorkspaceTeamServiceTest {

    private static final UUID W = UUID.randomUUID();
    private static final UUID U = UUID.randomUUID();
    private static final UUID R = UUID.randomUUID();
    private static final UUID E = UUID.randomUUID();

    private final TeamRepository teams = mock(TeamRepository.class);
    private final TeamAssignmentWriter writer = mock(TeamAssignmentWriter.class);
    private final WorkspaceRepository workspaces = mock(WorkspaceRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final RoleRepository roles = mock(RoleRepository.class);
    private final EnvironmentRepository environments = mock(EnvironmentRepository.class);
    private final TransactionalOperator tx = mock(TransactionalOperator.class);
    private WorkspaceTeamService service;

    @BeforeEach
    void setUp() {
        when(tx.transactional(any(Mono.class))).thenAnswer(invocation -> invocation.getArgument(0));
        service = new WorkspaceTeamService(teams, writer, workspaces, users, roles, environments, tx);
        when(teams.findByWorkspaceId(W)).thenReturn(Flux.just(new TeamRow(W, null, null, null, null, null, null)));
        when(workspaces.lockSharedById(W)).thenReturn(Mono.just(mock(WorkspaceEntity.class)));
        when(users.lockSharedById(U)).thenReturn(Mono.just(mock(UserEntity.class)));
        when(roles.lockSharedById(R)).thenReturn(Mono.just(mock(RoleEntity.class)));
        when(environments.lockAllByIdIn(List.of(E))).thenReturn(Flux.just(mock(EnvironmentEntity.class)));
        when(writer.insert(W, U, R, E)).thenReturn(Mono.just(1L));
        when(writer.delete(W, U, R, E)).thenReturn(Mono.just(1L));
    }

    @Test
    @DisplayName("WST-TEM-10 locks are taken workspace, user, role, environment, then the insert")
    void lockOrder() {
        service.add(W, U, R, E).block();

        InOrder order = inOrder(workspaces, users, roles, environments, writer);
        order.verify(workspaces).lockSharedById(W);
        order.verify(users).lockSharedById(U);
        order.verify(roles).lockSharedById(R);
        order.verify(environments).lockAllByIdIn(List.of(E));
        order.verify(writer).insert(W, U, R, E);
    }

    @Test
    @DisplayName("WST-TEM-21 an absent parent is a 404 that comes before the Admin rule, and nothing is written [WST-D-21]")
    void existenceBeforeAdmin() {
        when(users.lockSharedById(U)).thenReturn(Mono.empty());
        assertThrows(UserNotFoundException.class, () -> service.add(W, U, RoleRules.ADMIN_ID, E).block());

        when(users.lockSharedById(U)).thenReturn(Mono.just(mock(UserEntity.class)));
        when(roles.lockSharedById(RoleRules.ADMIN_ID)).thenReturn(Mono.just(mock(RoleEntity.class)));
        assertThrows(AdminNotAssignableToTeamException.class, () -> service.add(W, U, RoleRules.ADMIN_ID, E).block());

        verify(writer, never()).insert(any(), any(), any(), any());
    }

    @Test
    void eachAbsentParentIsItsOwnNotFound() {
        when(workspaces.lockSharedById(W)).thenReturn(Mono.empty());
        assertThrows(WorkspaceNotFoundException.class, () -> service.remove(W, U, R, E).block());
        when(workspaces.lockSharedById(W)).thenReturn(Mono.just(mock(WorkspaceEntity.class)));
        when(roles.lockSharedById(R)).thenReturn(Mono.empty());
        assertThrows(RoleNotFoundException.class, () -> service.remove(W, U, R, E).block());
        when(roles.lockSharedById(R)).thenReturn(Mono.just(mock(RoleEntity.class)));
        when(environments.lockAllByIdIn(List.of(E))).thenReturn(Flux.empty());
        assertThrows(EnvironmentNotFoundException.class, () -> service.remove(W, U, R, E).block());
    }

    @Test
    @DisplayName("WST-TEM-13 the row count never changes the answer")
    void noOpsAreTheSameAnswer() {
        when(writer.insert(W, U, R, E)).thenReturn(Mono.just(0L));
        when(writer.delete(W, U, R, E)).thenReturn(Mono.just(0L));

        assertEquals(W, service.add(W, U, R, E).block().workspaceId());
        assertEquals(W, service.remove(W, U, R, E).block().workspaceId());
    }

    @Test
    void unknownWorkspaceReadIsNotFound() {
        when(teams.findByWorkspaceId(W)).thenReturn(Flux.empty());

        assertThrows(WorkspaceNotFoundException.class, () -> service.get(W).block());
    }

    private static org.springframework.dao.DataIntegrityViolationException violation(String constraint) {
        return new org.springframework.dao.DataIntegrityViolationException("foreign key",
                new io.r2dbc.spi.R2dbcDataIntegrityViolationException(
                        "insert violates foreign key constraint \"" + constraint + "\"", "23503"));
    }

    @Test
    @DisplayName("WST-D-22 a 23503 on a team foreign key is mapped to the matching 404 exception")
    void foreignKeyBackstopIsANotFound() {
        when(writer.insert(W, U, R, E)).thenReturn(Mono.error(violation(
                io.featurix.team.TeamAssignmentForeignKey.USER_CONSTRAINT)));
        assertThrows(UserNotFoundException.class, () -> service.add(W, U, R, E).block());

        when(writer.insert(W, U, R, E)).thenReturn(Mono.error(violation(
                io.featurix.team.TeamAssignmentForeignKey.WORKSPACE_CONSTRAINT)));
        assertThrows(WorkspaceNotFoundException.class, () -> service.add(W, U, R, E).block());

        when(writer.insert(W, U, R, E)).thenReturn(Mono.error(violation(
                io.featurix.team.TeamAssignmentForeignKey.ROLE_CONSTRAINT)));
        assertThrows(RoleNotFoundException.class, () -> service.add(W, U, R, E).block());

        when(writer.insert(W, U, R, E)).thenReturn(Mono.error(violation(
                io.featurix.team.TeamAssignmentForeignKey.ENVIRONMENT_CONSTRAINT)));
        assertThrows(EnvironmentNotFoundException.class, () -> service.add(W, U, R, E).block());
    }
}
