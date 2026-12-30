package io.featurix.user;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import io.featurix.environment.LiquibaseTestSupport;
import io.featurix.user.entity.AccessRow;
import io.featurix.user.entity.UserAssignmentRow;
import io.featurix.user.repository.AssignmentWriter;
import io.featurix.user.repository.UserRepository;
import io.featurix.user.repository.UserWriter;
import io.featurix.PersistenceTestApplication;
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

/**
 * Checks the user repository's access lookup and joined read against the migrated schema. Pins UAC-D-04 (the identity
 * is matched exactly) and UAC-D-10 (only the grants of the assigned environment are joined).
 */
@Tag("integration")
@SpringBootTest(classes = PersistenceTestApplication.class)
class UserAccessQueryIT {

    private static final Instant TIME = Instant.parse("2026-12-30T10:00:00Z");

    private static PostgreSQLContainer POSTGRES;

    @Autowired
    private UserRepository users;

    @Autowired
    private DatabaseClient databaseClient;

    private UserWriter userWriter;
    private AssignmentWriter assignmentWriter;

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
        userWriter = new UserWriter(databaseClient);
        assignmentWriter = new AssignmentWriter(databaseClient);
        LiquibaseTestSupport.truncateAll(POSTGRES);
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    /** UAC-D-04: the identity is compared exactly, so a different letter case finds nothing. */
    @Test
    void accessLookupMatchesTheIdentityExactlyIncludingCase() throws SQLException {
        UUID dev = insertEnvironment("Dev");
        UUID role = insertRole("Developer");
        UUID user = insertUser("u-400");
        execute("INSERT INTO role_grants VALUES ('" + role + "', 'View-Flag', '" + dev + "')");
        assignmentWriter.insert(user, role, dev).block();

        List<AccessRow> exact = users.findAccessRows("u-400").collectList().block();
        List<AccessRow> otherCase = users.findAccessRows("U-400").collectList().block();
        List<AccessRow> padded = users.findAccessRows("u-400 ").collectList().block();

        assertNotNull(exact);
        assertEquals(1, exact.size());
        assertEquals(user, exact.getFirst().userId());
        assertEquals(List.of(), otherCase);
        assertEquals(List.of(), padded);
    }

    /** UAC-D-10: grants are joined on the assignment's own environment; other environments never appear. */
    @Test
    void accessLookupReturnsOnlyTheGrantsOfTheAssignedEnvironment() throws SQLException {
        UUID dev = insertEnvironment("Dev");
        UUID test = insertEnvironment("Test");
        UUID developer = insertRole("Developer");
        UUID reader = insertRole("Reader");
        UUID user = insertUser("u-1");
        execute("INSERT INTO role_grants VALUES ('" + developer + "', 'Manage-Flag', '" + dev + "'),"
                + " ('" + developer + "', 'View-Flag', '" + dev + "'),"
                + " ('" + developer + "', 'Edit-Flag', '" + test + "')");
        assignmentWriter.insert(user, developer, dev).block();
        assignmentWriter.insert(user, reader, test).block();

        List<AccessRow> rows = users.findAccessRows("u-1").collectList().block();

        assertNotNull(rows);
        List<String> developerRows = rows.stream().filter(row -> developer.equals(row.roleId()))
                .map(row -> row.environmentId().equals(dev) + ":" + row.responsibility())
                .sorted().collect(Collectors.toList());
        assertEquals(List.of("true:Manage-Flag", "true:View-Flag"), developerRows);
        List<AccessRow> readerRows = rows.stream().filter(row -> reader.equals(row.roleId())).toList();
        assertEquals(1, readerRows.size());
        assertEquals(test, readerRows.getFirst().environmentId());
        assertNull(readerRows.getFirst().responsibility());
    }

