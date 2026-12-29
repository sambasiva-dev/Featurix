package io.featurix.core.role;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class RoleRulesTest {

    @Test
    void limitsAreThreeToThirtyFiveAnd255() {
        assertEquals(3, RoleRules.NAME_MIN_LENGTH);
        assertEquals(35, RoleRules.NAME_MAX_LENGTH);
        assertEquals(255, RoleRules.DESCRIPTION_MAX_LENGTH);
        assertEquals("Admin", RoleRules.ADMIN_NAME);
    }

    @Test
    void adminIdIsTheFixedUuid() {
        assertEquals(UUID.fromString("fb7de667-1ce0-42a8-9cf3-1f6b48bde174"), RoleRules.ADMIN_ID);
        assertTrue(RoleRules.isAdmin(RoleRules.ADMIN_ID));
        assertFalse(RoleRules.isAdmin(UUID.randomUUID()));
        assertFalse(RoleRules.isAdmin(null));
    }

    @Test
    void defaultResponsibilitiesAreTheFourViews() {
        assertEquals(List.of(Responsibility.VIEW_ENVIRONMENT, Responsibility.VIEW_FLAG, Responsibility.VIEW_WORKFLOW,
                Responsibility.VIEW_WORKSPACE), RoleRules.DEFAULT_RESPONSIBILITIES);
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "QA-Lead-2", "-abc", "abc-", "---", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"})
    void namePatternAcceptsBoundaries(String name) {
        assertTrue(RoleRules.isValidName(name), name);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ab", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "Team Lead", "Team_Lead", "Team.Lead",
            "\u00c9quipe", "abc\n", "abc\t", " abc"})
    void namePatternRejectsCounterexamples(String name) {
        assertFalse(RoleRules.isValidName(name), name);
    }

    @ParameterizedTest
    @NullAndEmptySource
    void nullAndEmptyNamesAreRejected(String name) {
        assertFalse(RoleRules.isValidName(name));
    }

    @Test
    void namePatternAcceptsBoundariesAndRejectsCounterexamples() {
        assertTrue(RoleRules.isValidName("abc"));
        assertTrue(RoleRules.isValidName("QA-Lead-2"));
        assertTrue(RoleRules.isValidName("-abc"));
        assertTrue(RoleRules.isValidName("abc-"));
        assertFalse(RoleRules.isValidName("ab"));
        assertFalse(RoleRules.isValidName("Team Lead"));
        assertFalse(RoleRules.isValidName("\u00c9quipe"));
        assertFalse(RoleRules.isValidName("abc\n"));
    }

    @Test
    void descriptionAcceptsTheMaximumAndRejectsOneMore() {
        assertTrue(RoleRules.isValidDescription("a".repeat(255)));
        assertFalse(RoleRules.isValidDescription("a".repeat(256)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "\t\n"})
    void blankDescriptionIsRejected(String description) {
        assertFalse(RoleRules.isValidDescription(description));
    }

    @Test
    void nullAndNulDescriptionsAreRejected() {
        assertFalse(RoleRules.isValidDescription(null));
        assertFalse(RoleRules.isValidDescription("bad\u0000text"));
    }
}
