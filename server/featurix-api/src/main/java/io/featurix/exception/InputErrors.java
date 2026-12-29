package io.featurix.exception;

import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.TypeMismatchException;
import org.springframework.core.MethodParameter;
import org.springframework.web.server.ServerWebInputException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.exc.MismatchedInputException;
import tools.jackson.databind.exc.UnrecognizedPropertyException;

/**
 * Names the one field that made a request unreadable, when the cause can be pinned to a field: a malformed identifier
 * in the path or body, an unknown property, or a value of the wrong type.
 */
final class InputErrors {

    /** Field name used when a malformed identifier cannot be traced to a parameter. */
    private static final String FALLBACK_ENVIRONMENT_FIELD = "environmentId";

    /** Causes are followed this far at most, so a malformed cause chain cannot loop. */
    private static final int MAX_CAUSE_DEPTH = 32;

    private InputErrors() {
    }

    /**
     * Returns the field error that explains an unreadable request, or {@code null} when no single field is to blame.
     *
     * @param exception input failure
     * @return field error, or {@code null}
     */
    @Nullable
    static FieldError fieldErrorFor(Throwable exception) {
        FieldError invalidUuid = invalidUuid(exception);
        if (invalidUuid != null) {
            return invalidUuid;
        }
        UnrecognizedPropertyException unknownProperty = findCause(exception, UnrecognizedPropertyException.class);
        if (unknownProperty != null) {
            String field = unknownProperty.getPropertyName();
            if (field == null || field.isBlank()) {
                field = describePath(unknownProperty.getPath());
            }
            return new FieldError(field, "UNKNOWN_PROPERTY", "Property '" + field + "' is not allowed.");
        }
        MismatchedInputException mismatchedInput = findCause(exception, MismatchedInputException.class);
        if (mismatchedInput != null) {
            String field = describePath(mismatchedInput.getPath());
            return new FieldError(field, "INVALID_FORMAT", "The value provided for '" + field + "' is invalid.");
        }
        return null;
    }

    @Nullable
    private static FieldError invalidUuid(Throwable exception) {
        ServerWebInputException serverInput = findCause(exception, ServerWebInputException.class);
        if (serverInput == null) {
            return null;
        }
        MethodParameter parameter = serverInput.getMethodParameter();
        if (parameter == null || parameter.getParameterType() != UUID.class) {
            return null;
        }
        String field = parameter.getParameterName();
        if (field == null || field.isBlank()) {
            TypeMismatchException mismatch = findCause(exception, TypeMismatchException.class);
            field = mismatch != null ? mismatch.getPropertyName() : null;
        }
        if (field == null || field.isBlank()) {
            field = FALLBACK_ENVIRONMENT_FIELD;
        }
        if ("workflowId".equals(field)) {
            return new FieldError(field, "INVALID_UUID", "The workflow identifier must be a valid UUID.");
        }
        if ("workspaceId".equals(field)) {
            return new FieldError(field, "INVALID_UUID", "The workspace identifier must be a valid UUID.");
        }
        if ("roleId".equals(field)) {
            return new FieldError(field, "INVALID_UUID", "The role identifier must be a valid UUID.");
        }
        if ("featureId".equals(field)) {
            return new FieldError(field, "INVALID_UUID", "The feature identifier must be a valid UUID.");
        }
        return new FieldError(field, "INVALID_UUID", "The environment identifier must be a valid UUID.");
    }

    /**
     * Renders the path to the offending value, such as {@code environmentIds[1]}, keeping array indexes so an entry
     * is reported at its own position.
     */
    private static String describePath(List<JacksonException.Reference> path) {
        StringBuilder field = new StringBuilder();
        for (JacksonException.Reference reference : path) {
            String propertyName = reference.getPropertyName();
            if (propertyName != null && !propertyName.isBlank()) {
                if (!field.isEmpty()) {
                    field.append('.');
                }
                field.append(propertyName);
            }
            if (reference.getIndex() >= 0) {
                field.append('[').append(reference.getIndex()).append(']');
            }
        }
        return field.isEmpty() ? "body" : field.toString();
    }

    @Nullable
    private static <T extends Throwable> T findCause(@Nullable Throwable throwable, Class<T> type) {
        Throwable current = throwable;
        for (int depth = 0; current != null && depth < MAX_CAUSE_DEPTH; depth++) {
            if (type.isInstance(current)) {
                return type.cast(current);
            }
            if (current.getCause() == current) {
                break;
            }
            current = current.getCause();
        }
        return null;
    }
}
