package io.featurix.featureflag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import io.featurix.PersistenceTestApplication;
import io.featurix.environment.LiquibaseTestSupport;
import io.featurix.featureflag.repository.FeatureFlagEntity;
import io.featurix.featureflag.repository.FeatureFlagRepository;
import io.featurix.featureflag.repository.FeatureFlagShareWriter;
import io.featurix.workspace.entity.WorkspaceEntity;
import io.featurix.workspace.repository.WorkspaceRepository;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Checks the feature flag entity and the share writer against the migrated schema: the {@code @Version} save rules,
 * and the order of the share rows the writer replaces.
 */
@Tag("integration")
@SpringBootTest(classes = PersistenceTestApplication.class)
class FeatureFlagRepositoryIT {

    private static final Instant TIME = Instant.parse("2026-12-28T10:00:00Z");
    private static final String BOOLEAN_TRUE = "{\"enabled\": true}";

    private static PostgreSQLContainer container;

    @Autowired
    private FeatureFlagRepository flags;

    @Autowired
    private DatabaseClient databaseClient;

    @Autowired
    private WorkspaceRepository workspaces;

    private FeatureFlagSql sql;
    private FeatureFlagShareWriter shares;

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
        sql.ensureDev();
        sql.execute("TRUNCATE TABLE workspaces CASCADE");
        shares = new FeatureFlagShareWriter(databaseClient);
    }

    @AfterAll
    static void stopDatabase() {
        if (container != null) {
            container.stop();
        }
    }

    /**
     * PIT-REPO-01: a create is version 1, an update through the same entity is version 2, and a save with the old
     * version fails with an optimistic locking error and leaves the row unchanged.
     */
    @Test
    void saveInsertsAtVersionOneUpdatesToVersionTwoAndRefusesAStaleVersion() throws Exception {
        UUID workspace = sql.insertWorkspace("Payments team");
        UUID id = UUID.randomUUID();

        FeatureFlagEntity created = flags.save(flag(id, workspace, "Payments API toggle", BOOLEAN_TRUE, false, 0L))
                .block();
        assertEquals(1L, created.version());

        FeatureFlagEntity updated = flags.save(flag(id, workspace, "Payments API toggle", "{\"enabled\": false}",
                true, created.version())).block();
        assertEquals(2L, updated.version());
        assertEquals(List.of("2"), sql.rows("SELECT CAST(version AS text) FROM feature_flags WHERE id = '" + id + "'"));

        assertThrows(OptimisticLockingFailureException.class, () -> flags.save(flag(id, workspace, "Stale write",
                BOOLEAN_TRUE, false, created.version())).block());
        assertEquals(List.of("Payments API toggle"), sql.rows(
                "SELECT description FROM feature_flags WHERE id = '" + id + "'"));
    }

    /**
     * PIT-REPO-02: the share writer stores the submitted order as positions 0 and 1, replaces the whole list when it
     * runs again with the same workspaces, and removes every share for an empty list.
     */
    @Test
    void shareWriterKeepsSubmittedOrderAndReplacesTheWholeList() throws Exception {
        UUID payments = sql.insertWorkspace("Payments team");
        UUID search = sql.insertWorkspace("Search team");
        UUID billing = sql.insertWorkspace("Billing team");
        UUID id = UUID.randomUUID();
        flags.save(flag(id, payments, "Payments API toggle", BOOLEAN_TRUE, false, 0L)).block();

        shares.replace(id, List.of(search, billing)).block();
        assertEquals(List.of(search + ":0", billing + ":1"), sharesOf(id));

        shares.replace(id, List.of(billing, search)).block();
        assertEquals(List.of(billing + ":0", search + ":1"), sharesOf(id));

        shares.replace(id, List.of()).block();
        assertEquals(List.of(), sharesOf(id));
    }

    /**
     * PIT-NAMES-01: the names a workspace uses are the names it owns and the names shared into it, in C-collation order,
     * with each name once. The database accepts a shared-in name that clashes with an owned one (PIT-KEY-01), so the
     * clash below makes the no-duplicate rule visible.
     */
    @Test
    void namesUsingAWorkspaceAreOwnedAndSharedInOnceEachInCollationOrder() throws Exception {
        UUID payments = sql.insertWorkspace("Payments team");
        UUID search = sql.insertWorkspace("Search team");
        sql.insertFlag(UUID.randomUUID(), payments, "B-FLAG", "Owned", "BOOLEAN", BOOLEAN_TRUE);
        UUID sharedA = UUID.randomUUID();
        UUID sharedB = UUID.randomUUID();
        sql.insertFlag(sharedA, search, "A-FLAG", "Shared in", "BOOLEAN", BOOLEAN_TRUE);
        sql.insertFlag(sharedB, search, "B-FLAG", "Shared in, same name as an owned flag", "BOOLEAN", BOOLEAN_TRUE);
        sql.insertShare(sharedA, payments, 0);
        sql.insertShare(sharedB, payments, 1);

        assertEquals(List.of("A-FLAG:Dev", "B-FLAG:Dev"), flags.findUsageOfWorkspace(payments)
                .map(usage -> usage.name() + ":" + usage.qualifier()).collectList().block());
    }

    /** PIT-LIST-03: the case-insensitive workspace lookup finds the workspace by a name in another letter case. */
    @Test
    void findByNameLowerFindsTheWorkspaceIgnoringLetterCase() throws Exception {
        UUID payments = sql.insertWorkspace("Payments team");

        WorkspaceEntity found = workspaces.findByNameLower("PAYMENTS TEAM").block();

        assertEquals(payments, found.id());
        assertEquals("Payments team", found.name());
    }

    /**
     * Extra, outside the test plan: the workspace lock returns the locked rows in identifier order. Identifier order is
     * the byte order PostgreSQL uses for uuid, which is the order of the canonical lowercase text.
     */
    @Test
    void lockAllByIdInReturnsTheRowsInIdentifierOrder() throws Exception {
        UUID alpha = sql.insertWorkspace("Alpha team");
        UUID beta = sql.insertWorkspace("Beta team");

        List<String> locked = workspaces.lockAllByIdIn(List.of(beta, alpha))
                .map(workspace -> workspace.id().toString())
                .collectList()
                .block();

        assertEquals(Stream.of(alpha, beta).map(UUID::toString).sorted().toList(), locked);
    }

    private List<String> sharesOf(UUID flag) throws Exception {
        return sql.rows("SELECT workspace_id || ':' || position FROM feature_flag_shares WHERE feature_flag_id = '"
                + flag + "' ORDER BY position");
    }

    private static FeatureFlagEntity flag(UUID id, UUID workspace, String description, String valueJson,
            boolean status, long version) {
        return new FeatureFlagEntity(id, workspace, UUID.fromString(FeatureFlagSql.DEV_ID), "PAYMENTS-API", description, "BOOLEAN", Json.of(valueJson),
                status, TIME, TIME, version);
    }
}
