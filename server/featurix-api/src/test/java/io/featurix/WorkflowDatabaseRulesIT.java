package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import io.r2dbc.spi.R2dbcException;
import org.junit.jupiter.api.Test;

/**
 * The database refuses a workflow whose name or description breaks the rules, even when the API is bypassed. The API
 * checks run first; these tests write straight to PostgreSQL and assert the SQLSTATE 23514 check violation together
 * with the name of the check constraint that refused the row.
 */
class WorkflowDatabaseRulesIT extends AbstractWorkflowIT {

    private static final String CHECK_VIOLATION = "23514";
    private static final String STRING_TRUNCATION = "22001";
    private static final String NAME_CHECK = "ck_workflows_name";
    private static final String DESCRIPTION_CHECK = "ck_workflows_description";

    @Test
    void databaseRefusesNamesOutsideTheRules() {
        for (String name : List.of("abcd", "Bad!name", " Release", "Release ")) {
            assertCheckViolation(insert(name, "Main route"), NAME_CHECK, name);
        }
    }

    /**
     * A 36-character name is longer than the column's varchar(35), so the column refuses it with a string data
     * truncation (SQLSTATE 22001) before the check constraint is evaluated.
     */
    @Test
    void databaseRefusesANameLongerThanTheColumn() {
        String sql = insert("a".repeat(36), "Main route");

        R2dbcException refusal = assertThrows(R2dbcException.class, () -> execute(sql));

        assertEquals(STRING_TRUNCATION, refusal.getSqlState());
    }

    @Test
    void databaseRefusesABlankDescription() {
        assertCheckViolation(insert("Release path", "   "), DESCRIPTION_CHECK, "blank description");
    }

    @Test
    void databaseAcceptsARowThatMeetsTheRules() {
        execute(insert("Release path", "Main route"));

        assertEquals(1L, scalar("SELECT count(*) FROM workflows"));
    }

    private void assertCheckViolation(String sql, String constraint, String label) {
        R2dbcException refusal = assertThrows(R2dbcException.class, () -> execute(sql), label);
        assertEquals(CHECK_VIOLATION, refusal.getSqlState(), label);
        assertTrue(refusal.getMessage().contains(constraint), label + ": " + refusal.getMessage());
    }

    private static String insert(String name, String description) {
        return "INSERT INTO workflows (id, name, description, version, created_at, updated_at) VALUES "
                + "(gen_random_uuid(), '" + name + "', '" + description + "', 1, now(), now())";
    }
}
