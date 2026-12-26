package io.featurix.environment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Tag("integration")
class LiquibaseMigrationIT {

    private static final Instant SEED_TIMESTAMP = Instant.parse("2026-12-26T00:00:00Z");

    private static PostgreSQLContainer container;

    @BeforeAll
    static void startDatabaseAndMigrate() throws Exception {
        container = LiquibaseTestSupport.startContainer();
        LiquibaseTestSupport.migrate(container);
    }

    @AfterAll
    static void stopDatabase() {
        if (container != null) {
            container.stop();
        }
    }

    @Test
    void freshMigrationCreatesSchemaAndNamedUniqueConstraint() throws Exception {
        Map<String, ColumnDefinition> columns = new LinkedHashMap<>();
        try (Connection connection = LiquibaseTestSupport.connection(container);
                PreparedStatement statement = connection.prepareStatement("""
                        SELECT column_name, data_type, character_maximum_length, is_nullable, column_default
                        FROM information_schema.columns
                        WHERE table_schema = 'public' AND table_name = 'environments'
                        ORDER BY ordinal_position
                        """);
                ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                columns.put(rows.getString("column_name"), new ColumnDefinition(
                        rows.getString("data_type"),
                        rows.getObject("character_maximum_length", Integer.class),
                        rows.getString("is_nullable"),
                        rows.getString("column_default")));
            }
        }

        assertEquals(6, columns.size());
        assertEquals(new ColumnDefinition("uuid", null, "NO", null), columns.get("id"));
        assertEquals(new ColumnDefinition("character varying", 36, "NO", null), columns.get("name"));
        assertEquals(new ColumnDefinition("character varying", 500, "YES", null), columns.get("description"));
        assertEquals(new ColumnDefinition("bigint", null, "NO", "1"), columns.get("version"));
        assertEquals(new ColumnDefinition("timestamp with time zone", null, "NO", null), columns.get("created_at"));
        assertEquals(new ColumnDefinition("timestamp with time zone", null, "NO", null), columns.get("updated_at"));

        try (Connection connection = LiquibaseTestSupport.connection(container);
                PreparedStatement statement = connection.prepareStatement("""
                        SELECT constraint_type FROM information_schema.table_constraints
                        WHERE table_schema = 'public' AND table_name = 'environments'
                          AND constraint_name = 'ux_environments_name'
                        """);
                ResultSet rows = statement.executeQuery()) {
            assertTrue(rows.next(), "expected unique constraint ux_environments_name");
            assertEquals("UNIQUE", rows.getString("constraint_type"));
            assertFalse(rows.next());
        }

        try (Connection connection = LiquibaseTestSupport.connection(container);
                PreparedStatement statement = connection.prepareStatement("""
                        SELECT kcu.column_name, tc.constraint_type
                        FROM information_schema.table_constraints tc
                        JOIN information_schema.key_column_usage kcu
                          ON tc.constraint_name = kcu.constraint_name AND tc.table_schema = kcu.table_schema
                        WHERE tc.table_schema = 'public' AND tc.table_name = 'environments'
                          AND tc.constraint_type = 'PRIMARY KEY'
                        """);
                ResultSet rows = statement.executeQuery()) {
            assertTrue(rows.next(), "expected primary key on environments");
            assertEquals("id", rows.getString("column_name"));
            assertEquals("PRIMARY KEY", rows.getString("constraint_type"));
        }
    }

    @Test
    void freshMigrationSeedsExactlyFourDeterministicRows() throws Exception {
        Map<String, SeedRow> rowsByName = new LinkedHashMap<>();
        try (Connection connection = LiquibaseTestSupport.connection(container);
                PreparedStatement statement = connection.prepareStatement("""
                        SELECT id, name, description, version, created_at, updated_at
                        FROM environments
                        ORDER BY name
                        """);
                ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                SeedRow row = new SeedRow(
                        rows.getObject("id", UUID.class),
                        rows.getString("name"),
                        rows.getString("description"),
                        rows.getLong("version"),
                        rows.getTimestamp("created_at").toInstant(),
                        rows.getTimestamp("updated_at").toInstant());
                rowsByName.put(row.name(), row);
            }
        }

        assertEquals(4, rowsByName.size());
        assertEquals(java.util.List.of("Dev", "Production", "Stage", "Test"), rowsByName.keySet().stream().toList());
        assertEquals(new SeedRow(UUID.fromString("01a2afa5-ac00-7000-9573-f3341b7b3b4e"), "Dev",
                "Development", 1L, SEED_TIMESTAMP, SEED_TIMESTAMP), rowsByName.get("Dev"));
        assertEquals(new SeedRow(UUID.fromString("01a2afa5-ac00-7003-84c3-8b15867ab5b4"), "Production",
                "Production", 1L, SEED_TIMESTAMP, SEED_TIMESTAMP), rowsByName.get("Production"));
        assertEquals(new SeedRow(UUID.fromString("01a2afa5-ac00-7002-b05d-01cc00614e28"), "Stage",
                "Stage", 1L, SEED_TIMESTAMP, SEED_TIMESTAMP), rowsByName.get("Stage"));
        assertEquals(new SeedRow(UUID.fromString("01a2afa5-ac00-7001-a92d-4138eb8e064e"), "Test",
                "Test", 1L, SEED_TIMESTAMP, SEED_TIMESTAMP), rowsByName.get("Test"));
        assertEquals(4L, rowsByName.values().stream().map(SeedRow::id).distinct().count());
        for (SeedRow row : rowsByName.values()) {
            assertEquals(7, row.id().version());
            assertEquals(2, row.id().variant());
            assertEquals(SEED_TIMESTAMP.toEpochMilli(), row.id().getMostSignificantBits() >>> 16);
        }
        assertEquals(java.util.List.of("Dev", "Test", "Stage", "Production"), rowsByName.values().stream()
                .sorted(java.util.Comparator.comparing(row -> row.id().toString()))
                .map(SeedRow::name)
                .toList());
    }

    @Test
    void uniqueConstraintRejectsDuplicateName() throws Exception {
        try (Connection connection = LiquibaseTestSupport.connection(container);
                PreparedStatement statement = connection.prepareStatement("""
                        INSERT INTO environments (id, name, description, version, created_at, updated_at)
                        VALUES (?, 'Dev', 'duplicate', 1, now(), now())
                        """)) {
            statement.setObject(1, UUID.randomUUID());
            SQLException exception = assertThrows(SQLException.class, statement::executeUpdate);
            assertEquals("23505", exception.getSQLState());
        }
    }

    private record ColumnDefinition(String dataType, Integer maxLength, String nullable, String defaultValue) {
    }

    private record SeedRow(UUID id, String name, String description, long version, Instant createdAt,
            Instant updatedAt) {
    }
}
