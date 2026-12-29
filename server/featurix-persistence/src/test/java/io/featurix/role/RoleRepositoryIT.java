package io.featurix.role;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import io.featurix.PersistenceTestApplication;
import io.featurix.environment.LiquibaseTestSupport;
import io.featurix.environment.entity.EnvironmentEntity;
import io.featurix.environment.repository.EnvironmentRepository;
import io.featurix.role.entity.RoleEntity;
import io.featurix.role.entity.RoleGrantRow;
import io.featurix.role.repository.RoleGrantInsert;
import io.featurix.role.repository.RoleGrantWriter;
import io.featurix.role.repository.RoleRepository;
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
 * Checks the role repository's joined read, the row lock, the environment lock-all query and the grant writer against
 * the migrated schema.
 */
@Tag("integration")
@SpringBootTest(classes = PersistenceTestApplication.class)
class RoleRepositoryIT {

    private static final Instant TIME = Instant.parse("2026-12-29T10:00:00Z");

    private static PostgreSQLContainer POSTGRES;

    @Autowired
    private RoleRepository roles;

    /**
     * {@code PersistenceTestApplication} enables auto-configuration only and does not component-scan, so the
     * {@code @Component} writer is not a bean here; it is built over the auto-configured client, which is exactly how
     * the application builds it. Repository interfaces and entities under {@code io.featurix.role} are found through
     * the auto-configuration package, as this test shows.
     */
    private RoleGrantWriter writer;

    @Autowired
    private DatabaseClient databaseClient;

    @Autowired
    private EnvironmentRepository environments;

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
        writer = new RoleGrantWriter(databaseClient);
        LiquibaseTestSupport.truncateAll(POSTGRES);
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    void roleRepositoryJoinedReadIsOneSnapshotAndOrderedIgnoringCase() throws SQLException {
        UUID dev = insertEnvironment("Dev");
        UUID gamma = saveRole("gamma");
        UUID beta = saveRole("Beta");
        UUID alpha = saveRole("alpha");
        UUID grantless = saveRole("zeta");
        execute("INSERT INTO role_grants VALUES ('" + alpha + "', 'View-Flag', '" + dev + "'),"
                + " ('" + alpha + "', 'Edit-Flag', '" + dev + "'), ('" + beta + "', 'View-Flag', '" + dev + "'),"
                + " ('" + gamma + "', 'View-Flag', '" + dev + "')");

        List<RoleGrantRow> all = roles.findAllJoined().collectList().block();

        assertNotNull(all);
        assertEquals(List.of("alpha", "alpha", "Beta", "gamma", "zeta"), all.stream().map(RoleGrantRow::name).toList());
        RoleGrantRow none = all.get(4);
        assertEquals(grantless, none.roleId());
        assertNull(none.responsibility());
        assertNull(none.environmentId());
        assertNull(none.environmentName());
        assertEquals(1L, all.stream().filter(row -> row.roleId().equals(grantless)).count());
        assertEquals(1L, none.version());
        assertEquals("Dev", all.get(0).environmentName());
        assertEquals(dev, all.get(0).environmentId());

        long versionBefore = number("SELECT version FROM roles WHERE id = '" + alpha + "'");
        execute("UPDATE environments SET name = 'Development' WHERE id = '" + dev + "'");
        List<RoleGrantRow> renamed = roles.findJoinedById(alpha).collectList().block();
        assertNotNull(renamed);
        assertEquals(2, renamed.size());
        assertEquals(List.of("Development", "Development"),
                renamed.stream().map(RoleGrantRow::environmentName).toList());
        assertEquals(versionBefore, renamed.get(0).version());
        assertEquals(versionBefore, number("SELECT version FROM roles WHERE id = '" + alpha + "'"));

        assertEquals(List.of(), roles.findJoinedById(UUID.randomUUID()).collectList().block());
    }

    @Test
    void lockByIdReturnsTheRowAndIsEmptyForAnUnknownRole() throws SQLException {
        UUID known = saveRole("Known");

        RoleEntity locked = roles.lockById(known).block();

        assertNotNull(locked);
        assertEquals("Known", locked.name());
        assertEquals(1L, locked.version());
        assertNull(roles.lockById(UUID.randomUUID()).block());
    }

    @Test
    void lockAllReturnsEveryEnvironmentInIdentifierOrder() throws SQLException {
        UUID first = insertEnvironment("One");
        UUID second = insertEnvironment("Two");
        UUID third = insertEnvironment("Three");

        List<EnvironmentEntity> locked = environments.lockAll().collectList().block();

        assertNotNull(locked);
        List<UUID> ids = locked.stream().map(EnvironmentEntity::id).toList();
        // PostgreSQL orders uuid values as unsigned bytes, which equals the order of their lower-case hex text;
        // UUID.compareTo compares signed longs and would differ.
        assertEquals(List.of(first, second, third).stream().sorted(Comparator.comparing(UUID::toString)).toList(), ids);
    }

    @Test
    void writerInsertAndDeleteReportRowsAffected() throws SQLException {
        UUID dev = insertEnvironment("Dev");
        UUID stage = insertEnvironment("Stage");
        UUID role = saveRole("Writer");

        assertEquals(1L, writer.insert(role, "Edit-Flag", dev).block());
        assertEquals(0L, writer.insert(role, "Edit-Flag", dev).block());
        assertEquals(1L, number("SELECT count(*) FROM role_grants WHERE role_id = '" + role + "'"));
        assertEquals(2L, writer.insertAll(role, List.of(new RoleGrantInsert("View-Flag", dev),
                new RoleGrantInsert("View-Flag", stage))).block());
        assertEquals(0L, writer.insertAll(role, List.of()).block());
        assertEquals(3L, number("SELECT count(*) FROM role_grants WHERE role_id = '" + role + "'"));

        assertEquals(1L, writer.delete(role, "Edit-Flag", dev).block());
        assertEquals(0L, writer.delete(role, "Edit-Flag", dev).block());
        assertEquals(2L, number("SELECT count(*) FROM role_grants WHERE role_id = '" + role + "'"));
    }

    private UUID saveRole(String name) {
        return roles.save(new RoleEntity(UUID.randomUUID(), name, "Fixture role", TIME, TIME, 0L)).block().id();
    }

    private static UUID insertEnvironment(String name) throws SQLException {
        UUID id = UUID.randomUUID();
        execute("INSERT INTO environments (id, name, description, version, created_at, updated_at) VALUES ('" + id
                + "', '" + name + "', 'Fixture', 1, now(), now())");
        return id;
    }

    private static long number(String sql) throws SQLException {
        try (Connection connection = LiquibaseTestSupport.connection(POSTGRES);
                Statement statement = connection.createStatement();
                java.sql.ResultSet resultSet = statement.executeQuery(sql)) {
            resultSet.next();
            return resultSet.getLong(1);
        }
    }

    private static void execute(String sql) throws SQLException {
        try (Connection connection = LiquibaseTestSupport.connection(POSTGRES);
                Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        }
    }
}
