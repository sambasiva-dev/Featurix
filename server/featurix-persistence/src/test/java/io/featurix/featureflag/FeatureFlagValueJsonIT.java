package io.featurix.featureflag;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.SQLException;
import java.time.Instant;
import java.util.UUID;

import io.featurix.PersistenceTestApplication;
import io.featurix.environment.LiquibaseTestSupport;
import io.featurix.featureflag.repository.FeatureFlagEntity;
import io.featurix.featureflag.repository.FeatureFlagRepository;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

/**
 * Proves the R2DBC {@code Json} binding for the {@code feature_flags.value} column (design D2).
 *
 * <p>PIT-JSON-01 is the blocking gate: it uses the raw {@link DatabaseClient} with no entity, so a failure there can only
 * be the binding, not the mapping. The other tests go through {@link FeatureFlagEntity} and
 * {@link FeatureFlagRepository}. Values are compared as parsed trees, never as text, because {@code jsonb} reorders keys.
 */
@Tag("integration")
@SpringBootTest(classes = PersistenceTestApplication.class)
class FeatureFlagValueJsonIT {

    private static final Instant TIME = Instant.parse("2026-12-28T10:00:00Z");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static PostgreSQLContainer container;

    @Autowired
    private DatabaseClient databaseClient;

    @Autowired
    private FeatureFlagRepository flags;

    private FeatureFlagSql sql;

    @BeforeAll
    static void startAndMigrate() throws Exception {
        container = LiquibaseTestSupport.startContainer();
        LiquibaseTestSupport.migrate(container);
    }

