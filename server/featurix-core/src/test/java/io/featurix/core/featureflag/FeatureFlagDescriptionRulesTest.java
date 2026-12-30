package io.featurix.core.featureflag;

import static io.featurix.core.featureflag.FeatureFlagRequests.assertFieldCode;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class FeatureFlagDescriptionRulesTest {

    @Test
    void descriptionOfExactlyTwoHundredFiftyFiveCharactersIsAccepted() {
        String description = "d".repeat(255);

        assertTrue(FeatureFlagRules.descriptionViolation(description).isEmpty());
        assertEquals(255, description.length());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void missingOrBlankDescriptionIsRejectedOnField(String description) {
        assertFieldDescription(description);
    }

    @Test
    void descriptionOfTwoHundredFiftySixCharactersIsRejectedOnField() {
        assertFieldDescription("d".repeat(256));
    }

    @Test
    void descriptionContainingNulIsRejectedOnField() {
        assertFieldDescription("Payments\u0000API toggle");
    }

    @Test
    void lengthIsCountedInUtf16CodeUnits() {
        String twoUnitsEach = "\uD83D\uDE00".repeat(127);

        assertEquals(254, twoUnitsEach.length());
        assertTrue(FeatureFlagRules.descriptionViolation(twoUnitsEach).isEmpty());
        String twoHundredFiftySixUnits = "\uD83D\uDE00".repeat(128);
        assertEquals(256, twoHundredFiftySixUnits.length());
        assertFieldDescription(twoHundredFiftySixUnits);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\t \n"})
    void whitespaceOnlyDescriptionIsRejected(String description) {
        assertFieldDescription(description);
    }

    @Test
    void descriptionWithSurroundingSpacesIsJudgedAsSubmitted() {
        assertTrue(FeatureFlagRules.isValidDescription(" a "));
        assertFalse(FeatureFlagRules.isValidDescription("  "));
    }

    @Test
    void flagWithNulInDescriptionIsNotConstructed() {
        FeatureFlagValidationException exception = assertThrows(FeatureFlagValidationException.class,
                () -> flagWithDescription("bad\u0000text"));

        assertFieldCode(exception.violations(), "description", FieldViolation.INVALID);
    }

    @Test
    void flagStoresDescriptionExactlyAsSubmitted() {
        FeatureFlag flag = flagWithDescription(" a ");

        assertEquals(" a ", flag.description());
    }

    private static FeatureFlag flagWithDescription(String description) {
        return new FeatureFlag("payments-api", description, FeatureFlagRequests.OWNER, FeatureFlagRequests.ENVIRONMENT, List.of(),
                FeatureFlagType.BOOLEAN,
                FeatureFlagValue.of(FeatureFlagType.BOOLEAN, FeatureFlagRequests.json("{\"enabled\":true}")), false);
    }

    private static void assertFieldDescription(String description) {
        Optional<FieldViolation> violation = FeatureFlagRules.descriptionViolation(description);
        assertTrue(violation.isPresent(), "expected rejection");
        assertEquals("description", violation.get().field());
        assertFalse(FeatureFlagRules.isValidDescription(description));
    }
}
