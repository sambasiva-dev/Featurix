package io.featurix.user;

import io.featurix.core.role.RoleGrant;
import io.featurix.core.user.User;
import io.featurix.core.user.UserAssignment;
import io.featurix.role.model.GrantEnvironmentResponse;
import io.featurix.role.model.GrantResponse;
import io.featurix.user.model.IdNameResponse;
import io.featurix.user.model.UserAssignmentResponse;
import io.featurix.user.model.UserResponse;
import org.springframework.stereotype.Component;

/**
 * Maps domain users to transport models. The assignment and grant order is already fixed by the domain {@link User}.
 */
@Component
public class UserMapper {

    /**
     * Maps a user to its HTTP representation.
     *
     * @param user domain user
     * @return response with assignments and effective grants
     */
    public UserResponse toResponse(User user) {
        return new UserResponse(user.id(), user.identity(), user.assignments().stream().map(this::toAssignment).toList(),
                user.effectiveGrants().stream().map(this::toGrant).toList(), user.createdAt(), user.updatedAt());
    }

    /**
     * Maps one assignment.
     *
     * @param assignment domain assignment
     * @return response naming role and environment by identifier and current name
     */
    public UserAssignmentResponse toAssignment(UserAssignment assignment) {
        return new UserAssignmentResponse(new IdNameResponse(assignment.roleId(), assignment.roleName()),
                new IdNameResponse(assignment.environmentId(), assignment.environmentName()));
    }

    private GrantResponse toGrant(RoleGrant grant) {
        return new GrantResponse(grant.responsibility().wireName(),
                new GrantEnvironmentResponse(grant.environmentId(), grant.environmentName()));
    }
}
