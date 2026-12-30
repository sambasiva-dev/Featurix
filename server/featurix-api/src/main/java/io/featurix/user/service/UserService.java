package io.featurix.user.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import io.featurix.common.Identifiers;
import io.featurix.common.Timestamps;
import io.featurix.core.environment.EnvironmentNotFoundException;
import io.featurix.core.role.Responsibility;
import io.featurix.core.role.RoleNotFoundException;
import io.featurix.core.user.DuplicateUserIdentityException;
import io.featurix.core.user.User;
import io.featurix.core.user.UserAssignment;
import io.featurix.core.user.UserNotFoundException;
import io.featurix.environment.repository.EnvironmentRepository;
import io.featurix.role.repository.RoleRepository;
import io.featurix.user.entity.UserAssignmentRow;
import io.featurix.user.model.UserRequest;
import io.featurix.user.repository.AssignmentForeignKey;
import io.featurix.user.repository.AssignmentWriter;
import io.featurix.user.repository.UserRepository;
import io.featurix.user.repository.UserWriter;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Orchestrates user use cases. Reads are one joined statement, so a user, its assignments, the current role and
 * environment names and the grants of the assigned roles come from one snapshot; the rows are folded into the
 * framework-free core {@link User}.
 */
@Service
public class UserService {

    private final UserRepository userRepository;
    private final UserWriter userWriter;
    private final AssignmentWriter assignmentWriter;
    private final RoleRepository roleRepository;
    private final EnvironmentRepository environmentRepository;
    private final TransactionalOperator transactionalOperator;
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param userRepository reactive user repository
     * @param userWriter writer of user rows
     * @param assignmentWriter writer of assignment rows
     * @param roleRepository role repository, used to lock or check the role an assignment refers to
     * @param environmentRepository environment repository, used to lock or check the environment it refers to
     * @param transactionalOperator transaction boundary for writes
     * @param clock clock used for create timestamps
     */
    public UserService(UserRepository userRepository, UserWriter userWriter, AssignmentWriter assignmentWriter,
            RoleRepository roleRepository, EnvironmentRepository environmentRepository,
            TransactionalOperator transactionalOperator, Clock clock) {
        this.userRepository = userRepository;
        this.userWriter = userWriter;
        this.assignmentWriter = assignmentWriter;
        this.roleRepository = roleRepository;
        this.environmentRepository = environmentRepository;
        this.transactionalOperator = transactionalOperator;
        this.clock = clock;
    }

    /**
     * Lists every user ordered by identity ignoring case, then identifier, each with its assignments.
     *
     * @return users
     */
    public Flux<User> list() {
        return userRepository.findAllJoined().collectList().flatMapMany(rows -> Flux.fromIterable(fold(rows)));
    }

    /**
     * Retrieves one user.
     *
     * @param userId user identifier
     * @return the user with its assignments
     */
    public Mono<User> get(UUID userId) {
        return userRepository.findJoinedById(userId).collectList()
                .flatMap(rows -> rows.isEmpty()
                        ? Mono.<User>error(new UserNotFoundException(userId))
                        : Mono.just(fold(rows).getFirst()));
    }

    /**
     * Registers a user with no assignments. A repeated identity, compared exactly, is refused by the unique index.
     *
     * @param request validated registration request
     * @return the created user
     */
    public Mono<User> create(UserRequest request) {
        return Mono.defer(() -> {
            UUID id = Identifiers.newId();
            Instant now = Timestamps.nowMicros(clock);
            return userWriter.insert(id, request.identity(), now)
                    .onErrorMap(DuplicateKeyException.class, exception -> new DuplicateUserIdentityException())
                    .then(Mono.defer(() -> get(id)));
        });
    }

    /**
     * Deletes a user; the database removes its assignments in the same statement and no role or environment is
     * touched. The last registered user may be deleted.
     *
     * @param userId user identifier
     * @return completion signal when the user was deleted
     */
    public Mono<Void> delete(UUID userId) {
        return userRepository.removeById(userId)
                .flatMap(rows -> rows > 0 ? Mono.<Void>empty() : Mono.<Void>error(new UserNotFoundException(userId)));
    }

    /**
     * Lists the assignments of one user in the order of the user body.
     *
     * @param userId user identifier
     * @return the user's assignments
     */
    public Flux<UserAssignment> listAssignments(UUID userId) {
        return get(userId).flatMapMany(user -> Flux.fromIterable(user.assignments()));
    }

