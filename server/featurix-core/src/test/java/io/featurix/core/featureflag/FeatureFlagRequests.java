package io.featurix.core.featureflag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Test helpers that build request JSON and read back the outcome. Nothing here is a fake: every call runs the real
 * core classes.
 */
final class FeatureFlagRequests {

    /** An existing owning workspace identifier used by the body fixtures. */
    static final UUID OWNER = UUID.fromString("0190f5a2-7c3b-7a00-8f00-000000000001");

    /** An environment identifier used by the body fixtures. */
    static final UUID ENVIRONMENT = UUID.fromString("0190f5a2-7c3b-7a00-8f00-0000000000e1");

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private FeatureFlagRequests() {
    }

    /**
     * Parses JSON text.
     *
     * @param text JSON text
     * @return the parsed tree
     */
    static JsonNode json(String text) {
        return MAPPER.readTree(text);
    }

    /**
     * Builds a valid BOOLEAN body owned by {@link #OWNER}, with extra members appended before the closing brace.
     *
     * @param extraMembers JSON members to append, each beginning with a comma, or empty
     * @return body text
     */
    static String booleanBody(String extraMembers) {
        return "{\"name\":\"payments-api\",\"description\":\"Payments API toggle\",\"workspaceId\":\"" + OWNER
                + "\",\"environmentId\":\"" + ENVIRONMENT + "\",\"type\":\"BOOLEAN\",\"value\":{\"enabled\":true}" + extraMembers + "}";
    }

    /**
     * Reads a body that must be rejected.
     *
     * @param text body text
     * @return the field violations
     */
    static List<FieldViolation> rejectedBody(String text) {
        try {
            FeatureFlag.fromJson(json(text));
        } catch (FeatureFlagValidationException exception) {
            return exception.violations();
        }
        throw new AssertionError("expected the body to be rejected: " + text);
    }

    /**
     * Reads a body that must be accepted.
     *
     * @param text body text
     * @return the built feature flag
     */
    static FeatureFlag acceptedBody(String text) {
        return FeatureFlag.fromJson(json(text));
    }

    /**
     * Validates a value that must be rejected.
     *
     * @param type value type
     * @param text value JSON text
     * @return the field violations
     */
    static List<FieldViolation> rejectedValue(FeatureFlagType type, String text) {
        try {
            FeatureFlagValue.of(type, json(text));
        } catch (FeatureFlagValidationException exception) {
            return exception.violations();
        }
        throw new AssertionError("expected the value to be rejected: " + text);
    }

    /**
     * Validates a value that must be accepted.
     *
     * @param type value type
     * @param text value JSON text
     * @return the normalised value
     */
    static FeatureFlagValue acceptedValue(FeatureFlagType type, String text) {
        return FeatureFlagValue.of(type, json(text));
    }

    /**
     * Asserts that a violation list names the given field.
     *
     * @param violations violations read from a rejection
     * @param field expected field
     * @return the matching violation
     */
    static FieldViolation assertFieldViolation(List<FieldViolation> violations, String field) {
        FieldViolation match = violations.stream()
                .filter(violation -> violation.field().equals(field))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no violation on " + field + " in " + violations));
        assertTrue(!match.message().isBlank());
        return match;
    }

    /**
     * Asserts that a violation list names the given field with the given code.
     *
     * @param violations violations read from a rejection
     * @param field expected field
     * @param code expected code
     */
    static void assertFieldCode(List<FieldViolation> violations, String field, String code) {
        assertEquals(code, assertFieldViolation(violations, field).code());
    }
}
