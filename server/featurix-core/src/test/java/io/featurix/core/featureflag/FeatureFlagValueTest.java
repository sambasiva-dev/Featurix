package io.featurix.core.featureflag;

import static io.featurix.core.featureflag.FeatureFlagRequests.acceptedValue;
import static io.featurix.core.featureflag.FeatureFlagRequests.assertFieldCode;
import static io.featurix.core.featureflag.FeatureFlagRequests.json;
import static io.featurix.core.featureflag.FeatureFlagRequests.rejectedValue;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FeatureFlagValueTest {

    @Test
    void booleanValueIsAcceptedUnchanged() {
        FeatureFlagValue value = acceptedValue(FeatureFlagType.BOOLEAN, "{\"enabled\":false}");

        assertEquals(json("{\"enabled\":false}"), value.node());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"enabled\":\"yes\"}",
            "{\"enabled\":true,\"percent\":10}",
            "{}",
            "{\"enabled\":null}",
    })
    void booleanValueWithWrongTypeOrShapeIsRejectedOnValue(String text) {
        assertFieldCode(rejectedValue(FeatureFlagType.BOOLEAN, text), "value", FieldViolation.INVALID);
    }

    @Test
    void roleBasedDuplicatesAreRemovedKeepingFirstOccurrence() {
        FeatureFlagValue value = acceptedValue(FeatureFlagType.ROLE_BASED,
                "{\"roles\":[\"ADMIN\",\"BETA_TESTER\",\"ADMIN\"]}");

        assertEquals(json("{\"roles\":[\"ADMIN\",\"BETA_TESTER\"]}"), value.node());
    }

    @Test
    void emptyRoleBasedListIsRejectedOnValue() {
        assertFieldCode(rejectedValue(FeatureFlagType.ROLE_BASED, "{\"roles\":[]}"), "value",
                FieldViolation.INVALID);
    }

    @Test
    void blankUserBasedEntryIsRejectedOnValue() {
        assertFieldCode(rejectedValue(FeatureFlagType.USER_BASED, "{\"users\":[\"alice\",\" \"]}"), "value",
                FieldViolation.INVALID);
    }

    @Test
    void nonStringUserBasedEntryIsRejectedOnValue() {
        assertFieldCode(rejectedValue(FeatureFlagType.USER_BASED, "{\"users\":[1]}"), "value",
                FieldViolation.INVALID);
    }

    @Test
    void jwtClaimPairIsAcceptedAndAPairMissingValueIsRejected() {
        FeatureFlagValue value = acceptedValue(FeatureFlagType.JWT_CLAIM,
                "{\"claims\":[{\"name\":\"tier\",\"value\":\"gold\"}]}");

        assertEquals(json("{\"claims\":[{\"name\":\"tier\",\"value\":\"gold\"}]}"), value.node());
        assertFieldCode(rejectedValue(FeatureFlagType.JWT_CLAIM, "{\"claims\":[{\"name\":\"tier\"}]}"), "value",
                FieldViolation.INVALID);
    }

    @Test
    void jwtClaimDuplicatePairsAreRemovedKeepingFirstOccurrence() {
        FeatureFlagValue value = acceptedValue(FeatureFlagType.JWT_CLAIM,
                "{\"claims\":[{\"name\":\"tier\",\"value\":\"gold\"},{\"name\":\"tier\",\"value\":\"silver\"},"
                        + "{\"name\":\"tier\",\"value\":\"gold\"}]}");

        assertEquals(json("{\"claims\":[{\"name\":\"tier\",\"value\":\"gold\"},"
                + "{\"name\":\"tier\",\"value\":\"silver\"}]}"), value.node());
    }

    @Test
    void jwtClaimPairWithExtraPropertyIsRejectedOnValue() {
        assertFieldCode(rejectedValue(FeatureFlagType.JWT_CLAIM,
                        "{\"claims\":[{\"name\":\"tier\",\"value\":\"gold\",\"extra\":1}]}"),
                "value", FieldViolation.INVALID);
    }

    @Test
    void jwtClaimPairWithBlankValueIsRejectedOnValue() {
        assertFieldCode(rejectedValue(FeatureFlagType.JWT_CLAIM, "{\"claims\":[{\"name\":\"tier\",\"value\":\" \"}]}"),
                "value", FieldViolation.INVALID);
    }
}
