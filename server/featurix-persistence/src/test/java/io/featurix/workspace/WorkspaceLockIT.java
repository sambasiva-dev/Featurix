package io.featurix.workspace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import io.featurix.PersistenceTestApplication;
import io.featurix.environment.LiquibaseTestSupport;
import io.featurix.workspace.repository.WorkspaceRepository;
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

/** WST-D-08: the key-share workspace lock does not block flag writers and does block a delete of the row. */
@Tag("integration")
@SpringBootTest(classes = PersistenceTestApplication.class)
class WorkspaceLockIT {

    private static PostgreSQLContainer POSTGRES;

    @Autowired
    private WorkspaceRepository workspaces;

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
        LiquibaseTestSupport.truncateAll(POSTGRES);
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    private UUID workspace() throws Exception {
        UUID workflow = UUID.randomUUID();
        UUID id = UUID.randomUUID();
        try (Connection c = LiquibaseTestSupport.connection(POSTGRES); Statement s = c.createStatement()) {
            s.executeUpdate("INSERT INTO workflows (id, name, description, version, created_at, updated_at) VALUES ('"
                    + workflow + "', 'Release path', 'd', 1, now(), now())");
            s.executeUpdate("INSERT INTO workspaces (id, name, description, default_workflow_id, version, created_at,"
                    + " updated_at) VALUES ('" + id + "', 'Payments team', 'd', '" + workflow + "', 1, now(), now())");
        }
        return id;
    }

    @Test
    @DisplayName("WST-D-08 lockSharedById returns the row and does not block lockAllByIdIn")
    void sharedLockDoesNotBlockTheFlagWriterLock() throws Exception {
        UUID id = workspace();
        try (Connection holder = LiquibaseTestSupport.connection(POSTGRES)) {
            holder.setAutoCommit(false);
            try (Statement s = holder.createStatement()) {
                s.execute("SELECT * FROM workspaces WHERE id = '" + id + "' FOR KEY SHARE");
            }

            assertNotNull(workspaces.lockSharedById(id).block(Duration.ofSeconds(5)));
            assertEquals(1, workspaces.lockAllByIdIn(List.of(id)).collectList().block(Duration.ofSeconds(5)).size());
            assertEquals(null, workspaces.lockSharedById(UUID.randomUUID()).block(Duration.ofSeconds(5)));
            holder.rollback();
        }
    }

    @Test
    @DisplayName("WST-D-08 a workspace DELETE waits for a held key-share lock")
    void deleteWaitsForTheSharedLock() throws Exception {
        UUID id = workspace();
        try (Connection holder = LiquibaseTestSupport.connection(POSTGRES)) {
            holder.setAutoCommit(false);
            try (Statement s = holder.createStatement()) {
                s.execute("SELECT * FROM workspaces WHERE id = '" + id + "' FOR KEY SHARE");
            }
            CompletableFuture<Integer> delete = CompletableFuture.supplyAsync(() -> {
                try (Connection c = LiquibaseTestSupport.connection(POSTGRES); Statement s = c.createStatement()) {
                    return s.executeUpdate("DELETE FROM workspaces WHERE id = '" + id + "'");
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            assertTrue(awaitLockWaiter(), "the delete never waited on the lock");
            assertFalse(delete.isDone());

            holder.commit();

            assertEquals(1, delete.get(10, java.util.concurrent.TimeUnit.SECONDS));
        }
    }

    private static boolean awaitLockWaiter() throws Exception {
        for (int i = 0; i < 100; i++) {
            try (Connection c = LiquibaseTestSupport.connection(POSTGRES); Statement s = c.createStatement();
                    ResultSet rs = s.executeQuery("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'"
                            + " AND query LIKE 'DELETE FROM workspaces%'")) {
                rs.next();
                if (rs.getLong(1) > 0) {
                    return true;
                }
            }
            Thread.sleep(100);
        }
        return false;
    }
}
