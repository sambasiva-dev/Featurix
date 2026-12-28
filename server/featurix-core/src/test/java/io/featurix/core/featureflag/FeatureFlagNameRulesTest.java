package io.featurix.core.featureflag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Locale;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class FeatureFlagNameRulesTest {

    @Test
    void shortNameWithHyphenIsAcceptedAndStoredUppercase() {
        assertTrue(FeatureFlagRules.nameViolation("a-b").isEmpty());
        assertEquals("A-B", FeatureFlagRules.storedName("a-b"));
    }

    @Test
    void sixtyFourCharacterNameIsAcceptedAndStoredUppercase() {
        String name = "a1".repeat(32);

        assertEquals(64, name.length());
        assertTrue(FeatureFlagRules.nameViolation(name).isEmpty());
        String stored = FeatureFlagRules.storedName(name);
        assertEquals("A1".repeat(32), stored);
        assertEquals(64, stored.length());
    }

    @Test
    void consecutiveHyphensAreAcceptedAndStoredUppercase() {
        assertTrue(FeatureFlagRules.nameViolation("Dev--api").isEmpty());
        assertEquals("DEV--API", FeatureFlagRules.storedName("Dev--api"));
    }

    @Test
    void nameShorterThanThreeCharactersIsRejectedOnField() {
        assertFieldName("ab");
    }

    @Test
    void nameLongerThanSixtyFourCharactersIsRejectedOnField() {
        assertFieldName("a1".repeat(32) + "a");
    }

    @ParameterizedTest
    @ValueSource(strings = {"payments_api", "payments.api", "payments api", "paym\u00e9nt-api"})
    void disallowedCharactersAreRejectedOnField(String name) {
        assertFieldName(name);
    }

    @ParameterizedTest
    @ValueSource(strings = {"-payments", "payments-", "---"})
    void leadingOrTrailingHyphenIsRejectedOnField(String name) {
        assertFieldName(name);
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "123", "a1b", "A--B"})
    void minimumLengthAndMixedCharactersAreAccepted(String name) {
        assertTrue(FeatureFlagRules.nameViolation(name).isEmpty(), name);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {""})
    void missingOrEmptyNameIsRejectedOnField(String name) {
        assertFieldName(name);
    }

    @Test
    void storedNameIgnoresTheDefaultLocale() {
        Locale previous = Locale.getDefault();
        Locale.setDefault(Locale.forLanguageTag("tr-TR"));
        try {
            assertEquals("ITEM-ID", FeatureFlagRules.storedName("item-id"));
        } finally {
            Locale.setDefault(previous);
        }
    }

    private static void assertFieldName(String name) {
        Optional<FieldViolation> violation = FeatureFlagRules.nameViolation(name);
        assertTrue(violation.isPresent(), "expected rejection of " + name);
        assertEquals("name", violation.get().field());
        assertFalse(FeatureFlagRules.isValidName(name), name);
    }
}
