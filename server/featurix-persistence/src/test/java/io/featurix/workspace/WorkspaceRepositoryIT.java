package io.featurix.workspace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import io.featurix.PersistenceTestApplication;
import io.featurix.environment.LiquibaseTestSupport;
import io.featurix.workflow.entity.WorkflowEntity;
import io.featurix.workflow.repository.WorkflowRepository;
import io.featurix.workspace.entity.WorkspaceEntity;
import io.featurix.workspace.entity.WorkspaceRow;
import io.featurix.workspace.repository.WorkspaceRepository;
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
 * Checks the workspace repository's queries against the migrated schema: the joined read, the in-use names, and the
 * shared lock on a workflow row.
 */
@Tag("integration")
@SpringBootTest(classes = PersistenceTestApplication.class)
class WorkspaceRepositoryIT {

    private static final Instant TIME = Instant.parse("2026-12-28T10:00:00Z");

    private static PostgreSQLContainer POSTGRES;

    @Autowired
    private WorkspaceRepository workspaces;

    @Autowired
    private WorkflowRepository workflows;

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
    void emptyTables() throws SQLException {
        LiquibaseTestSupport.truncateAll(POSTGRES);
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    void joinedReadReturnsTheCurrentWorkflowName() throws SQLException {
        UUID workflow = insertWorkflow("Route one");
        UUID workspace = saveWorkspace("Team alpha", workflow);

        execute("UPDATE workflows SET name = 'Route two' WHERE id = '" + workflow + "'");

        WorkspaceRow row = workspaces.findJoinedById(workspace).block();
        assertNotNull(row);
        assertEquals("Route two", row.defaultWorkflowName());
        assertEquals(workflow, row.defaultWorkflowId());
        assertEquals(1L, row.version());
    }

    @Test
    void namesUsingWorkflowAreOrderedIgnoringCase() throws SQLException {
        UUID workflow = insertWorkflow("Shared route");
        UUID other = insertWorkflow("Other route");
        saveWorkspace("beta team", workflow);
        saveWorkspace("gamma", workflow);
        saveWorkspace("Alpha team", workflow);
        saveWorkspace("Unrelated", other);

        List<String> names = workspaces.findNamesUsingWorkflow(workflow).collectList().block();

        assertEquals(List.of("Alpha team", "beta team", "gamma"), names);
    }

    @Test
    void lockByIdReturnsNothingForAnUnknownWorkflowAndOneRowForAKnownOne() throws SQLException {
        UUID known = insertWorkflow("Known route");

        WorkflowEntity locked = workflows.lockById(known).block();
        WorkflowEntity missing = workflows.lockById(UUID.randomUUID()).block();

        assertNotNull(locked);
        assertEquals("Known route", locked.name());
        assertNull(missing);
    }

    private UUID saveWorkspace(String name, UUID workflow) {
        return workspaces.save(new WorkspaceEntity(UUID.randomUUID(), name, "Fixture team", workflow, TIME, TIME, 0L))
                .block()
                .id();
    }

    private static UUID insertWorkflow(String name) throws SQLException {
        UUID id = UUID.randomUUID();
        execute("INSERT INTO workflows (id, name, description, version, created_at, updated_at) VALUES ('" + id
                + "', '" + name + "', 'Fixture route', 1, now(), now())");
        return id;
    }

    private static void execute(String sql) throws SQLException {
        try (Connection connection = LiquibaseTestSupport.connection(POSTGRES);
                Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        }
    }
}
