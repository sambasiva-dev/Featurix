package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import io.featurix.core.role.RoleRules;
import io.r2dbc.spi.Connection;
import io.r2dbc.spi.R2dbcException;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

/**
 * Proves the role rules hold in the database itself, against statements that bypass the API: the CHECK constraints,
 * the unique index, the foreign keys and their cascades, and the trigger that guards the Admin row. Each refusal
 * asserts the SQLSTATE and the name of the constraint or trigger that refuses it.
 *
 * <p>The shared fixture empties every table before each test, so each test inserts the rows it exercises.
 */
class RoleDatabaseRulesIT extends AbstractRoleIT {

    private static final String ADMIN = RoleRules.ADMIN_ID.toString();

    @Test
    void databaseRefusesRowsThatBreakTheRoleRules() {
        expectRefusal(insertRole(UUID.randomUUID(), "ab", "Team"), "23514", "ck_roles_name");
        expectRefusal(insertRole(UUID.randomUUID(), "Auditor", "   "), "23514", "ck_roles_description");
    }

    @Test
    void databaseRefusesNamesOutsideTheRules() {
        for (String name : new String[] {"ab", "Bad!name", "Team Lead", "Équipe"}) {
            expectRefusal(insertRole(UUID.randomUUID(), name, "Team"), "23514", "ck_roles_name");
        }
        // The column type varchar(35) refuses the 36th character before the CHECK is evaluated.
        expectRefusal(insertRole(UUID.randomUUID(), "a".repeat(36), "Team"), "22001", "character varying(35)");
    }

    @Test
    void databaseRefusesABlankDescription() {
        expectRefusal(insertRole(UUID.randomUUID(), "Auditor", ""), "23514", "ck_roles_description");
        expectRefusal(insertRole(UUID.randomUUID(), "Auditor", "   "), "23514", "ck_roles_description");
        expectRefusal("INSERT INTO roles (id, name, description, version, created_at, updated_at) VALUES ('"
                + UUID.randomUUID() + "', 'Auditor', NULL, 1, now(), now())", "23502", "description");
    }

    @Test
    void databaseRefusesTwoNamesEqualIgnoringCase() {
        execute(insertRole(UUID.randomUUID(), "Canary", "Team"));

        expectRefusal(insertRole(UUID.randomUUID(), "canary", "Team"), "23505", "ux_roles_name_lower");
    }

    @Test
    void databaseRefusesAnUnknownResponsibilityAndAnUnknownEnvironment() {
        UUID role = UUID.randomUUID();
        execute(insertRole(role, "Auditor", "Team"));
        String environment = createEnvironment("Dev");

        expectRefusal(insertGrant(role.toString(), "Delete-Flag", environment), "23514",
                "ck_role_grants_responsibility");
        expectRefusal(insertGrant(role.toString(), "View-Flag", UUID.randomUUID().toString()), "23503",
                "fk_role_grants_environment");
        expectRefusal(insertGrant(UUID.randomUUID().toString(), "View-Flag", environment), "23503",
                "fk_role_grants_role");
    }

    @Test
    void databaseRefusesADuplicateGrantRow() {
        UUID role = UUID.randomUUID();
        execute(insertRole(role, "Auditor", "Team"));
        String environment = createEnvironment("Dev");
        execute(insertGrant(role.toString(), "View-Flag", environment));

        expectRefusal(insertGrant(role.toString(), "View-Flag", environment), "23505", "pk_role_grants");
    }

    @Test
    void triggerRefusesDeletingTheAdminRow() {
        execute(insertRole(RoleRules.ADMIN_ID, "Admin", "Everything"));

        expectRefusal("DELETE FROM roles WHERE id = '" + ADMIN + "'", "23001", "Admin role");
        assertEquals(1L, scalar("SELECT count(*) FROM roles WHERE id = '" + ADMIN + "'"));
    }

    @Test
    void triggerRefusesChangingTheAdminIdAndName() {
        execute(insertRole(RoleRules.ADMIN_ID, "Admin", "Everything"));

        expectRefusal("UPDATE roles SET id = gen_random_uuid() WHERE id = '" + ADMIN + "'", "23001", "Admin role");
        expectRefusal("UPDATE roles SET name = 'ADMIN' WHERE id = '" + ADMIN + "'", "23001", "Admin role");
        expectRefusal("UPDATE roles SET name = 'Administrator' WHERE id = '" + ADMIN + "'", "23001", "Admin role");
        // Control: the description may change, so the trigger is not over-broad.
        execute("UPDATE roles SET description = 'Changed' WHERE id = '" + ADMIN + "'");
        assertEquals(1L, scalar("SELECT count(*) FROM roles WHERE id = '" + ADMIN
                + "' AND description = 'Changed' AND name = 'Admin'"));
    }

