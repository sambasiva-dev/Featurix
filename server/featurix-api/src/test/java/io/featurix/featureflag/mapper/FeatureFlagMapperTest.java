package io.featurix.featureflag.mapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import io.featurix.core.featureflag.FeatureFlag;
import io.featurix.featureflag.dto.FeatureFlagResponse;
import io.featurix.featureflag.repository.FeatureFlagRow;
import io.featurix.featureflag.service.StoredFeatureFlag;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class FeatureFlagMapperTest {

    private static final Instant CREATED = Instant.parse("2026-12-28T10:00:00Z");
    private static final Instant UPDATED = Instant.parse("2026-12-28T11:00:00Z");
    private static final UUID FLAG_A = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID FLAG_B = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final UUID OWNER = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID ENV = UUID.fromString("66666666-6666-6666-6666-666666666666");
    private static final UUID SEARCH = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID BILLING = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final FeatureFlagMapper mapper = new FeatureFlagMapperImpl();

    /**
     * MAP-01: rows of one flag are grouped even when another flag's row sits between them, and the shares of each flag
     * come out in position order, not row order.
     */
    @Test
    void rowsAreGroupedByFlagAndSharesFollowPosition() {
        List<FeatureFlagRow> rows = List.of(
                row(FLAG_A, "ALPHA-FLAG", SEARCH, 1),
                row(FLAG_B, "BETA-FLAG", null, null),
                row(FLAG_A, "ALPHA-FLAG", OWNER, 0));

        List<FeatureFlagResponse> responses = mapper.toResponses(rows);

        assertEquals(2, responses.size());
        assertEquals(FLAG_A, responses.get(0).id());
        assertEquals(List.of(OWNER, SEARCH), responses.get(0).sharedWorkspaces());
        assertEquals(FLAG_B, responses.get(1).id());
        assertEquals(List.of(), responses.get(1).sharedWorkspaces());
    }

    /**
     * MAP-02: the response has exactly the eleven properties, with no version, and the value is a parsed tree rather than
     * text.
     */
    @Test
    void storedFlagMapsToExactlyTheElevenPropertiesWithTheValueAsATree() {
        FeatureFlag flag = FeatureFlag.fromJson(JSON.readTree("{\"name\":\"payments-api\","
                + "\"description\":\"Payments API toggle\",\"workspaceId\":\"" + OWNER + "\",\"environmentId\":\"" + ENV + "\","
                + "\"sharedWorkspaces\":[\"" + SEARCH + "\"],\"type\":\"BOOLEAN\",\"value\":{\"enabled\":true},"
                + "\"status\":true}"));
        StoredFeatureFlag stored = new StoredFeatureFlag(FLAG_A, flag, "Dev", 3L, CREATED, UPDATED);

        FeatureFlagResponse response = mapper.toResponse(stored);

        assertEquals(List.of("id", "name", "description", "workspaceId", "environment", "sharedWorkspaces", "type", "value",
                "status", "createdAt", "updatedAt"), componentNames(FeatureFlagResponse.class));
        assertEquals(FLAG_A, response.id());
        assertEquals("PAYMENTS-API", response.name());
        assertEquals("Payments API toggle", response.description());
        assertEquals(OWNER, response.workspaceId());
        assertEquals(ENV, response.environment().id());
        assertEquals("Dev", response.environment().name());
        assertEquals(List.of(SEARCH), response.sharedWorkspaces());
        assertEquals("BOOLEAN", response.type());
        assertEquals(JSON.readTree("{\"enabled\":true}"), response.value());
        assertTrue(response.status());
        assertEquals(CREATED, response.createdAt());
        assertEquals(UPDATED, response.updatedAt());
    }

    private static FeatureFlagRow row(UUID id, String name, UUID sharedWorkspace, Integer position) {
        return new FeatureFlagRow(id, OWNER, ENV, "Dev", name, "description", "BOOLEAN",
                Json.of("{\"enabled\": true}"), false, 1L, CREATED, UPDATED, sharedWorkspace, position);
    }

    private static List<String> componentNames(Class<?> type) {
        return Arrays.stream(type.getRecordComponents()).map(component -> component.getName()).toList();
    }
}
