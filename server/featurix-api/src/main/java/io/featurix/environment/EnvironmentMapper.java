package io.featurix.environment;

import io.featurix.core.environment.Environment;
import io.featurix.environment.entity.EnvironmentEntity;
import io.featurix.environment.model.EnvironmentResponse;
import org.mapstruct.Mapper;
import org.mapstruct.MappingConstants;
import org.mapstruct.ReportingPolicy;

/**
 * Maps environment persistence rows and domain records to transport models. MapStruct generates the implementation;
 * an unmapped target property fails the build.
 */
@Mapper(componentModel = MappingConstants.ComponentModel.SPRING, unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface EnvironmentMapper {

    /**
     * Maps a persistence row to the HTTP response representation, excluding the concurrency version.
     *
     * @param entity persistence row
     * @return response representation
     */
    EnvironmentResponse toResponse(EnvironmentEntity entity);

    /**
     * Maps a domain environment to the HTTP response representation, excluding the concurrency version.
     *
     * @param environment domain environment
     * @return response representation
     */
    EnvironmentResponse toResponse(Environment environment);

    /**
     * Maps a persistence row to the framework-free domain record.
     *
     * @param entity persistence row
     * @return domain environment
     */
    Environment toDomain(EnvironmentEntity entity);
}
