package io.featurix.core.featureflag;

import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * A feature flag value that has passed the shape rules of its {@link FeatureFlagType}, in normalised form. Stored
 * values are never re-validated on read, so this class is the only place a value is judged.
 *
 * <p>Every shape is a JSON object with an exact property set. Strings must be non-blank and are stored as given, except
 * that duplicates are removed from the list-valued types, keeping the first occurrence.
 */
public final class FeatureFlagValue {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final FeatureFlagType type;
    private final ObjectNode node;

    private FeatureFlagValue(FeatureFlagType type, ObjectNode node) {
        this.type = type;
        this.node = node;
    }

    /**
     * Validates a submitted value against the shape of the given type and returns its normalised form.
     *
     * @param type the type the value must match
     * @param submitted the JSON value as submitted, may be {@code null} when the value is absent
     * @return the normalised value
     * @throws FeatureFlagValidationException with one violation on {@code value} when the value breaks the shape
     */
    public static FeatureFlagValue of(FeatureFlagType type, @Nullable JsonNode submitted) {
        Objects.requireNonNull(type, "type");
        if (submitted == null || submitted.isNull()) {
            throw reject(FieldViolation.REQUIRED, "Value is required.");
        }
        if (!submitted.isObject()) {
            throw reject(FieldViolation.INVALID, "Value must be a JSON object.");
        }
        ObjectNode object = (ObjectNode) submitted;
        ObjectNode normalised = switch (type) {
            case BOOLEAN -> booleanValue(object);
            case ROLE_BASED -> stringListValue(object, "roles");
            case USER_BASED -> stringListValue(object, "users");
            case JWT_CLAIM -> claimListValue(object);
            case HTTP_HEADER -> headerValue(object);
            case REQUEST_BODY -> expressionValue(object);
            case SCHEDULED -> cronValue(object);
        };
        return new FeatureFlagValue(type, normalised);
    }

    /**
     * Returns the type the value was validated against.
     *
     * @return the feature flag type
     */
    public FeatureFlagType type() {
        return type;
    }

    /**
     * Returns a copy of the normalised value as a JSON tree.
     *
     * @return normalised value tree
     */
    public JsonNode node() {
        return node.deepCopy();
    }

    /**
     * Returns the normalised value as compact JSON text, with no whitespace between tokens.
     *
     * @return compact JSON text
     */
    public String toJson() {
        return MAPPER.writeValueAsString(node);
    }

    private static ObjectNode booleanValue(ObjectNode object) {
        requireExactly(object, "enabled");
        JsonNode enabled = object.get("enabled");
        if (!enabled.isBoolean()) {
            throw reject(FieldViolation.INVALID, "enabled must be a JSON boolean.");
        }
        ObjectNode result = MAPPER.createObjectNode();
        result.put("enabled", enabled.booleanValue());
        return result;
    }

    private static ObjectNode stringListValue(ObjectNode object, String property) {
        requireExactly(object, property);
        JsonNode list = object.get(property);
        if (!list.isArray() || list.size() == 0) {
            throw reject(FieldViolation.INVALID, property + " must be a non-empty JSON array of non-blank strings.");
        }
        Set<String> entries = new LinkedHashSet<>();
        for (JsonNode entry : list) {
            requireNonBlankText(entry, property + " entries must be non-blank strings.");
            entries.add(entry.asString());
        }
        ArrayNode array = MAPPER.createArrayNode();
        entries.forEach(array::add);
        ObjectNode result = MAPPER.createObjectNode();
        result.set(property, array);
        return result;
    }

    private static ObjectNode claimListValue(ObjectNode object) {
        requireExactly(object, "claims");
        JsonNode list = object.get("claims");
        if (!list.isArray() || list.size() == 0) {
            throw reject(FieldViolation.INVALID, "claims must be a non-empty JSON array of name and value objects.");
        }
        Set<ClaimPair> pairs = new LinkedHashSet<>();
        for (JsonNode entry : list) {
            if (!entry.isObject()) {
                throw reject(FieldViolation.INVALID, "claims entries must be objects with name and value.");
            }
            ObjectNode claim = (ObjectNode) entry;
            requireExactly(claim, "name", "value");
            requireNonBlankText(claim.get("name"), "claim name and value must be non-blank strings.");
            requireNonBlankText(claim.get("value"), "claim name and value must be non-blank strings.");
            pairs.add(new ClaimPair(claim.get("name").asString(), claim.get("value").asString()));
        }
        ArrayNode array = MAPPER.createArrayNode();
        for (ClaimPair pair : pairs) {
            ObjectNode claim = MAPPER.createObjectNode();
            claim.put("name", pair.name());
            claim.put("value", pair.value());
            array.add(claim);
        }
        ObjectNode result = MAPPER.createObjectNode();
        result.set("claims", array);
        return result;
    }

    private static ObjectNode headerValue(ObjectNode object) {
        requireExactly(object, "name", "value");
        requireNonBlankText(object.get("name"), "name and value must be non-blank strings.");
        requireNonBlankText(object.get("value"), "name and value must be non-blank strings.");
        ObjectNode result = MAPPER.createObjectNode();
        result.put("name", object.get("name").asString());
        result.put("value", object.get("value").asString());
        return result;
    }

    private static ObjectNode expressionValue(ObjectNode object) {
        requireExactly(object, "expression");
        requireNonBlankText(object.get("expression"), "expression must be a non-blank string.");
        ObjectNode result = MAPPER.createObjectNode();
        result.put("expression", object.get("expression").asString());
        return result;
    }

    private static ObjectNode cronValue(ObjectNode object) {
        requireExactly(object, "cron");
        JsonNode cron = object.get("cron");
        if (!cron.isString() || !UnixCronExpression.isValid(cron.asString())) {
            throw reject(FieldViolation.INVALID, "cron must be a Unix cron expression of five fields.");
        }
        ObjectNode result = MAPPER.createObjectNode();
        result.put("cron", cron.asString());
        return result;
    }

    private static void requireExactly(ObjectNode object, String... expected) {
        Set<String> actual = new HashSet<>(object.propertyNames());
        if (!actual.equals(Set.of(expected))) {
            throw reject(FieldViolation.INVALID,
                    "Value must have exactly the properties " + List.of(expected) + ".");
        }
    }

    private static void requireNonBlankText(@Nullable JsonNode node, String message) {
        if (node == null || !node.isString() || node.asString().isBlank()) {
            throw reject(FieldViolation.INVALID, message);
        }
    }

    private static FeatureFlagValidationException reject(String code, String message) {
        return new FeatureFlagValidationException(List.of(new FieldViolation("value", code, message)));
    }

    /** One JWT claim name and value pair, compared by both parts. */
    private record ClaimPair(String name, String value) {
    }
}
