package io.featurix.exception;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.featurix.core.role.RoleRules;
import io.featurix.core.workflow.WorkflowSequenceIssue;
import io.featurix.core.workflow.WorkflowRules;
import io.featurix.role.model.RoleRequest;
import io.featurix.workflow.model.WorkflowRequest;
import io.featurix.workspace.model.WorkspaceRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.core.MethodParameter;
import org.springframework.validation.BindingResult;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

/**
 * Translates Bean Validation and sequence failures into deterministic field errors. Messages depend on the request
 * type, because workflow limits differ from environment limits; the type is read from the request itself, never from
 * a binding name.
 */
final class FieldErrors {

    /** Which set of limits a request body is validated against; the messages quote that set's limits. */
    private enum Rules {
        ENVIRONMENT, WORKFLOW, ROLE
    }

    private FieldErrors() {
    }

    private static Rules rulesOf(Object target) {
        if (target instanceof RoleRequest) {
            return Rules.ROLE;
        }
        return target instanceof WorkflowRequest || target instanceof WorkspaceRequest
                ? Rules.WORKFLOW : Rules.ENVIRONMENT;
    }

    private static Rules rulesOf(Class<?> parameterType) {
        if (RoleRequest.class.equals(parameterType)) {
            return Rules.ROLE;
        }
        return WorkflowRequest.class.equals(parameterType) || WorkspaceRequest.class.equals(parameterType)
                ? Rules.WORKFLOW : Rules.ENVIRONMENT;
    }

    /**
     * Maps the field errors of a bound request body.
     *
     * @param bindingResult binding result of the request body
     * @return one error per field, the most informative one
     */
    static List<FieldError> fromBinding(BindingResult bindingResult) {
        Rules rules = rulesOf(bindingResult.getTarget());
        Map<String, FieldError> byField = new LinkedHashMap<>();
        for (org.springframework.validation.FieldError springError : bindingResult.getFieldErrors()) {
            mergeError(byField, constraintError(springError.getField(), springError.getCode(),
                    springError.getCodes(), rules));
        }
        return List.copyOf(byField.values());
    }

    /**
     * Maps method-level validation failures, such as a body or parameter that broke its constraints.
     *
     * @param exception method validation failure
     * @return one error per field, the most informative one
     */
    static List<FieldError> fromMethodValidation(HandlerMethodValidationException exception) {
        Map<String, FieldError> byField = new LinkedHashMap<>();
        for (ParameterValidationResult result : exception.getParameterValidationResults()) {
            MethodParameter parameter = result.getMethodParameter();
            Rules rules = rulesOf(parameter.getParameterType());
            String field = parameterName(parameter);
            for (MessageSourceResolvable error : result.getResolvableErrors()) {
                if (error instanceof org.springframework.validation.FieldError springError) {
                    mergeError(byField, constraintError(springError.getField(), springError.getCode(),
                            springError.getCodes(), rules));
                } else {
                    mergeError(byField, constraintError(field, firstCode(error.getCodes()), error.getCodes(),
                            rules));
                }
            }
        }
        for (MessageSourceResolvable error : exception.getCrossParameterValidationResults()) {
            mergeError(byField, constraintError("request", firstCode(error.getCodes()), error.getCodes(),
                    Rules.ENVIRONMENT));
        }
        return List.copyOf(byField.values());
    }

    /**
     * Maps a workflow sequence that repeats an environment or names an unknown one. Each offending entry is reported at
     * its own index.
     *
     * @param issues issues in sequence order
     * @return one error per offending entry
     */
    static List<FieldError> fromSequence(List<WorkflowSequenceIssue> issues) {
        List<FieldError> errors = new ArrayList<>();
        for (WorkflowSequenceIssue issue : issues) {
            String field = "environmentIds[" + issue.index() + "]";
            if (issue.code() == WorkflowSequenceIssue.Code.DUPLICATE) {
                errors.add(new FieldError(field, "DUPLICATE", "This environment is already in the sequence."));
            } else {
                errors.add(new FieldError(field, "UNKNOWN_ENVIRONMENT",
                        "No environment exists with this identifier."));
            }
        }
        return errors;
    }

