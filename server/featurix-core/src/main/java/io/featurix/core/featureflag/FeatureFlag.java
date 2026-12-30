package io.featurix.core.featureflag;

import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Framework-free representation of a feature flag request: the owning workspace, the sharing list, the type, the
 * value and the status. The record exists only when it meets {@link FeatureFlagRules} and the shape rules. Whether the
 * owner and the shared workspaces exist, and whether they may share, is decided by the service, because it needs the
 * database.
 *
 * <p>The name is stored in uppercase. The shared list keeps the submitted order. Identifiers, timestamps and the
 * version are not part of this record; they belong to persistence and the service.
 *
 * @param name feature flag name, stored in uppercase
 * @param description required description, stored exactly as submitted
 * @param workspaceId identifier of the owning workspace; Global is allowed
 * @param environmentId identifier of the environment the flag lives in; fixed when the flag is created
 * @param sharedWorkspaces identifiers of the workspaces the flag is shared with, in submitted order
 * @param type value type
 * @param value value, validated against {@code type}
 * @param status whether the flag is on
 */
public record FeatureFlag(
        String name,
        String description,
        UUID workspaceId,
        UUID environmentId,
        List<UUID> sharedWorkspaces,
        FeatureFlagType type,
        FeatureFlagValue value,
        boolean status) {

    private static final Set<String> PROPERTIES = Set.of(
            "name", "description", "workspaceId", "environmentId", "sharedWorkspaces", "type", "value", "status");

    private static final Pattern UUID_TEXT = Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    /**
     * Checks the rules and stores the name in uppercase.
     *
     * @throws FeatureFlagValidationException with one violation per broken rule
     * @throws NullPointerException when {@code sharedWorkspaces}, {@code type} or {@code value} is missing
     */
    public FeatureFlag {
        Objects.requireNonNull(sharedWorkspaces, "sharedWorkspaces");
        List<FieldViolation> violations = new ArrayList<>();
        FeatureFlagRules.nameViolation(name).ifPresent(violations::add);
        FeatureFlagRules.descriptionViolation(description).ifPresent(violations::add);
        if (workspaceId == null) {
            violations.add(new FieldViolation("workspaceId", FieldViolation.REQUIRED,
                    "Workspace identifier is required."));
        }
        if (environmentId == null) {
            violations.add(new FieldViolation("environmentId", FieldViolation.REQUIRED,
                    "Environment identifier is required."));
        }
        FeatureFlagRules.sharedWorkspacesLengthViolation(sharedWorkspaces.size()).ifPresent(violations::add);
        if (!violations.isEmpty()) {
            throw new FeatureFlagValidationException(violations);
        }
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(value, "value");
        name = FeatureFlagRules.storedName(name);
        sharedWorkspaces = List.copyOf(sharedWorkspaces);
    }

    /**
     * Reads a request body. Every fault in the body is collected, so one response can report them all. Unknown
     * properties are reported by name; {@code workspaceName} and {@code timezone} are unknown properties.
     *
     * @param body the parsed JSON body
     * @return the feature flag request
     * @throws FeatureFlagValidationException with one violation per broken rule; nothing is built then
     */
    public static FeatureFlag fromJson(JsonNode body) {
        Objects.requireNonNull(body, "body");
        if (!body.isObject()) {
            throw new FeatureFlagValidationException(List.of(
                    new FieldViolation("body", FieldViolation.INVALID, "Request body must be a JSON object.")));
        }
        List<FieldViolation> violations = new ArrayList<>();
        for (String property : body.propertyNames()) {
            if (!PROPERTIES.contains(property)) {
                violations.add(new FieldViolation(property, FieldViolation.UNKNOWN_PROPERTY,
                        "Property '" + property + "' is not allowed."));
            }
        }

        String name = null;
        JsonNode nameNode = body.get("name");
        if (present(nameNode) && !nameNode.isString()) {
            violations.add(invalid("name", "Name must be a JSON string."));
        } else {
            name = text(nameNode);
            FeatureFlagRules.nameViolation(name).ifPresent(violations::add);
        }

        String description = null;
        JsonNode descriptionNode = body.get("description");
        if (present(descriptionNode) && !descriptionNode.isString()) {
            violations.add(invalid("description", "Description must be a JSON string."));
        } else {
            description = text(descriptionNode);
            FeatureFlagRules.descriptionViolation(description).ifPresent(violations::add);
        }

        UUID workspaceId = null;
        JsonNode workspaceNode = body.get("workspaceId");
        if (!present(workspaceNode)) {
            violations.add(new FieldViolation("workspaceId", FieldViolation.REQUIRED,
                    "Workspace identifier is required."));
        } else {
            workspaceId = uuidOrNull(workspaceNode);
            if (workspaceId == null) {
                violations.add(invalid("workspaceId", "Workspace identifier must be a UUID."));
            }
        }

        UUID environmentId = null;
        JsonNode environmentNode = body.get("environmentId");
        if (!present(environmentNode)) {
            violations.add(new FieldViolation("environmentId", FieldViolation.REQUIRED,
                    "Environment identifier is required."));
        } else {
            environmentId = uuidOrNull(environmentNode);
            if (environmentId == null) {
                violations.add(invalid("environmentId", "Environment identifier must be a UUID."));
            }
        }

        List<UUID> shared = new ArrayList<>();
        JsonNode sharedNode = body.get("sharedWorkspaces");
        if (present(sharedNode)) {
            if (!sharedNode.isArray()) {
                violations.add(invalid("sharedWorkspaces", "sharedWorkspaces must be a JSON array."));
            } else {
                Optional<FieldViolation> tooMany = FeatureFlagRules.sharedWorkspacesLengthViolation(sharedNode.size());
                if (tooMany.isPresent()) {
                    violations.add(tooMany.get());
                } else {
                    for (int index = 0; index < sharedNode.size(); index++) {
                        UUID shareId = uuidOrNull(sharedNode.get(index));
                        if (shareId == null) {
                            violations.add(invalid("sharedWorkspaces[" + index + "]",
                                    "Shared workspace identifier must be a UUID."));
                        } else {
                            shared.add(shareId);
                        }
                    }
                }
            }
        }

        FeatureFlagType type = null;
        JsonNode typeNode = body.get("type");
        if (!present(typeNode)) {
            violations.add(new FieldViolation("type", FieldViolation.REQUIRED, "Type is required."));
        } else {
            type = typeNode.isString() ? FeatureFlagType.fromWireName(typeNode.asString()).orElse(null) : null;
            if (type == null) {
                violations.add(invalid("type", "Type must be one of BOOLEAN, ROLE-BASED, USER-BASED, JWT-CLAIM, "
                        + "HTTP-HEADER, REQUEST-BODY or SCHEDULED."));
            }
        }

        FeatureFlagValue value = null;
        JsonNode valueNode = body.get("value");
        if (!present(valueNode)) {
            violations.add(new FieldViolation("value", FieldViolation.REQUIRED, "Value is required."));
        } else if (type != null) {
            try {
                value = FeatureFlagValue.of(type, valueNode);
            } catch (FeatureFlagValidationException exception) {
                violations.addAll(exception.violations());
            }
        }

        boolean status = false;
        JsonNode statusNode = body.get("status");
        if (statusNode != null) {
            if (statusNode.isBoolean()) {
                status = statusNode.booleanValue();
            } else {
                violations.add(invalid("status", "Status must be a JSON boolean."));
            }
        }

        if (!violations.isEmpty()) {
            throw new FeatureFlagValidationException(violations);
        }
        return new FeatureFlag(name, description, workspaceId, environmentId, shared, type, value, status);
    }

    private static boolean present(@Nullable JsonNode node) {
        return node != null && !node.isNull();
    }

    private static @Nullable String text(@Nullable JsonNode node) {
        return present(node) && node.isString() ? node.asString() : null;
    }

    private static @Nullable UUID uuidOrNull(@Nullable JsonNode node) {
        if (!present(node) || !node.isString()) {
            return null;
        }
        String text = node.asString();
        return UUID_TEXT.matcher(text).matches() ? UUID.fromString(text) : null;
    }

    private static FieldViolation invalid(String field, String message) {
        return new FieldViolation(field, FieldViolation.INVALID, message);
    }
}
