package io.featurix.featureflag;

import static io.featurix.featureflag.FeatureFlagSql.BOOLEAN_JSON;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.UUID;

import io.featurix.environment.LiquibaseTestSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Pins a designed gap. The database has no backstop for a shared-in name clash: a workspace that owns a name can be
 * given a share of another workspace's flag with the same name, and the database accepts it. The service check is the
 * only guard (design D3). If a database backstop is added later, this test changes with it.
 */
@Tag("integration")
class FeatureFlagKeyIT {

    private static PostgreSQLContainer container;
    private FeatureFlagSql sql;

    @BeforeAll
    static void startDatabase() {
        container = LiquibaseTestSupport.startContainer();
    }

    @AfterAll
    static void stopDatabase() {
        if (container != null) {
            container.stop();
        }
    }

    @BeforeEach
    void freshDatabase() throws Exception {
        LiquibaseTestSupport.dropAll(container);
        LiquibaseTestSupport.migrate(container);
        sql = new FeatureFlagSql(container);
    }

    /** PIT-KEY-01: the database accepts a share that clashes with a name the target owns. */
    @Test
    void databaseAcceptsASharedInNameThatClashesWithAnOwnedName() throws Exception {
        UUID payments = sql.insertWorkspace("Payments team");
        UUID search = sql.insertWorkspace("Search team");
        UUID owned = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        sql.insertFlag(owned, payments, "NAME", "Owned in Payments", "BOOLEAN", BOOLEAN_JSON);
        sql.insertFlag(other, search, "NAME", "Owned in Search", "BOOLEAN", BOOLEAN_JSON);

        sql.insertShare(other, payments, 0);

        assertEquals(List.of(other + ":" + payments), sql.rows(
                "SELECT feature_flag_id || ':' || workspace_id FROM feature_flag_shares"));
        assertEquals(2L, sql.count("SELECT count(*) FROM feature_flags WHERE name = 'NAME'"));
    }
}
