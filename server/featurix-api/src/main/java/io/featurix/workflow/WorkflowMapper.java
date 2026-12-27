package io.featurix.workflow;

import io.featurix.core.workflow.Workflow;
import io.featurix.core.workflow.WorkflowStep;
import io.featurix.workflow.model.WorkflowResponse;
import io.featurix.workflow.model.WorkflowStepResponse;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.ReportingPolicy;

/**
 * Maps domain workflows to transport models. MapStruct generates the implementation; an unmapped target property
 * fails the build.
 */
@Mapper(componentModel = MappingConstants.ComponentModel.SPRING, unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface WorkflowMapper {

    /**
     * Maps a domain workflow to the HTTP representation, excluding the concurrency version.
     *
     * @param workflow domain workflow
     * @return response representation
     */
    WorkflowResponse toResponse(Workflow workflow);

    /**
     * Maps one domain step to its HTTP representation.
     *
     * @param step domain step
     * @return step representation
     */
    @Mapping(target = "name", source = "environmentName")
    WorkflowStepResponse toStepResponse(WorkflowStep step);
}