    @Test
    void deletingARoleCascadesItsGrantsAndAnEnvironmentCascadesItsGrants() {
        UUID role = UUID.randomUUID();
        execute(insertRole(role, "Auditor", "Team"));
        String dev = createEnvironment("Dev");
        String test = createEnvironment("Test");
        execute(insertGrant(role.toString(), "View-Flag", dev));
        execute(insertGrant(role.toString(), "View-Flag", test));
        assertEquals(2L, grantRows(role.toString()));

        execute("DELETE FROM environments WHERE id = '" + dev + "'");

        assertEquals(1L, grantRows(role.toString()));
        assertEquals(1L, scalar("SELECT count(*) FROM roles WHERE id = '" + role + "'"));

        execute("DELETE FROM roles WHERE id = '" + role + "'");

        assertEquals(0L, grantRows(role.toString()));
        assertEquals(1L, scalar("SELECT count(*) FROM environments WHERE id = '" + test + "'"));
    }

    /** Pins the known gap in design.md: only the roles row is guarded, so a grant of Admin can be deleted by SQL. */
    @Test
    void databaseAllowsDeletingAnAdminGrant() {
        execute(insertRole(RoleRules.ADMIN_ID, "Admin", "Everything"));
        String dev = createEnvironment("Dev");
        execute(insertGrant(ADMIN, "Manage-Flag", dev));

        execute("DELETE FROM role_grants WHERE role_id = '" + ADMIN + "'");

        assertEquals(0L, grantRows(ADMIN));
        assertEquals(1L, scalar("SELECT count(*) FROM roles WHERE id = '" + ADMIN + "'"));
    }

    @Test
    void truncateBypassesTheTriggerAndEmptiesGrants() {
        execute(insertRole(RoleRules.ADMIN_ID, "Admin", "Everything"));
        String dev = createEnvironment("Dev");
        execute(insertGrant(ADMIN, "Manage-Flag", dev));
        expectRefusal("DELETE FROM roles WHERE id = '" + ADMIN + "'", "23001", "Admin role");

        execute("TRUNCATE TABLE users, roles, workspaces, workflows, environments CASCADE");

        assertEquals(0L, scalar("SELECT count(*) FROM roles"));
        assertEquals(0L, scalar("SELECT count(*) FROM role_grants"));
    }

    @Test
    void databaseAcceptsARowThatMeetsTheRules() {
        UUID role = UUID.randomUUID();
        String dev = createEnvironment("Dev");

        execute(insertRole(role, "QA-Lead-2", "Team"));
        execute(insertGrant(role.toString(), "Manage-Flag", dev));

        assertEquals(1L, scalar("SELECT count(*) FROM roles WHERE name = 'QA-Lead-2'"));
        assertEquals(1L, grantRows(role.toString()));
    }

    private static String insertRole(UUID id, String name, String description) {
        return "INSERT INTO roles (id, name, description, version, created_at, updated_at) VALUES ('" + id + "', '"
                + name + "', '" + description + "', 1, now(), now())";
    }

    private static String insertGrant(String role, String responsibility, String environment) {
        return "INSERT INTO role_grants (role_id, responsibility, environment_id) VALUES ('" + role + "', '"
                + responsibility + "', '" + environment + "')";
    }

    /**
     * Runs a statement that must be refused and checks the SQLSTATE and that the refusal names the expected
     * constraint or trigger.
     */
    private void expectRefusal(String sql, String sqlState, String constraint) {
        R2dbcException refusal = failureOf(sql);
        assertEquals(sqlState, refusal.getSqlState(), refusal.getMessage());
        assertTrue(refusal.getMessage().contains(constraint), refusal.getMessage());
    }

    private R2dbcException failureOf(String sql) {
        Connection connection = Mono.from(connectionFactory.create()).block();
        try {
            return assertThrows(R2dbcException.class, () -> Mono.from(connection.createStatement(sql).execute())
                    .flatMap(result -> Mono.from(result.getRowsUpdated()))
                    .block());
        } finally {
            Mono.from(connection.close()).block();
        }
    }
}
