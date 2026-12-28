package io.featurix.core.featureflag;

import static io.featurix.core.featureflag.FeatureFlagRequests.acceptedValue;
import static io.featurix.core.featureflag.FeatureFlagRequests.assertFieldCode;
import static io.featurix.core.featureflag.FeatureFlagRequests.rejectedValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.stream.Stream;

/**
 * Table-driven checks of the cron rules (D10). Each expression is checked twice: the validator's verdict, and, for a
 * rejection, that the SCHEDULED value names the {@code value} field.
 */
class UnixCronExpressionTest {

    private static String scheduled(String cron) {
        return "{\"cron\":\"" + cron + "\"}";
    }

    @Test
    void weekdayScheduleIsAcceptedAndUnchanged() {
        assertTrue(UnixCronExpression.isValid("0 9 * * 1-5"));
        assertEquals("0 9 * * 1-5",
                acceptedValue(FeatureFlagType.SCHEDULED, scheduled("0 9 * * 1-5")).node().get("cron").asString());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "0 0 9 * * 1",
            "60 * * * *",
            "0 9 * * MON",
            "0 9-5 * * *",
            "*/0 * * * *",
            "10-5/2 * * * *",
            "0 0 * * 8",
            "-1 * * * *",
            "0 0 0 * *",
            "0 0 * 13 *",
            "0 9 * * 5-1",
            "@daily",
            "",
            "0 9 * *",
            "0 9 * * 1 ",
            " 0 9 * * 1",
            "0 9 * * *,",
            "0 9 * * 1-",
            "0 9 * * */",
            "0 9 * * 1-5/0",
    })
    void invalidExpressionIsRejectedOnValue(String cron) {
        assertFalse(UnixCronExpression.isValid(cron), cron);
        assertFieldCode(rejectedValue(FeatureFlagType.SCHEDULED, scheduled(cron)), "value", FieldViolation.INVALID);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "0 9-17/2 * * *",
            "5/15 * * * *",
            "* * * * *",
            "*/15 */2 1,15,30 1-5,10 7",
            "1-5/2 * * * *",
            "0 0 * * 0",
            "0 0 1 1 7",
            "59 23 31 12 0",
    })
    void validExpressionIsAcceptedUnchanged(String cron) {
        assertTrue(UnixCronExpression.isValid(cron), cron);
        assertEquals(cron, acceptedValue(FeatureFlagType.SCHEDULED, scheduled(cron)).node().get("cron").asString());
    }

    @Test
    void stepCombinedWithAStartIsAcceptedUnderTheSameStepRule() {
        assertTrue(UnixCronExpression.isValid("5/15 * * * *"));
        assertFalse(UnixCronExpression.isValid("5/0 * * * *"));
    }

    @Test
    void nonStringCronIsRejectedOnValue() {
        assertFieldCode(rejectedValue(FeatureFlagType.SCHEDULED, "{\"cron\":5}"), "value", FieldViolation.INVALID);
    }

    @Test
    void nullCronIsNotAValidExpression() {
        assertFalse(UnixCronExpression.isValid(null));
    }

    @ParameterizedTest
    @MethodSource("sixFieldAndNameForms")
    void otherFormsAreRejected(String cron) {
        assertFalse(UnixCronExpression.isValid(cron));
    }

    static Stream<Arguments> sixFieldAndNameForms() {
        return Stream.of(
                Arguments.of("0 0 9 * * 1"),
                Arguments.of("0 9 * * SUN"),
                Arguments.of("0 9 JAN * *")
        );
    }
}
