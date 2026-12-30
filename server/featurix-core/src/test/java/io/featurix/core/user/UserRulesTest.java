package io.featurix.core.user;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Identity rule of a user. Pins UAC-USR-04, UAC-USR-05 and UAC-USR-06. */
class UserRulesTest {

    private static final Instant NOW = Instant.parse("2026-12-30T00:00:00Z");

    @Test
    void anIdentityOfTheMaximumLengthIsAccepted() {
        assertTrue(UserRules.isValidIdentity("x".repeat(255)));
        assertEquals(255, UserRules.IDENTITY_MAX_LENGTH);
    }

    @Test
    void anOverLongIdentityIsRejected() {
        assertFalse(UserRules.isValidIdentity("x".repeat(256)));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   ", "\t\n"})
    void missingNullAndBlankIdentitiesAreRejected(String identity) {
        assertFalse(UserRules.isValidIdentity(identity));
    }

    @Test
    void paddingAndCaseAreKeptNotNormalised() {
        User padded = new User(UUID.randomUUID(), "  Mixed.Case@Example.com  ", List.of(), NOW, NOW);

        assertEquals("  Mixed.Case@Example.com  ", padded.identity());
    }

    @Test
    void aUserRecordRefusesAnInvalidIdentity() {
        assertThrows(IllegalArgumentException.class, () -> new User(UUID.randomUUID(), "   ", List.of(), NOW, NOW));
        assertThrows(IllegalArgumentException.class,
                () -> new User(UUID.randomUUID(), "x".repeat(256), List.of(), NOW, NOW));
    }
}
