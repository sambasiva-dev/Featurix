package io.featurix.featureflag.mapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.featurix.featureflag.dto.FeatureFlagResponse;
import io.featurix.featureflag.dto.FlagEnvironmentResponse;
import io.featurix.featureflag.repository.FeatureFlagRow;
import io.featurix.featureflag.service.StoredFeatureFlag;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.ReportingPolicy;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Maps stored feature flags to their HTTP representation. MapStruct generates the single-flag mapping; the flat rows of
 * a list are grouped by flag identifier here, with each flag's shares kept in position order. An unmapped target
 * property fails the build.
 */
@Mapper(componentModel = MappingConstants.ComponentModel.SPRING, unmappedTargetPolicy = ReportingPolicy.ERROR)
public abstract class FeatureFlagMapper {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Maps one stored feature flag. The version is not part of the body.
     *
     * @param stored the stored feature flag
     * @return response representation
     */
    @Mapping(target = "id", source = "id")
    @Mapping(target = "name", source = "flag.name")
    @Mapping(target = "description", source = "flag.description")
    @Mapping(target = "workspaceId", source = "flag.workspaceId")
    @Mapping(target = "environment", expression = "java(new FlagEnvironmentResponse(stored.flag().environmentId(), "
            + "stored.environmentName()))")
    @Mapping(target = "sharedWorkspaces", source = "flag.sharedWorkspaces")
    @Mapping(target = "type", expression = "java(stored.flag().type().wireName())")
    @Mapping(target = "value", expression = "java(stored.flag().value().node())")
    @Mapping(target = "status", source = "flag.status")
    @Mapping(target = "createdAt", source = "createdAt")
    @Mapping(target = "updatedAt", source = "updatedAt")
    public abstract FeatureFlagResponse toResponse(StoredFeatureFlag stored);

    /**
     * Groups flat rows by flag identifier, keeping the order of the flags and, within a flag, the order of the shares by
     * position.
     *
     * @param rows flat rows, one per flag and share; a flag with no shares has one row with empty share columns
     * @return one response per flag, in row order
     */
    public List<FeatureFlagResponse> toResponses(List<FeatureFlagRow> rows) {
        Map<UUID, List<FeatureFlagRow>> byFlag = new LinkedHashMap<>();
        for (FeatureFlagRow row : rows) {
            byFlag.computeIfAbsent(row.id(), id -> new ArrayList<>()).add(row);
        }
        List<FeatureFlagResponse> responses = new ArrayList<>(byFlag.size());
        for (List<FeatureFlagRow> group : byFlag.values()) {
            responses.add(toRowResponse(group));
        }
        return responses;
    }

    private static FeatureFlagResponse toRowResponse(List<FeatureFlagRow> group) {
        FeatureFlagRow first = group.get(0);
        List<UUID> shares = new ArrayList<>();
        group.stream()
                .filter(row -> row.sharedWorkspaceId() != null)
                .sorted((left, right) -> Integer.compare(left.sharePosition(), right.sharePosition()))
                .forEach(row -> shares.add(row.sharedWorkspaceId()));
        JsonNode value = MAPPER.readTree(first.value().asString());
        return new FeatureFlagResponse(first.id(), first.name(), first.description(), first.workspaceId(),
                new FlagEnvironmentResponse(first.environmentId(), first.environmentName()), shares,
                first.type(), value, first.status(), first.createdAt(), first.updatedAt());
    }
}