    /**
     * Maps one constraint violation to a deterministic field error.
     */
    private static FieldError constraintError(String field, @Nullable String code, @Nullable String[] codes,
            Rules rules) {
        String safeField = field == null || field.isBlank() ? "request" : field;
        boolean sequenceEntry = safeField.startsWith("environmentIds[");
        if (hasConstraint(code, codes, "NotNull", "NotBlank", "NotEmpty")) {
            return new FieldError(safeField, "REQUIRED", requiredMessage(safeField, sequenceEntry));
        }
        if (hasConstraint(code, codes, "Size", "Length")) {
            if ("description".equals(safeField)) {
                String limit = switch (rules) {
                    case ROLE -> String.valueOf(RoleRules.DESCRIPTION_MAX_LENGTH);
                    case WORKFLOW -> String.valueOf(WorkflowRules.DESCRIPTION_MAX_LENGTH);
                    case ENVIRONMENT -> "500";
                };
                return new FieldError(safeField, "MAX_LENGTH", "Description must be at most " + limit + " characters.");
            }
            if ("environmentIds".equals(safeField)) {
                return new FieldError(safeField, "INVALID_LENGTH", "Provide between " + WorkflowRules.SEQUENCE_MIN
                        + " and " + WorkflowRules.SEQUENCE_MAX + " environment identifiers.");
            }
            String limits = switch (rules) {
                case ROLE -> RoleRules.NAME_MIN_LENGTH + " and " + RoleRules.NAME_MAX_LENGTH;
                case WORKFLOW -> WorkflowRules.NAME_MIN_LENGTH + " and " + WorkflowRules.NAME_MAX_LENGTH;
                case ENVIRONMENT -> "1 and 36";
            };
            return new FieldError(safeField, "INVALID_LENGTH", "Name must be between " + limits + " characters.");
        }
        if (hasConstraint(code, codes, "Pattern")) {
            if (sequenceEntry) {
                return new FieldError(safeField, "INVALID_UUID",
                        "The environment identifier must be a valid UUID.");
            }
            if ("defaultWorkflowId".equals(safeField)) {
                return new FieldError(safeField, "INVALID_UUID",
                        "The default workflow identifier must be a valid UUID.");
            }
            if ("description".equals(safeField)) {
                return new FieldError(safeField, "INVALID_FORMAT",
                        "Description must not contain the NUL character.");
            }
            if ("name".equals(safeField) && rules == Rules.ROLE) {
                return new FieldError(safeField, "INVALID_FORMAT",
                        "Name may contain only letters, digits and hyphens.");
            }
            if ("name".equals(safeField)) {
                return new FieldError(safeField, "INVALID_FORMAT", "Name may contain only letters, digits, spaces "
                        + "and hyphens, and must start and end with a letter or digit.");
            }
        }
        return new FieldError(safeField, "INVALID", "The value provided for '" + safeField + "' is invalid.");
    }

    private static String requiredMessage(String field, boolean sequenceEntry) {
        if (sequenceEntry) {
            return "Environment identifier is required.";
        }
        if ("name".equals(field)) {
            return "Name is required.";
        }
        if ("description".equals(field)) {
            return "Description is required.";
        }
        if ("environmentIds".equals(field)) {
            return "Environment identifiers are required.";
        }
        if ("defaultWorkflowId".equals(field)) {
            return "Default workflow identifier is required.";
        }
        return "Field '" + field + "' is required.";
    }

    /**
     * Keeps the most informative error for a field: required beats length, length beats format, and the remaining
     * codes come last.
     */
    private static void mergeError(Map<String, FieldError> byField, FieldError candidate) {
        byField.merge(candidate.field(), candidate, (existing, replacement) ->
                severity(replacement.code()) < severity(existing.code()) ? replacement : existing);
    }

    private static int severity(String code) {
        return switch (code) {
            case "REQUIRED" -> 0;
            case "INVALID_LENGTH", "MAX_LENGTH" -> 1;
            case "INVALID_UUID", "INVALID_FORMAT" -> 2;
            default -> 3;
        };
    }

    private static boolean hasConstraint(@Nullable String code, @Nullable String[] codes, String... constraints) {
        for (String candidate : candidateCodes(code, codes)) {
            for (String constraint : constraints) {
                if (candidate.equals(constraint) || candidate.startsWith(constraint + ".")) {
                    return true;
                }
            }
        }
        return false;
    }

    private static List<String> candidateCodes(@Nullable String code, @Nullable String[] codes) {
        List<String> candidates = new ArrayList<>();
        if (code != null) {
            candidates.add(code);
        }
        if (codes != null) {
            for (String candidate : codes) {
                if (candidate != null) {
                    candidates.add(candidate);
                }
            }
        }
        return candidates;
    }

    @Nullable
    private static String firstCode(@Nullable String[] codes) {
        if (codes != null && codes.length > 0) {
            return codes[0];
        }
        return null;
    }

    private static String parameterName(MethodParameter parameter) {
        String name = parameter.getParameterName();
        if (name != null && !name.isBlank()) {
            return name;
        }
        if (parameter.getParameterIndex() >= 0) {
            return "arg" + parameter.getParameterIndex();
        }
        return "request";
    }
}