    /** WST-D-04: direct rows carry a null workspace, team rows carry the workspace, a team-only user keeps its one direct row. */
    @Test
    void accessLookupAddsTeamRowsWithTheirWorkspace() throws SQLException {
        UUID dev = insertEnvironment("Dev");
        UUID role = insertRole("Developer");
        UUID user = insertUser("t-1");
        UUID workflow = UUID.randomUUID();
        execute("INSERT INTO workflows (id, name, description, version, created_at, updated_at) VALUES ('" + workflow
                + "', 'Release path', 'd', 1, now(), now())");
        UUID workspace = UUID.randomUUID();
        execute("INSERT INTO workspaces (id, name, description, default_workflow_id, version, created_at, updated_at)"
                + " VALUES ('" + workspace + "', 'Payments team', 'd', '" + workflow + "', 1, now(), now())");
        execute("INSERT INTO role_grants VALUES ('" + role + "', 'Edit-Flag', '" + dev + "')");
        execute("INSERT INTO workspace_team_assignments VALUES ('" + workspace + "', '" + user + "', '" + role + "', '"
                + dev + "')");

        List<AccessRow> rows = users.findAccessRows("t-1").collectList().block();

        assertNotNull(rows);
        assertEquals(2, rows.size());
        AccessRow direct = rows.stream().filter(row -> row.workspaceId() == null).findFirst().orElseThrow();
        assertNull(direct.roleId());
        assertNull(direct.environmentId());
        AccessRow team = rows.stream().filter(row -> row.workspaceId() != null).findFirst().orElseThrow();
        assertEquals(workspace, team.workspaceId());
        assertEquals(role, team.roleId());
        assertEquals(dev, team.environmentId());
        assertEquals("Edit-Flag", team.responsibility());
    }

    @Test
    void aUserWithoutAssignmentsReturnsOneRowWithNullRoleAndEnvironment() throws SQLException {
        UUID user = insertUser("lonely");

        List<AccessRow> rows = users.findAccessRows("lonely").collectList().block();

        assertNotNull(rows);
        assertEquals(1, rows.size());
        assertEquals(user, rows.getFirst().userId());
        assertNull(rows.getFirst().roleId());
        assertNull(rows.getFirst().environmentId());
        assertNull(rows.getFirst().responsibility());
    }

    @Test
    void joinedReadsAreOrderedByIdentityIgnoringCaseAndCarryCurrentNames() throws SQLException {
        UUID dev = insertEnvironment("Dev");
        UUID role = insertRole("Developer");
        insertUser("bravo");
        UUID alpha = insertUser("Alpha");
        insertUser("charlie");
        execute("INSERT INTO role_grants VALUES ('" + role + "', 'View-Flag', '" + dev + "')");
        assignmentWriter.insert(alpha, role, dev).block();
        execute("UPDATE environments SET name = 'Development' WHERE id = '" + dev + "'");

        List<UserAssignmentRow> all = users.findAllJoined().collectList().block();
        List<UserAssignmentRow> one = users.findJoinedById(alpha).collectList().block();

        assertNotNull(all);
        assertEquals(List.of("Alpha", "bravo", "charlie"), all.stream().map(UserAssignmentRow::identity).toList());
        assertNotNull(one);
        assertEquals(1, one.size());
        assertEquals("Development", one.getFirst().environmentName());
        assertEquals("Developer", one.getFirst().roleName());
        assertEquals("View-Flag", one.getFirst().responsibility());
        assertTrue(users.findJoinedById(UUID.randomUUID()).collectList().block().isEmpty());
    }

    @Test
    void writersReportChangesAndTheLockReadsTheRow() throws SQLException {
        UUID dev = insertEnvironment("Dev");
        UUID role = insertRole("Developer");
        UUID user = insertUser("u-1");

        assertEquals(1L, assignmentWriter.insert(user, role, dev).block());
        assertEquals(0L, assignmentWriter.insert(user, role, dev).block());
        assertEquals(1L, userWriter.touch(user, TIME.plusSeconds(60)).block());
        assertEquals(1L, assignmentWriter.delete(user, role, dev).block());
        assertEquals(0L, assignmentWriter.delete(user, role, dev).block());
        assertEquals("u-1", users.findById(user).block().identity());
        assertEquals(TIME.plusSeconds(60), users.findById(user).block().updatedAt());
        assertEquals(1L, users.removeById(user).block());
        assertEquals(0L, users.removeById(user).block());
    }

    private UUID insertUser(String identity) {
        UUID id = UUID.randomUUID();
        userWriter.insert(id, identity, TIME).block();
        return id;
    }

    private static UUID insertRole(String name) throws SQLException {
        UUID id = UUID.randomUUID();
        execute("INSERT INTO roles (id, name, description, version, created_at, updated_at) VALUES ('" + id + "', '"
                + name + "', 'Fixture role', 1, now(), now())");
        return id;
    }

    private static UUID insertEnvironment(String name) throws SQLException {
        UUID id = UUID.randomUUID();
        execute("INSERT INTO environments (id, name, description, version, created_at, updated_at) VALUES ('" + id
                + "', '" + name + "', 'Fixture', 1, now(), now())");
        return id;
    }

    private static void execute(String sql) throws SQLException {
        try (Connection connection = LiquibaseTestSupport.connection(POSTGRES);
                Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        }
    }
}
