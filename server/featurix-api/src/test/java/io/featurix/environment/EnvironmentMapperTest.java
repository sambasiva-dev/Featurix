package io.featurix.environment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import io.featurix.core.environment.Environment;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import io.featurix.environment.entity.EnvironmentEntity;
import io.featurix.environment.model.EnvironmentResponse;
import org.junit.jupiter.api.Test;

class EnvironmentMapperTest {

    private final EnvironmentMapper mapper = new EnvironmentMapperImpl();

    private static final UUID ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final Instant CREATED_AT = Instant.parse("2026-12-26T00:00:00Z");
    private static final Instant UPDATED_AT = Instant.parse("2026-12-26T01:30:00Z");

    @Test
    void mapsEntityFieldsToResponsePreservingValues() {
        EnvironmentEntity entity = new EnvironmentEntity(ID, "Stage", "Staging", CREATED_AT, UPDATED_AT, 7L);

        EnvironmentResponse response = mapper.toResponse(entity);

        assertEquals(ID, response.id());
        assertEquals("Stage", response.name());
        assertEquals("Staging", response.description());
        assertEquals(CREATED_AT, response.createdAt());
        assertEquals(UPDATED_AT, response.updatedAt());
    }

    @Test
    void mapsNullableDescriptionAsNull() {
        EnvironmentEntity entity = new EnvironmentEntity(ID, "QA", null, CREATED_AT, UPDATED_AT, 1L);

        EnvironmentResponse response = mapper.toResponse(entity);

        assertNull(response.description());
        assertEquals("QA", response.name());
    }

    @Test
    void responseExposesExactlyTheFiveContractPropertiesAndExcludesVersion() {
        EnvironmentEntity entity = new EnvironmentEntity(ID, "Production", "Production", CREATED_AT, UPDATED_AT, 42L);

        EnvironmentResponse response = mapper.toResponse(entity);

        List<String> componentNames = Arrays.stream(EnvironmentResponse.class.getRecordComponents())
                .map(component -> component.getName())
                .toList();
        assertEquals(List.of("id", "name", "description", "createdAt", "updatedAt"), componentNames);
        assertFalse(componentNames.contains("version"));
    }

    @Test
    void mapsDomainEnvironmentToResponseAndExcludesVersion() {
        Environment environment = new Environment(ID, "Dev", "Development", CREATED_AT, UPDATED_AT, 9L);

        EnvironmentResponse response = mapper.toResponse(environment);

        assertEquals(ID, response.id());
        assertEquals("Dev", response.name());
        assertEquals("Development", response.description());
        assertEquals(CREATED_AT, response.createdAt());
        assertEquals(UPDATED_AT, response.updatedAt());
    }

    @Test
    void mapsEntityToDomainIncludingVersion() {
        EnvironmentEntity entity = new EnvironmentEntity(ID, "Test", "Test", CREATED_AT, UPDATED_AT, 3L);

        Environment environment = mapper.toDomain(entity);

        assertEquals(new Environment(ID, "Test", "Test", CREATED_AT, UPDATED_AT, 3L), environment);
    }
}
