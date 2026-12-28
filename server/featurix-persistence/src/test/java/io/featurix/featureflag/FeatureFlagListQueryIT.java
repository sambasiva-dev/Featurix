package io.featurix.featureflag;

import static io.featurix.featureflag.FeatureFlagSql.BOOLEAN_JSON;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.UUID;

import io.featurix.PersistenceTestApplication;
import io.featurix.environment.LiquibaseTestSupport;
import io.featurix.featureflag.repository.FeatureFlagRepository;
import io.featurix.featureflag.repository.FeatureFlagRow;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Checks the list query (design D8) against the migrated schema: which flags a workspace sees, the share rows joined to
 * each of them, and the order of the rows.
 */
@Tag("integration")
@SpringBootTest(classes = PersistenceTestApplication.class)
class FeatureFlagListQueryIT {

    private static PostgreSQLContainer container;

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
    void emptyTables() throws Exception {
        sql = new FeatureFlagSql(container);
        sql.execute("TRUNCATE TABLE workspaces CASCADE");
    }

    @AfterAll
    static void stopDatabase() {
        if (container != null) {
            container.stop();
        }
    }

    /**
     * PIT-LIST-01: for Payments, the owned flag and the flag shared into it are listed, with every share of the shared
     * flag in position order; the flag that Search owns and does not share into Payments is absent.
     */
    @Test
    void ownedAndSharedInFlagsAreListedWithAllTheirSharesAndNoOthers() throws Exception {
        UUID payments = sql.insertWorkspace("Payments team");
        UUID search = sql.insertWorkspace("Search team");
        UUID billing = sql.insertWorkspace("Billing team");
        UUID owned = UUID.randomUUID();
        UUID shared = UUID.randomUUID();
        sql.insertFlag(owned, payments, "PAY-API", "Owned by Payments", "BOOLEAN", BOOLEAN_JSON);
        sql.insertFlag(shared, search, "SHARED-TOGGLE", "Owned by Search", "BOOLEAN", BOOLEAN_JSON);
        sql.insertFlag(UUID.randomUUID(), search, "SEARCH-ONLY", "Owned by Search", "BOOLEAN", BOOLEAN_JSON);
        sql.insertShare(shared, payments, 0);
        sql.insertShare(shared, billing, 1);

        assertEquals(List.of(
                        "PAY-API:-:-",
                        "SHARED-TOGGLE:" + payments + ":0",
                        "SHARED-TOGGLE:" + billing + ":1"),
                describe(flags.findFlagsUsingWorkspace(payments).collectList().block()));
    }

    /**
     * PIT-LIST-02: names are listed in C-collation order. The test plan's example uses {@code AB}, which the name rule
     * refuses (3 characters at least), so this pair stands in for it. Under C, {@code A-C} sorts before {@code ABC},
     * because {@code -} sorts before {@code B}; a locale collation that ignores hyphens would give the reverse.
     */
    @Test
    void namesAreListedInCollationCOrder() throws Exception {
        UUID workspace = sql.insertWorkspace("Payments team");
        sql.insertFlag(UUID.randomUUID(), workspace, "ABC", "Second in C order", "BOOLEAN", BOOLEAN_JSON);
        sql.insertFlag(UUID.randomUUID(), workspace, "A-C", "First in C order", "BOOLEAN", BOOLEAN_JSON);

        assertEquals(List.of("A-C:-:-", "ABC:-:-"),
                describe(flags.findFlagsUsingWorkspace(workspace).collectList().block()));
    }

    /**
     * PIT-GET-01: the by-id query returns the flag with its shares in position order, one row per share. An unknown
     * identifier returns no rows.
     */
    @Test
    void byIdReturnsTheFlagWithItsSharesInPositionOrderAndNoRowsForAnUnknownId() throws Exception {
        UUID payments = sql.insertWorkspace("Payments team");
        UUID search = sql.insertWorkspace("Search team");
        UUID billing = sql.insertWorkspace("Billing team");
        UUID flag = UUID.randomUUID();
        sql.insertFlag(flag, payments, "PAY-API", "Owned by Payments", "BOOLEAN", BOOLEAN_JSON);
        sql.insertShare(flag, billing, 1);
        sql.insertShare(flag, search, 0);

        assertEquals(List.of(
                        "PAY-API:" + search + ":0",
                        "PAY-API:" + billing + ":1"),
                describe(flags.findFlagRowsById(flag).collectList().block()));
        assertEquals(List.of(), flags.findFlagRowsById(UUID.randomUUID()).collectList().block());
    }

    /** Renders each row as {@code name:sharedWorkspace:position}, with {@code -} for an empty share column. */
    private static List<String> describe(List<FeatureFlagRow> rows) {
        return rows.stream()
                .map(row -> row.name() + ":" + orDash(row.sharedWorkspaceId()) + ":" + orDash(row.sharePosition()))
                .toList();
    }

    private static String orDash(Object value) {
        return value == null ? "-" : value.toString();
    }
}
