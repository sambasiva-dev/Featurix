package io.featurix.workspace;

import io.featurix.core.workspace.DefaultWorkflow;
import io.featurix.core.workspace.Workspace;
import io.featurix.workspace.model.DefaultWorkflowResponse;
import io.featurix.workspace.model.WorkspaceResponse;
import org.mapstruct.Mapper;
import org.mapstruct.MappingConstants;
import org.mapstruct.ReportingPolicy;

/**
 * Maps domain workspaces to transport models. MapStruct generates the implementation; an unmapped target property
 * fails the build.
 */
@Mapper(componentModel = MappingConstants.ComponentModel.SPRING, unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface WorkspaceMapper {

    /**
     * Maps a domain workspace to the HTTP representation, excluding the concurrency version.
     *
     * @param workspace domain workspace
     * @return response representation
     */
    WorkspaceResponse toResponse(Workspace workspace);

    /**
     * Maps the default workflow of a workspace.
     *
     * @param defaultWorkflow domain default workflow
     * @return response representation
     */
    DefaultWorkflowResponse toDefaultWorkflowResponse(DefaultWorkflow defaultWorkflow);
}