    /**
     * Adds one assignment in one transaction. The locks are taken in a fixed order: the user row, then the role row
     * and the environment row in shared key mode, so a concurrent delete of the role or the environment waits or
     * wins cleanly. An unknown user, role or environment is a 404; adding an assignment already held changes nothing
     * and leaves {@code updatedAt} alone.
     *
     * @param userId user identifier
     * @param roleId role identifier
     * @param environmentId environment identifier
     * @return the user with its current assignments
     */
    public Mono<User> addAssignment(UUID userId, UUID roleId, UUID environmentId) {
        return Mono.defer(() -> transactionalOperator.transactional(lockUser(userId)
                .then(Mono.defer(() -> roleRepository.lockSharedById(roleId)
                        .switchIfEmpty(Mono.error(new RoleNotFoundException(roleId)))))
                .then(Mono.defer(() -> environmentRepository.lockAllByIdIn(List.of(environmentId)).next()
                        .switchIfEmpty(Mono.error(new EnvironmentNotFoundException(environmentId)))))
                .then(Mono.defer(() -> assignmentWriter.insert(userId, roleId, environmentId)
                        .onErrorMap(AssignmentForeignKey::isUserViolation, e -> new UserNotFoundException(userId))
                        .onErrorMap(AssignmentForeignKey::isRoleViolation, e -> new RoleNotFoundException(roleId))
                        .onErrorMap(AssignmentForeignKey::isEnvironmentViolation,
                                e -> new EnvironmentNotFoundException(environmentId))))
                .flatMap(rows -> rows > 0 ? touch(userId) : Mono.just(0L))
                .then(Mono.defer(() -> get(userId)))));
    }

    /**
     * Removes one assignment in one transaction. The user must exist, and the role and the environment must exist
     * too (404 otherwise); removing an assignment the user does not hold changes nothing and leaves
     * {@code updatedAt} alone. No other assignment is touched.
     *
     * @param userId user identifier
     * @param roleId role identifier
     * @param environmentId environment identifier
     * @return the user with its current assignments
     */
    public Mono<User> removeAssignment(UUID userId, UUID roleId, UUID environmentId) {
        return Mono.defer(() -> transactionalOperator.transactional(lockUser(userId)
                .then(Mono.defer(() -> roleRepository.existsById(roleId)
                        .filter(exists -> exists)
                        .switchIfEmpty(Mono.error(new RoleNotFoundException(roleId)))))
                .then(Mono.defer(() -> environmentRepository.existsById(environmentId)
                        .filter(exists -> exists)
                        .switchIfEmpty(Mono.error(new EnvironmentNotFoundException(environmentId)))))
                .then(Mono.defer(() -> assignmentWriter.delete(userId, roleId, environmentId)))
                .flatMap(rows -> rows > 0 ? touch(userId) : Mono.just(0L))
                .then(Mono.defer(() -> get(userId)))));
    }

    /** Locks the user row until the surrounding transaction ends; an unknown user is refused here. */
    private Mono<Object> lockUser(UUID userId) {
        return userRepository.lockById(userId)
                .switchIfEmpty(Mono.error(new UserNotFoundException(userId)))
                .cast(Object.class);
    }

    /** Sets the update time of the user after an assignment changed. */
    private Mono<Long> touch(UUID userId) {
        return userWriter.touch(userId, Timestamps.nowMicros(clock));
    }

    /**
     * Folds flattened rows into users, keeping the order in which each user first appears. A row whose assignment
     * columns are null is a user without assignments; a row whose responsibility is null is an assignment whose role
     * holds nothing on the assigned environment.
     */
    static List<User> fold(List<UserAssignmentRow> rows) {
        Map<UUID, List<UserAssignmentRow>> byUser = new LinkedHashMap<>();
        for (UserAssignmentRow row : rows) {
            byUser.computeIfAbsent(row.userId(), id -> new ArrayList<>()).add(row);
        }
        List<User> users = new ArrayList<>(byUser.size());
        for (List<UserAssignmentRow> userRows : byUser.values()) {
            UserAssignmentRow first = userRows.getFirst();
            users.add(new User(first.userId(), first.identity(), foldAssignments(userRows), first.createdAt(),
                    first.updatedAt()));
        }
        return users;
    }

    private static List<UserAssignment> foldAssignments(List<UserAssignmentRow> userRows) {
        Map<String, UserAssignmentRow> heads = new LinkedHashMap<>();
        Map<String, Set<Responsibility>> grants = new LinkedHashMap<>();
        for (UserAssignmentRow row : userRows) {
            if (row.roleId() == null) {
                continue;
            }
            String key = row.roleId() + "|" + row.environmentId();
            heads.putIfAbsent(key, row);
            Set<Responsibility> held = grants.computeIfAbsent(key, k -> EnumSet.noneOf(Responsibility.class));
            if (row.responsibility() != null) {
                held.add(Responsibility.fromName(row.responsibility()).orElseThrow(
                        () -> new IllegalStateException("Stored grant has an unknown responsibility")));
            }
        }
        List<UserAssignment> assignments = new ArrayList<>(heads.size());
        heads.forEach((key, row) -> assignments.add(new UserAssignment(row.roleId(), row.roleName(),
                row.environmentId(), row.environmentName(), grants.get(key))));
        return assignments;
    }
}
