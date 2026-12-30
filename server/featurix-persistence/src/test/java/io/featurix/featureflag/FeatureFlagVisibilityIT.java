package io.featurix.featureflag;

import static io.featurix.featureflag.FeatureFlagSql.BOOLEAN_JSON;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.UUID;

import io.featurix.PersistenceTestApplication;
import io.featurix.environment.LiquibaseTestSupport;
import io.featurix.featureflag.repository.FeatureFlagRepository;
import io.featurix.featureflag.repository.VisibleFlag;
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
 * Checks the visible-name query (design D3) against the migrated schema. A flag holds a name in a workspace's view when
 * the workspace owns it or it is shared into the workspace; the flag being written is excluded by identifier.
 */
@Tag("integration")
@SpringBootTest(classes = PersistenceTestApplication.class)
class FeatureFlagVisibilityIT {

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

    /** PIT-VIS-01: a target's own flag holds the name; the excluded flag is another one, so it does not hide it. */
    @Test
    void ownedNameInTheTargetIsReturned() throws Exception {
        UUID payments = sql.insertWorkspace("Payments team");
        UUID search = sql.insertWorkspace("Search team");
        UUID owned = UUID.randomUUID();
        UUID searchFlag = UUID.randomUUID();
        sql.insertFlag(owned, payments, "NAME", "Owned by Payments", "BOOLEAN", BOOLEAN_JSON);
        sql.insertFlag(searchFlag, search, "NAME", "Owned by Search", "BOOLEAN", BOOLEAN_JSON);

        assertEquals(List.of(new VisibleFlag(owned, payments, payments)), holders("NAME", searchFlag, payments));
    }

    /** PIT-VIS-02: a flag shared into the target holds the name, even though another workspace owns it. */
    @Test
    void sharedInNameIsReturned() throws Exception {
        UUID payments = sql.insertWorkspace("Payments team");
        UUID search = sql.insertWorkspace("Search team");
        UUID shared = UUID.randomUUID();
        sql.insertFlag(shared, search, "SHARED-TOGGLE", "Owned by Search", "BOOLEAN", BOOLEAN_JSON);
        sql.insertShare(shared, payments, 0);

        assertEquals(List.of(new VisibleFlag(shared, search, payments)),
                holders("SHARED-TOGGLE", UUID.randomUUID(), payments));
    }

    /** PIT-VIS-03: the flag being written never clashes with itself, even when it is shared into the target. */
    @Test
    void theExcludedFlagIsNotReturnedEvenWhenSharedIntoTheTarget() throws Exception {
        UUID payments = sql.insertWorkspace("Payments team");
        UUID billing = sql.insertWorkspace("Billing team");
        UUID flag = UUID.randomUUID();
        sql.insertFlag(flag, payments, "RATE-LIMIT", "Owned by Payments", "BOOLEAN", BOOLEAN_JSON);
        sql.insertShare(flag, billing, 0);

        assertEquals(List.of(), holders("RATE-LIMIT", flag, billing));
    }

    /** PIT-VIS-04: a name owned by a workspace outside the targets is not visible to the targets. */
    @Test
    void anotherWorkspacesNameIsNotReturned() throws Exception {
        UUID payments = sql.insertWorkspace("Payments team");
        UUID search = sql.insertWorkspace("Search team");
        sql.insertFlag(UUID.randomUUID(), search, "PAYMENTS-API", "Owned by Search", "BOOLEAN", BOOLEAN_JSON);

        assertEquals(List.of(), holders("PAYMENTS-API", UUID.randomUUID(), payments));
    }

    /**
     * PIT-VIS-05: a flag being renamed to a name that a kept share target already holds is caught by that target's view.
     */
    @Test
    void aKeptShareTargetHoldingTheNewNameIsReturned() throws Exception {
        UUID payments = sql.insertWorkspace("Payments team");
        UUID billing = sql.insertWorkspace("Billing team");
        UUID search = sql.insertWorkspace("Search team");
        UUID holding = UUID.randomUUID();
        UUID renamed = UUID.randomUUID();
        sql.insertFlag(holding, payments, "PAYMENTS-API", "Owned by Payments", "BOOLEAN", BOOLEAN_JSON);
        sql.insertShare(holding, billing, 0);
        sql.insertFlag(renamed, search, "ORDERS", "Owned by Search", "BOOLEAN", BOOLEAN_JSON);

        assertEquals(List.of(new VisibleFlag(holding, payments, billing)), holders("PAYMENTS-API", renamed, billing));
    }

    /**
     * Extra, outside the test plan: a create passes no excluded flag. A null identifier must exclude nothing, so an
     * owned name in the target is still returned.
     */
    @Test
    void aNullExcludedIdentifierExcludesNothing() throws Exception {
        UUID payments = sql.insertWorkspace("Payments team");
        UUID owned = UUID.randomUUID();
        sql.insertFlag(owned, payments, "NAME", "Owned by Payments", "BOOLEAN", BOOLEAN_JSON);

        assertEquals(List.of(new VisibleFlag(owned, payments, payments)), holders("NAME", null, payments));
    }

    private List<VisibleFlag> holders(String name, UUID excluded, UUID... targets) {
        return flags.findVisibleNameHolders(name, excluded, UUID.fromString(FeatureFlagSql.DEV_ID), List.of(targets)).collectList().block();
    }
}
