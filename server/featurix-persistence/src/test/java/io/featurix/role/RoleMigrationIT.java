package io.featurix.role;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.featurix.core.role.Responsibility;
import io.featurix.core.role.RoleRules;
import io.featurix.environment.LiquibaseTestSupport;
import liquibase.exception.LiquibaseException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Runs the production changelog against PostgreSQL and checks the role migration: the table shapes, the seed, its halt
 * precondition, its rollback, and the Admin guard trigger. Every test starts from an empty database.
 */
@Tag("integration")
class RoleMigrationIT {

    private static final String DEV = "01a2afa5-ac00-7000-9573-f3341b7b3b4e";
    private static final String PRODUCTION = "01a2afa5-ac00-7003-84c3-8b15867ab5b4";

    /** Changesets 001 to 009: everything before the role migration. */
    private static final int BEFORE_ROLES = 9;

    /** Changesets 010 to 014: the role migration. */
    private static final int ROLE_CHANGESETS = 5;

    /** Changesets 015 to 017: the user migration and the flag environment migration, which sits after the role migration and rolls back first. */
    private static final int USER_CHANGESETS_AFTER_ROLES = 4;

    private static PostgreSQLContainer container;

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
    }

    @Test
    void freshMigrationSeedsSixRolesAndOneHundredThirtyFiveGrants() throws Exception {
        LiquibaseTestSupport.migrate(container);

        assertEquals(6L, number("SELECT count(*) FROM roles"));
        assertEquals(6L, number("SELECT count(*) FROM roles WHERE version = 1"
                + " AND created_at = '2026-12-29T00:00:00Z' AND updated_at = '2026-12-29T00:00:00Z'"));
        assertEquals(135L, number("SELECT count(*) FROM role_grants"));
        assertEquals(List.of("Admin:32", "Business-Owner:20", "Developer:17", "Manager:28", "Team-Lead:20",
                "Tester:18"),
                rows("SELECT r.name || ':' || count(*) FROM roles r JOIN role_grants g ON g.role_id = r.id"
                        + " GROUP BY r.name ORDER BY r.name"));
        assertEquals(List.of("4"), rows("SELECT count(DISTINCT g.environment_id) FROM role_grants g"));
        assertEquals(List.of("8", "8", "8", "8"),
                rows("SELECT count(*) FROM role_grants g JOIN roles r ON r.id = g.role_id"
                        + " WHERE r.name = 'Admin' GROUP BY g.environment_id"));
        assertEquals(List.of("Manage-Flag@" + DEV), rows("SELECT g.responsibility || '@' || g.environment_id"
                + " FROM role_grants g JOIN roles r ON r.id = g.role_id"
                + " WHERE r.name = 'Developer' AND g.responsibility NOT LIKE 'View-%'"));
    }

    @Test
    void adminIdIsTheSameInCoreSeedAndTrigger() throws Exception {
        LiquibaseTestSupport.migrate(container);
        String adminId = RoleRules.ADMIN_ID.toString();

        assertEquals("Admin", text("SELECT name FROM roles WHERE id = '" + adminId + "'"));
        assertEquals(32L, number("SELECT count(*) FROM role_grants WHERE role_id = '" + adminId + "'"));
        assertTrue(text("SELECT pg_get_functiondef('guard_admin_role'::regproc)").contains(adminId));
    }

    @Test
    void responsibilityCheckConstraintEqualsTheCoreEnum() throws Exception {
        LiquibaseTestSupport.migrate(container);
        String definition = text("SELECT pg_get_constraintdef(oid) FROM pg_constraint"
                + " WHERE conname = 'ck_role_grants_responsibility'");

        Set<String> inConstraint = new TreeSet<>();
        Matcher matcher = Pattern.compile("'([^']+)'").matcher(definition);
        while (matcher.find()) {
            inConstraint.add(matcher.group(1));
        }
        Set<String> inEnum = new TreeSet<>();
        Arrays.stream(Responsibility.values()).forEach(r -> inEnum.add(r.wireName()));

        assertEquals(8, inEnum.size());
        assertEquals(inEnum, inConstraint);
    }

    @Test
    void tablesHaveTheDesignedShapeAndCascades() throws Exception {
        LiquibaseTestSupport.migrate(container);

        assertEquals(List.of("id:uuid:NO:-", "name:character varying:NO:-", "description:character varying:NO:-",
                        "version:bigint:NO:1", "created_at:timestamp with time zone:NO:-",
                        "updated_at:timestamp with time zone:NO:-"),
                rows("SELECT column_name || ':' || data_type || ':' || is_nullable || ':'"
                        + " || coalesce(column_default, '-') FROM information_schema.columns"
                        + " WHERE table_name = 'roles' ORDER BY ordinal_position"));
        assertEquals(List.of("role_id:uuid:NO", "responsibility:character varying:NO", "environment_id:uuid:NO"),
                rows("SELECT column_name || ':' || data_type || ':' || is_nullable"
                        + " FROM information_schema.columns WHERE table_name = 'role_grants'"
                        + " ORDER BY ordinal_position"));
        assertEquals(35L, number("SELECT character_maximum_length FROM information_schema.columns"
                + " WHERE table_name = 'roles' AND column_name = 'name'"));
        assertEquals(255L, number("SELECT character_maximum_length FROM information_schema.columns"
                + " WHERE table_name = 'roles' AND column_name = 'description'"));
        assertEquals("PRIMARY KEY (role_id, responsibility, environment_id)",
                text("SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'pk_role_grants'"));
        for (String foreignKey : List.of("fk_role_grants_role", "fk_role_grants_environment")) {
            assertEquals("c:false", text("SELECT confdeltype::text || ':' || condeferrable::text FROM pg_constraint"
                    + " WHERE conname = '" + foreignKey + "'"), foreignKey);
        }
        for (String index : List.of("ux_roles_name_lower", "ix_role_grants_environment")) {
            assertEquals(1L, number("SELECT count(*) FROM pg_indexes WHERE indexname = '" + index + "'"), index);
        }
        assertTrue(text("SELECT indexdef FROM pg_indexes WHERE indexname = 'ux_roles_name_lower'")
                .contains("UNIQUE INDEX"));
        for (String check : List.of("ck_roles_name", "ck_roles_description", "ck_role_grants_responsibility")) {
            assertEquals(1L, number("SELECT count(*) FROM pg_constraint WHERE conname = '" + check + "'"), check);
        }
        String trigger = text("SELECT pg_get_triggerdef(oid) FROM pg_trigger WHERE tgname = 'trg_roles_guard_admin'"
                + " AND NOT tgisinternal");
        assertTrue(trigger.contains("BEFORE DELETE OR UPDATE ON public.roles FOR EACH ROW"), trigger);
        assertEquals(0L, number("SELECT count(*) FROM pg_trigger WHERE tgrelid = 'role_grants'::regclass"
                + " AND NOT tgisinternal"));
    }

    @Test
    void changesetsRunInTheDocumentedOrderEachInItsOwnTransaction() throws Exception {
        LiquibaseTestSupport.migrate(container);

        assertEquals(List.of("009-create-feature-flag-shares", "010-create-roles", "011-create-role-grants",
                        "012-seed-roles", "013-seed-role-grants", "014-guard-admin-role", "015-create-users",
                        "016-create-user-role-assignments", "017-place-feature-flags-in-environments",
                        "018-create-workspace-team-assignments"),
                rows("SELECT id FROM databasechangelog ORDER BY orderexecuted OFFSET 8"));
        assertEquals(18L, number("SELECT count(*) FROM databasechangelog"));
    }

    @Test
    void migrationHaltsWhenASeededEnvironmentIsMissing() throws Exception {
        deleteProductionEnvironmentAfterMigratingToNine();

        LiquibaseException halt = assertThrows(LiquibaseException.class,
                () -> LiquibaseTestSupport.migrate(container));

        assertTrue(halt.getMessage().contains("Restore it with its fixed identifier"), halt.getMessage());
        assertEquals(0L, number("SELECT count(*) FROM databasechangelog WHERE id IN ('012-seed-roles',"
                + " '013-seed-role-grants', '014-guard-admin-role')"));
        assertEquals(0L, number("SELECT count(*) FROM roles"));
        assertEquals(0L, number("SELECT count(*) FROM role_grants"));
    }

    @Test
    void migrationResumesAfterTheOperatorRestoresTheEnvironment() throws Exception {
        deleteProductionEnvironmentAfterMigratingToNine();
        assertThrows(LiquibaseException.class, () -> LiquibaseTestSupport.migrate(container));

        execute("INSERT INTO environments (id, name, description, version, created_at, updated_at)"
                + " VALUES ('" + PRODUCTION + "', 'Production', 'Production', 1, now(), now())");
        LiquibaseTestSupport.migrate(container);

        assertEquals(6L, number("SELECT count(*) FROM roles"));
        assertEquals(135L, number("SELECT count(*) FROM role_grants"));
    }

    @Test
    void renamedSeededEnvironmentDoesNotHaltOrMisdirectTheSeed() throws Exception {
        LiquibaseTestSupport.migrateTo(container, BEFORE_ROLES);
        execute("UPDATE environments SET name = 'Development' WHERE id = '" + DEV + "'");

        LiquibaseTestSupport.migrate(container);

        assertEquals(1L, number("SELECT count(*) FROM role_grants g JOIN roles r ON r.id = g.role_id"
                + " WHERE r.name = 'Developer' AND g.responsibility = 'Manage-Flag' AND g.environment_id = '" + DEV
                + "'"));
        assertEquals(0L, number("SELECT count(*) FROM role_grants WHERE environment_id NOT IN ("
                + "'01a2afa5-ac00-7000-9573-f3341b7b3b4e', '01a2afa5-ac00-7001-a92d-4138eb8e064e',"
                + " '01a2afa5-ac00-7002-b05d-01cc00614e28', '01a2afa5-ac00-7003-84c3-8b15867ab5b4')"));
        assertEquals(135L, number("SELECT count(*) FROM role_grants"));
    }

    @Test
    void rollbackRemovesOnlyWhatTheMigrationAdded() throws Exception {
        LiquibaseTestSupport.migrate(container);
        execute("INSERT INTO roles (id, name, description, version, created_at, updated_at)"
                + " VALUES ('00000000-0000-0000-0000-00000000a001', 'Auditor', 'Reads', 1, now(), now())");
        execute("INSERT INTO role_grants (role_id, responsibility, environment_id)"
                + " VALUES ('00000000-0000-0000-0000-00000000a001', 'View-Flag', '" + DEV + "')");
        execute("UPDATE roles SET name = 'QA-Engineer' WHERE name = 'Tester'");

        LiquibaseTestSupport.rollback(container, ROLE_CHANGESETS + USER_CHANGESETS_AFTER_ROLES);

        assertEquals(0L, number("SELECT count(*) FROM information_schema.tables"
                + " WHERE table_name IN ('roles', 'role_grants')"));
        assertEquals(0L, number("SELECT count(*) FROM pg_trigger WHERE tgname = 'trg_roles_guard_admin'"));
        assertEquals(0L, number("SELECT count(*) FROM pg_proc WHERE proname = 'guard_admin_role'"));
        assertEquals(4L, number("SELECT count(*) FROM environments"));
        assertEquals(1L, number("SELECT count(*) FROM workflows WHERE name = 'Standard Release'"));
        assertEquals(1L, number("SELECT count(*) FROM workspaces WHERE name = 'Global'"));
        assertEquals(9L, number("SELECT count(*) FROM databasechangelog"));
    }

    @Test
    void migrateAfterRollbackRestoresTheIdenticalSeed() throws Exception {
        LiquibaseTestSupport.migrate(container);
        List<String> before = seedSnapshot();
        assertFalse(before.isEmpty());

        LiquibaseTestSupport.rollback(container, ROLE_CHANGESETS + USER_CHANGESETS_AFTER_ROLES);
        LiquibaseTestSupport.migrate(container);

        assertEquals(before, seedSnapshot());
    }

    /**
     * Arrangement needed to delete {@code Production}: the seeded {@code Standard Release} workflow uses it through a
     * step (foreign key {@code NO ACTION}) and the Global workspace pins that workflow, so the workflow cannot be
     * deleted. Deleting only the step row that points at {@code Production} releases the environment.
     */
    private static void deleteProductionEnvironmentAfterMigratingToNine() throws Exception {
        LiquibaseTestSupport.migrateTo(container, BEFORE_ROLES);
        execute("DELETE FROM workflow_steps WHERE environment_id = '" + PRODUCTION + "'");
        execute("DELETE FROM environments WHERE id = '" + PRODUCTION + "'");
    }

    private static List<String> seedSnapshot() throws SQLException {
        List<String> snapshot = new ArrayList<>();
        snapshot.addAll(rows("SELECT id || '|' || name || '|' || description || '|' || version || '|' || created_at"
                + " || '|' || updated_at FROM roles ORDER BY id"));
        snapshot.addAll(rows("SELECT role_id || '|' || responsibility || '|' || environment_id FROM role_grants"
                + " ORDER BY role_id, responsibility, environment_id"));
        return snapshot;
    }

    private static void execute(String sql) throws SQLException {
        try (Connection connection = LiquibaseTestSupport.connection(container);
                Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        }
    }

    private static long number(String sql) throws SQLException {
        return Long.parseLong(text(sql));
    }

    private static String text(String sql) throws SQLException {
        List<String> values = rows(sql);
        assertFalse(values.isEmpty(), "no row for: " + sql);
        return values.get(0);
    }

    private static List<String> rows(String sql) throws SQLException {
        List<String> values = new ArrayList<>();
        try (Connection connection = LiquibaseTestSupport.connection(container);
                PreparedStatement statement = connection.prepareStatement(sql);
                ResultSet resultSet = statement.executeQuery()) {
            while (resultSet.next()) {
                values.add(resultSet.getString(1));
            }
        }
        return values;
    }
}
