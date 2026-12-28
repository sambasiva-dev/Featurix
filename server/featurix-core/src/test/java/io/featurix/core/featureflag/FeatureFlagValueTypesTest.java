package io.featurix.core.featureflag;

import static io.featurix.core.featureflag.FeatureFlagRequests.acceptedBody;
import static io.featurix.core.featureflag.FeatureFlagRequests.acceptedValue;
import static io.featurix.core.featureflag.FeatureFlagRequests.assertFieldCode;
import static io.featurix.core.featureflag.FeatureFlagRequests.booleanBody;
import static io.featurix.core.featureflag.FeatureFlagRequests.json;
import static io.featurix.core.featureflag.FeatureFlagRequests.rejectedBody;
import static io.featurix.core.featureflag.FeatureFlagRequests.rejectedValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FeatureFlagValueTypesTest {

    @Test
    void httpHeaderNeedsBothNameAndValue() {
        FeatureFlagValue value = acceptedValue(FeatureFlagType.HTTP_HEADER, "{\"name\":\"X-Region\",\"value\":\"eu\"}");

        assertEquals(json("{\"name\":\"X-Region\",\"value\":\"eu\"}"), value.node());
        assertFieldCode(rejectedValue(FeatureFlagType.HTTP_HEADER, "{\"name\":\"X-Region\"}"), "value",
                FieldViolation.INVALID);
    }

    @Test
    void httpHeaderWithExtraPropertyOrBlankValueIsRejectedOnValue() {
        assertFieldCode(rejectedValue(FeatureFlagType.HTTP_HEADER,
                        "{\"name\":\"X-Region\",\"value\":\"eu\",\"extra\":true}"), "value", FieldViolation.INVALID);
        assertFieldCode(rejectedValue(FeatureFlagType.HTTP_HEADER, "{\"name\":\"X-Region\",\"value\":\" \"}"),
                "value", FieldViolation.INVALID);
    }

    @Test
    void requestBodyTakesOneExpressionAndTheOthersAreRejected() {
        FeatureFlagValue value = acceptedValue(FeatureFlagType.REQUEST_BODY, "{\"expression\":\"$.plan == 'pro'\"}");

        assertEquals(json("{\"expression\":\"$.plan == 'pro'\"}"), value.node());
        assertFieldCode(rejectedValue(FeatureFlagType.REQUEST_BODY, "{\"expression\":\"\"}"), "value",
                FieldViolation.INVALID);
        assertFieldCode(rejectedValue(FeatureFlagType.REQUEST_BODY, "{\"attribute\":\"plan\"}"), "value",
                FieldViolation.INVALID);
    }

    @Test
    void requestBodyExpressionSyntaxIsNotValidatedAndIsStoredVerbatim() {
        FeatureFlagValue value = acceptedValue(FeatureFlagType.REQUEST_BODY, "{\"expression\":\"(((\"}");

        assertEquals(json("{\"expression\":\"(((\"}"), value.node());
    }

    @Test
    void blankRequestBodyExpressionIsRejectedOnValue() {
        assertFieldCode(rejectedValue(FeatureFlagType.REQUEST_BODY, "{\"expression\":\"   \"}"), "value",
                FieldViolation.INVALID);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PERCENTAGE", "boolean"})
    void unknownTypeIsRejectedOnType(String type) {
        String body = booleanBody("").replace("\"type\":\"BOOLEAN\"", "\"type\":\"" + type + "\"");

        assertFieldCode(rejectedBody(body), "type", FieldViolation.INVALID);
    }

    @Test
    void missingValueIsRejectedOnValue() {
        String body = "{\"name\":\"payments-api\",\"description\":\"Payments API toggle\",\"workspaceId\":\""
                + FeatureFlagRequests.OWNER + "\",\"type\":\"BOOLEAN\"}";

        assertFieldCode(rejectedBody(body), "value", FieldViolation.REQUIRED);
    }

    @ParameterizedTest
    @ValueSource(strings = {"[]", "\"x\""})
    void valueThatIsNotAnObjectIsRejectedOnValue(String text) {
        assertFieldCode(rejectedValue(FeatureFlagType.BOOLEAN, text), "value", FieldViolation.INVALID);
    }

    @Test
    void absentOrNullValueIsRejectedOnValueWithRequiredCode() {
        assertThrows(FeatureFlagValidationException.class,
                () -> FeatureFlagValue.of(FeatureFlagType.BOOLEAN, null));
        assertFieldCode(rejectedValue(FeatureFlagType.BOOLEAN, "null"), "value", FieldViolation.REQUIRED);
    }

    @Test
    void scheduledTypeRejectsTheOldBooleanValueAndOnlyTheNewTypeIsChecked() {
        assertFieldCode(rejectedValue(FeatureFlagType.SCHEDULED, "{\"enabled\":true}"), "value",
                FieldViolation.INVALID);
    }

    @Test
    void booleanValueIsRecheckedAsHttpHeaderOnlyAgainstTheNewType() {
        FeatureFlagValue value = acceptedValue(FeatureFlagType.HTTP_HEADER, "{\"name\":\"X-Region\",\"value\":\"eu\"}");

        assertEquals(FeatureFlagType.HTTP_HEADER, value.type());
    }

    @Test
    void typeChangeWithMatchingValueIsAcceptedByTheBody() {
        FeatureFlag flag = acceptedBody(booleanBody("")
                .replace("\"type\":\"BOOLEAN\",\"value\":{\"enabled\":true}",
                        "\"type\":\"HTTP-HEADER\",\"value\":{\"name\":\"X-Region\",\"value\":\"eu\"}"));

        assertEquals(FeatureFlagType.HTTP_HEADER, flag.type());
    }

    @Test
    void wireNamesAreExactAndUnknownNamesAreEmpty() {
        assertEquals(Optional.of(FeatureFlagType.ROLE_BASED), FeatureFlagType.fromWireName("ROLE-BASED"));
        assertEquals(Optional.of(FeatureFlagType.BOOLEAN), FeatureFlagType.fromWireName("BOOLEAN"));
        assertFalse(FeatureFlagType.fromWireName("boolean").isPresent());
        assertFalse(FeatureFlagType.fromWireName(null).isPresent());
        assertTrue(FeatureFlagType.fromWireName("SCHEDULED").isPresent());
    }
}
