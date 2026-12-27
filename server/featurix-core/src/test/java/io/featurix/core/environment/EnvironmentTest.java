package io.featurix.core.environment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class EnvironmentTest {

    private static final UUID ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final Instant CREATED_AT = Instant.parse("2026-12-26T00:00:00Z");
    private static final Instant UPDATED_AT = Instant.parse("2026-12-26T01:00:00Z");

    @Test
    void exposesAllRecordComponents() {
        Environment environment = new Environment(ID, "Dev", "Development", CREATED_AT, UPDATED_AT, 3L);

        assertEquals(ID, environment.id());
        assertEquals("Dev", environment.name());
        assertEquals("Development", environment.description());
        assertEquals(CREATED_AT, environment.createdAt());
        assertEquals(UPDATED_AT, environment.updatedAt());
        assertEquals(3L, environment.version());
    }

    @Test
    void allowsNullableDescription() {
        Environment environment = new Environment(ID, "Dev", null, CREATED_AT, UPDATED_AT, 1L);

        assertNull(environment.description());
    }

    @Test
    void implementsValueEquality() {
        Environment first = new Environment(ID, "Dev", "Development", CREATED_AT, UPDATED_AT, 1L);
        Environment same = new Environment(ID, "Dev", "Development", CREATED_AT, UPDATED_AT, 1L);
        Environment different = new Environment(ID, "Dev", "Development", CREATED_AT, UPDATED_AT, 2L);

        assertEquals(first, same);
        assertEquals(first.hashCode(), same.hashCode());
        assertNotEquals(first, different);
    }
}
