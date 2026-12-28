package io.featurix.core.workspace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class WorkspaceRulesTest {

    @Test
    void globalIdIsTheFixedUuidAndOnlyThatIdIsGlobal() {
        assertEquals(UUID.fromString("01a2b0c4-5b00-7001-9c42-2b6e8d14f0a7"), WorkspaceRules.GLOBAL_ID);
        assertTrue(WorkspaceRules.isGlobal(WorkspaceRules.GLOBAL_ID));
        assertFalse(WorkspaceRules.isGlobal(UUID.randomUUID()));
        assertFalse(WorkspaceRules.isGlobal(null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Global", "GLOBAL", "global", "gLoBaL"})
    void reservedNameIsGlobalInAnyAsciiCaseOnly(String name) {
        assertTrue(WorkspaceRules.isReservedName(name));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Globals", "Glo bal", "Global ", " Global", "Gl0bal", "Glob\u0430l"})
    void nearMissesOfTheReservedNameAreNotReserved(String name) {
        assertFalse(WorkspaceRules.isReservedName(name));
    }

    @Test
    void reservedNameCheckIsNullSafe() {
        assertFalse(WorkspaceRules.isReservedName(null));
    }

    @Test
    void limitsAreFiveToThirtyFiveAndTwoHundredFiftyFive() {
        assertEquals(5, WorkspaceRules.NAME_MIN_LENGTH);
        assertEquals(35, WorkspaceRules.NAME_MAX_LENGTH);
        assertEquals(255, WorkspaceRules.DESCRIPTION_MAX_LENGTH);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "abcde",
            "Dev  --  Prod",
            "A1 2-3",
            "Standard Release",
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
    })
    void namePatternAcceptsTheBoundaryExamples(String name) {
        assertTrue(WorkspaceRules.isValidName(name), name);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "abcd",
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            " abcde",
            "abcde ",
            "-abcde",
            "abcde-",
            "abc_de",
            "abc.de",
            "caf\u00e9 bar",
            "Dev Prod\n",
    })
    void namePatternRejectsTheBoundaryCounterexamples(String name) {
        assertFalse(WorkspaceRules.isValidName(name), name);
    }

    @ParameterizedTest
    @NullAndEmptySource
    void nullAndEmptyNamesAreRejected(String name) {
        assertFalse(WorkspaceRules.isValidName(name));
    }

    @Test
    void descriptionAcceptsTheMaximumAndRejectsOneMore() {
        assertTrue(WorkspaceRules.isValidDescription("a".repeat(255)));
        assertFalse(WorkspaceRules.isValidDescription("a".repeat(256)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "\t\n"})
    void blankDescriptionIsRejected(String description) {
        assertFalse(WorkspaceRules.isValidDescription(description));
    }

    @Test
    void descriptionWithNulCharacterIsRejected() {
        assertFalse(WorkspaceRules.isValidDescription("bad\u0000text"));
    }

    @Test
    void descriptionLengthCountsUtf16CodeUnits() {
        String twoUnitsEach = "\uD83D\uDE00".repeat(127);

        assertEquals(254, twoUnitsEach.length());
        assertTrue(WorkspaceRules.isValidDescription(twoUnitsEach));
        assertFalse(WorkspaceRules.isValidDescription(twoUnitsEach + "\uD83D\uDE00"));
    }

    @Test
    void nullDescriptionIsRejected() {
        assertFalse(WorkspaceRules.isValidDescription(null));
    }
}
