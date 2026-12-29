package io.featurix.role;

import io.featurix.core.role.Role;
import io.featurix.core.role.RoleGrant;
import io.featurix.role.model.GrantEnvironmentResponse;
import io.featurix.role.model.GrantResponse;
import io.featurix.role.model.RoleResponse;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.ReportingPolicy;

/**
 * Maps domain roles to transport models. MapStruct generates the implementation; an unmapped target property fails
 * the build. The concurrency version is never mapped.
 */
@Mapper(componentModel = MappingConstants.ComponentModel.SPRING, unmappedTargetPolicy = ReportingPolicy.ERROR,
        imports = GrantEnvironmentResponse.class)
public interface RoleMapper {

    /**
     * Maps a domain role to the HTTP representation, excluding the concurrency version.
     *
     * @param role domain role
     * @return response representation with explicit and effective grants
     */
    @Mapping(target = "effectiveGrants",
            expression = "java(role.effectiveGrants().stream().map(this::toGrantResponse).toList())")
    RoleResponse toResponse(Role role);

    /**
     * Maps one grant, naming the environment by identifier and current name.
     *
     * @param grant domain grant
     * @return response representation
     */
    @Mapping(target = "responsibility", expression = "java(grant.responsibility().wireName())")
    @Mapping(target = "environment",
            expression = "java(new GrantEnvironmentResponse(grant.environmentId(), grant.environmentName()))")
    GrantResponse toGrantResponse(RoleGrant grant);
}
