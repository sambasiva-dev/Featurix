package io.featurix.featureflag;

import static io.featurix.featureflag.FeatureFlagSql.BOOLEAN_JSON;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.UUID;

import io.featurix.PersistenceTestApplication;
import io.featurix.environment.LiquibaseTestSupport;
import io.featurix.featureflag.repository.FeatureFlagRepository;
import io.featurix.featureflag.repository.FlagPlacement;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** WST-D-07: the placement read returns the environment and the owner, and ignores shares. */
@Tag("integration")
@SpringBootTest(classes = PersistenceTestApplication.class)
class FeatureFlagPlacementIT {

    private static PostgreSQLContainer POSTGRES;

    @Autowired
    private FeatureFlagRepository flags;

    @BeforeAll
    static void startAndMigrate() throws Exception {
        POSTGRES = LiquibaseTestSupport.startContainer();
        LiquibaseTestSupport.migrate(POSTGRES);
    }

    @DynamicPropertySource
    static void r2dbcProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.r2dbc.url", () -> "r2dbc:postgresql://" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(5432) + "/" + POSTGRES.getDatabaseName());
        registry.add("spring.r2dbc.username", POSTGRES::getUsername);
        registry.add("spring.r2dbc.password", POSTGRES::getPassword);
    }

    @BeforeEach
    void clean() throws Exception {
        new FeatureFlagSql(POSTGRES).execute("DELETE FROM feature_flags");
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    @DisplayName("WST-D-07 environment and owner returned, a share is not the owner, unknown id is empty")
    void placement() throws Exception {
        FeatureFlagSql sql = new FeatureFlagSql(POSTGRES);
        UUID payments = sql.insertWorkspace("Payments team");
        UUID search = sql.insertWorkspace("Search team");
        UUID staging = sql.insertEnvironment("Staging");
        UUID flag = UUID.randomUUID();
        sql.insertFlagIn(flag, payments, staging, "PAY-API", "d", "BOOLEAN", BOOLEAN_JSON);
        sql.execute("INSERT INTO feature_flag_shares (feature_flag_id, workspace_id, position) VALUES ('" + flag + "', '"
                + search + "', 0)");

        FlagPlacement placement = flags.findPlacementById(flag).block();

        assertEquals(staging, placement.environmentId());
        assertEquals(payments, placement.workspaceId());
        assertNull(flags.findPlacementById(UUID.randomUUID()).block());
    }
}