    @DynamicPropertySource
    static void r2dbcProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.r2dbc.url", () -> "r2dbc:postgresql://" + container.getHost() + ":"
                + container.getMappedPort(5432) + "/" + container.getDatabaseName());
        registry.add("spring.r2dbc.username", container::getUsername);
        registry.add("spring.r2dbc.password", container::getPassword);
    }

    /**
     * Empties the workspaces, which cascades to the flags and shares. The seeded workflows stay, because each fixture
     * workspace names the seeded Standard Release as its default.
     */
    @BeforeEach
    void emptyTables() throws SQLException {
        sql = new FeatureFlagSql(container);
        sql.ensureDev();
        sql.execute("TRUNCATE TABLE workspaces CASCADE");
    }

    @AfterAll
    static void stopDatabase() {
        if (container != null) {
            container.stop();
        }
    }

    /**
     * PIT-JSON-01 (gate): an object written through {@code Json.of} reads back through {@code asString()} as the same
     * tree.
     */
    @Test
    void anObjectWrittenThroughTheJsonCodecReadsBackAsTheSameTree() throws Exception {
        UUID workspace = sql.insertWorkspace("Payments team");
        UUID flag = UUID.randomUUID();

        databaseClient.sql("""
                        INSERT INTO feature_flags (id, workspace_id, environment_id, name, description, type, value,
                                                   created_at, updated_at)
                        VALUES (:id, :workspaceId, '01a2afa5-ac00-7000-9573-f3341b7b3b4e', 'SPIKE-FLAG', 'Spike', 'BOOLEAN', :value, now(), now())
                        """)
                .bind("id", flag)
                .bind("workspaceId", workspace)
                .bind("value", Json.of("{\"enabled\":true}"))
                .then()
                .block();

        String stored = databaseClient.sql("SELECT value FROM feature_flags WHERE id = :id")
                .bind("id", flag)
                .map(row -> row.get("value", Json.class).asString())
                .one()
                .block();

        assertEquals(JSON.readTree("{\"enabled\":true}"), JSON.readTree(stored));
    }

    /** PIT-JSON-02: an update through the entity stores the new object and bumps the version to 2. */
    @Test
    void updateThroughTheEntityStoresTheNewObjectAndBumpsTheVersion() throws Exception {
        UUID workspace = sql.insertWorkspace("Payments team");
        UUID id = UUID.randomUUID();
        FeatureFlagEntity created = flags.save(flag(id, workspace, "{\"enabled\": true}", 0L)).block();

        flags.save(flag(id, workspace, "{\"enabled\": false, \"note\": \"paused\"}", created.version())).block();

        FeatureFlagEntity read = flags.findById(id).block();
        assertEquals(2L, read.version());
        assertEquals(JSON.readTree("{\"enabled\": false, \"note\": \"paused\"}"),
                JSON.readTree(read.value().asString()));
    }

    /** PIT-JSON-03: a stored object reads back as the same tree; key order is not part of the value. */
    @Test
    void anHttpHeaderObjectReadsBackAsTheSameTree() throws Exception {
        UUID workspace = sql.insertWorkspace("Payments team");
        UUID id = UUID.randomUUID();
        flags.save(flag(id, workspace, "{\"value\":\"eu\",\"name\":\"X-Region\"}", 0L)).block();

        FeatureFlagEntity read = flags.findById(id).block();

        assertEquals(JSON.readTree("{\"name\":\"X-Region\",\"value\":\"eu\"}"), JSON.readTree(read.value().asString()));
    }

    /**
     * PIT-JSON-04: quotes, {@code $} and non-ASCII text in a REQUEST-BODY expression survive exactly, and the order of a
     * ROLE-BASED array is kept.
     */
    @Test
    void quotesDollarSignsNonAsciiAndArrayOrderSurviveTheRoundTrip() throws Exception {
        UUID workspace = sql.insertWorkspace("Payments team");
        UUID otherWorkspace = sql.insertWorkspace("Search team");
        UUID expressionFlag = UUID.randomUUID();
        UUID roleFlag = UUID.randomUUID();
        String expression = "{\"expression\": \"$.plan == 'pro' && $.name == \\\"caf\u00e9\\\"\"}";
        flags.save(flag(expressionFlag, workspace, expression, 0L)).block();
        // Same stored name as the first flag, in another workspace: the owned-name key is per workspace.
        flags.save(flag(roleFlag, otherWorkspace, "{\"roles\": [\"BETA_TESTER\", \"ADMIN\"]}", 0L)).block();

        String storedExpression = flags.findById(expressionFlag).block().value().asString();
        String storedRoles = flags.findById(roleFlag).block().value().asString();

        assertEquals(JSON.readTree(expression), JSON.readTree(storedExpression));
        assertEquals("$.plan == 'pro' && $.name == \"caf\u00e9\"",
                JSON.readTree(storedExpression).get("expression").asString());
        assertEquals(JSON.readTree("{\"roles\": [\"BETA_TESTER\", \"ADMIN\"]}"), JSON.readTree(storedRoles));
    }

    /**
     * PIT-JSON-05: a stored value that the API would now refuse still reads without error, because stored values are not
     * re-validated on read.
     */
    @Test
    void aRawInvalidStoredValueReadsWithoutError() throws Exception {
        UUID workspace = sql.insertWorkspace("Payments team");
        UUID id = UUID.randomUUID();
        sql.execute("INSERT INTO feature_flags (id, workspace_id, environment_id, name, description, type, value, created_at, updated_at)"
                + " VALUES ('" + id + "', '" + workspace + "', '" + FeatureFlagSql.DEV_ID + "', 'RAW-FLAG', 'Raw', 'BOOLEAN',"
                + " '{\"enabled\":\"yes\"}', now(), now())");

        FeatureFlagEntity read = flags.findById(id).block();

        assertEquals(JSON.readTree("{\"enabled\":\"yes\"}"), JSON.readTree(read.value().asString()));
    }

    private static FeatureFlagEntity flag(UUID id, UUID workspace, String valueJson, long version) {
        return new FeatureFlagEntity(id, workspace, UUID.fromString(FeatureFlagSql.DEV_ID), "PAYMENTS-API", "Payments API toggle", "BOOLEAN",
                Json.of(valueJson), false, TIME, TIME, version);
    }
}
