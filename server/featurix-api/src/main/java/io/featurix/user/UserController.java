package io.featurix.user;

import java.net.URI;
import java.util.UUID;

import io.featurix.user.model.UserAssignmentResponse;
import io.featurix.user.model.UserRequest;
import io.featurix.user.model.UserResponse;
import io.featurix.user.service.UserService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * HTTP endpoints for users under {@code /api/v1/users}. Controllers only translate HTTP to service calls. Access
 * rules are enforced earlier, in the security filter chain. Users have no version, so no {@code ETag} is returned and
 * {@code If-Match} is not read.
 */
@RestController
@RequestMapping("/api/v1/users")
public class UserController {

    private static final String RESOURCE_PATH = "/api/v1/users/";

    private final UserService userService;
    private final UserMapper userMapper;

    /**
     * Creates the controller.
     *
     * @param userService user use-case service
     * @param userMapper response mapper
     */
    public UserController(UserService userService, UserMapper userMapper) {
        this.userService = userService;
        this.userMapper = userMapper;
    }

    /**
     * Lists all users ordered by identity ignoring case.
     *
     * @return user responses
     */
    @GetMapping
    public Flux<UserResponse> list() {
        return userService.list().map(userMapper::toResponse);
    }

    /**
     * Registers a user with no assignments.
     *
     * @param request validated registration request
     * @return 201 response with a location header
     */
    @PostMapping
    public Mono<ResponseEntity<UserResponse>> create(@Valid @RequestBody UserRequest request) {
        return userService.create(request)
                .map(created -> ResponseEntity.created(URI.create(RESOURCE_PATH + created.id()))
                        .body(userMapper.toResponse(created)));
    }

    /**
     * Retrieves one user.
     *
     * @param userId user identifier
     * @return 200 response
     */
    @GetMapping("/{userId}")
    public Mono<ResponseEntity<UserResponse>> get(@PathVariable UUID userId) {
        return userService.get(userId).map(user -> ResponseEntity.ok(userMapper.toResponse(user)));
    }

    /**
     * Deletes a user together with its assignments.
     *
     * @param userId user identifier
     * @return 204 empty response
     */
    @DeleteMapping("/{userId}")
    public Mono<ResponseEntity<Void>> delete(@PathVariable UUID userId) {
        return userService.delete(userId).thenReturn(ResponseEntity.noContent().build());
    }

    /**
     * Lists the assignments of one user.
     *
     * @param userId user identifier
     * @return assignment responses in the order of the user body
     */
    @GetMapping("/{userId}/assignments")
    public Flux<UserAssignmentResponse> listAssignments(@PathVariable UUID userId) {
        return userService.listAssignments(userId).map(userMapper::toAssignment);
    }

    /**
     * Adds one assignment. Adding an assignment the user already holds changes nothing.
     *
     * @param userId user identifier
     * @param roleId role identifier
     * @param environmentId environment identifier
     * @return 200 response with the user
     */
    @PutMapping("/{userId}/assignments/{roleId}/environments/{environmentId}")
    public Mono<ResponseEntity<UserResponse>> addAssignment(@PathVariable UUID userId, @PathVariable UUID roleId,
            @PathVariable UUID environmentId) {
        return userService.addAssignment(userId, roleId, environmentId)
                .map(user -> ResponseEntity.ok(userMapper.toResponse(user)));
    }

    /**
     * Removes one assignment. Removing an assignment the user does not hold changes nothing.
     *
     * @param userId user identifier
     * @param roleId role identifier
     * @param environmentId environment identifier
     * @return 200 response with the user
     */
    @DeleteMapping("/{userId}/assignments/{roleId}/environments/{environmentId}")
    public Mono<ResponseEntity<UserResponse>> removeAssignment(@PathVariable UUID userId, @PathVariable UUID roleId,
            @PathVariable UUID environmentId) {
        return userService.removeAssignment(userId, roleId, environmentId)
                .map(user -> ResponseEntity.ok(userMapper.toResponse(user)));
    }
}
