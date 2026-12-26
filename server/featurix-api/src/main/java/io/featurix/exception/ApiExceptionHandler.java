package io.featurix.exception;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.featurix.environment.ConcurrentEnvironmentUpdateException;
import io.featurix.environment.DuplicateEnvironmentNameException;
import io.featurix.environment.EnvironmentNotFoundException;
import io.featurix.environment.PreconditionFailedException;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.core.MethodParameter;
import org.springframework.core.codec.DecodingException;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BindingResult;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.bind.support.WebExchangeBindException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.ServerWebInputException;
import org.springframework.web.server.UnsupportedMediaTypeStatusException;
import tools.jackson.databind.exc.MismatchedInputException;
import tools.jackson.databind.exc.UnrecognizedPropertyException;

/**
 * Reusable RFC 7807 exception handling for Featurix WebFlux APIs. Every error response uses
 * {@code application/problem+json} with fixed titles, details, and field error codes; internal
 * exception details and stack traces are never exposed.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /**
     * Maps Bean Validation failures on a request body to a 400 problem with field errors.
     *
     * @param exception binding exception containing validation and binding errors
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(WebExchangeBindException.class)
    public ResponseEntity<ProblemDetail> handleValidation(WebExchangeBindException exception,
            ServerWebExchange exchange) {
        List<FieldError> errors = mapFieldErrors(exception.getBindingResult());
        return problemResponse(ProblemFactory.validationFailed(exchange, errors));
    }

    /**
     * Maps method-level validation failures to a 400 problem with field errors.
     *
     * @param exception method validation exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ProblemDetail> handleMethodValidation(HandlerMethodValidationException exception,
            ServerWebExchange exchange) {
        Map<String, FieldError> byField = new LinkedHashMap<>();
        for (ParameterValidationResult result : exception.getParameterValidationResults()) {
            String field = parameterName(result.getMethodParameter());
            for (MessageSourceResolvable error : result.getResolvableErrors()) {
                if (error instanceof org.springframework.validation.FieldError springError) {
                    mergeError(byField, mapConstraintViolation(springError.getField(), springError.getCode(),
                            springError.getCodes()));
                } else {
                    mergeError(byField, mapConstraintViolation(field, firstCode(error.getCodes()), error.getCodes()));
                }
            }
        }
        for (MessageSourceResolvable error : exception.getCrossParameterValidationResults()) {
            mergeError(byField,
                    mapConstraintViolation("request", firstCode(error.getCodes()), error.getCodes()));
        }
        return problemResponse(ProblemFactory.validationFailed(exchange, List.copyOf(byField.values())));
    }

    /**
     * Maps unreadable, malformed, unknown-property, or invalid-path-variable requests to a 400 problem.
     *
     * @param exception server input exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(ServerWebInputException.class)
    public ResponseEntity<ProblemDetail> handleServerWebInput(ServerWebInputException exception,
            ServerWebExchange exchange) {
        return problemResponse(unreadableInputProblem(exception, exchange));
    }

    /**
     * Maps request decoding failures to a 400 problem.
     *
     * @param exception decoding exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(DecodingException.class)
    public ResponseEntity<ProblemDetail> handleDecoding(DecodingException exception, ServerWebExchange exchange) {
        return problemResponse(unreadableInputProblem(exception, exchange));
    }

    /**
     * Maps unsupported request media types to 400 as required by the Environment API contract.
     *
     * @param exception unsupported media type exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(UnsupportedMediaTypeStatusException.class)
    public ResponseEntity<ProblemDetail> handleUnsupportedMediaType(UnsupportedMediaTypeStatusException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.unsupportedMediaType(exchange));
    }

    /**
     * Maps an unknown environment to a 404 problem.
     *
     * @param exception not found exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(EnvironmentNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleNotFound(EnvironmentNotFoundException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.notFound(exchange));
    }

    /**
     * Maps a duplicate environment name to a 409 problem.
     *
     * @param exception duplicate name exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(DuplicateEnvironmentNameException.class)
    public ResponseEntity<ProblemDetail> handleDuplicateName(DuplicateEnvironmentNameException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.duplicateName(exchange));
    }

    /**
     * Maps an update that kept losing to concurrent changes to a 409 problem the client may retry.
     *
     * @param exception concurrent update exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(ConcurrentEnvironmentUpdateException.class)
    public ResponseEntity<ProblemDetail> handleConcurrentUpdate(ConcurrentEnvironmentUpdateException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.concurrentUpdate(exchange));
    }

    /**
     * Maps a failed {@code If-Match} precondition to a 412 problem.
     *
     * @param exception precondition failed exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(PreconditionFailedException.class)
    public ResponseEntity<ProblemDetail> handlePreconditionFailed(PreconditionFailedException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.preconditionFailed(exchange));
    }

    /**
     * Preserves the status of other framework errors (for example unknown route or method not allowed).
     *
     * @param exception framework status exception
     * @param exchange current exchange providing the request instance path
     * @return problem response with the framework status and headers
     */
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ProblemDetail> handleResponseStatus(ResponseStatusException exception,
            ServerWebExchange exchange) {
        ProblemDetail problem = ProblemFactory.requestRejected(exchange, exception.getStatusCode());
        return ResponseEntity.status(exception.getStatusCode())
                .headers(exception.getHeaders())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    /**
     * Maps any unexpected failure to a generic 500 problem without exception details.
     *
     * @param exception unexpected exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(Exception exception, ServerWebExchange exchange) {
        LOGGER.error("Unhandled error requestId={} processing {} {}", exchange.getRequest().getId(),
                exchange.getRequest().getMethod(), exchange.getRequest().getPath(), exception);
        return problemResponse(ProblemFactory.internalServerError(exchange));
    }

    private static ProblemDetail unreadableInputProblem(Throwable exception, ServerWebExchange exchange) {
        FieldError invalidUuid = invalidUuidError(exception);
        if (invalidUuid != null) {
            return ProblemFactory.validationFailed(exchange, List.of(invalidUuid));
        }
        UnrecognizedPropertyException unknownProperty = findCause(exception, UnrecognizedPropertyException.class);
        if (unknownProperty != null) {
            String field = unknownProperty.getPropertyName();
            if (field == null || field.isBlank()) {
                field = lastPathProperty(unknownProperty);
            }
            return ProblemFactory.validationFailed(exchange,
                    List.of(new FieldError(field, "UNKNOWN_PROPERTY",
                            "Property '" + field + "' is not allowed.")));
        }
        MismatchedInputException mismatchedInput = findCause(exception, MismatchedInputException.class);
        if (mismatchedInput != null) {
            String field = lastPathProperty(mismatchedInput);
            return ProblemFactory.validationFailed(exchange,
                    List.of(new FieldError(field, "INVALID_FORMAT",
                            "The value provided for '" + field + "' is invalid.")));
        }
        return ProblemFactory.malformedRequest(exchange);
    }

    @Nullable
    private static FieldError invalidUuidError(Throwable exception) {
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
            field = "environmentId";
        }
        return new FieldError(field, "INVALID_UUID", "The environment identifier must be a valid UUID.");
    }

    private static List<FieldError> mapFieldErrors(BindingResult bindingResult) {
        Map<String, FieldError> byField = new LinkedHashMap<>();
        for (org.springframework.validation.FieldError springError : bindingResult.getFieldErrors()) {
            mergeError(byField, mapConstraintViolation(springError.getField(), springError.getCode(),
                    springError.getCodes()));
        }
        return List.copyOf(byField.values());
    }

    private static FieldError mapConstraintViolation(String field, @Nullable String code, @Nullable String[] codes) {
        String safeField = field == null || field.isBlank() ? "request" : field;
        if (hasConstraint(code, codes, "NotNull", "NotBlank", "NotEmpty")) {
            String message = "name".equals(safeField) ? "Name is required."
                    : "Field '" + safeField + "' is required.";
            return new FieldError(safeField, "REQUIRED", message);
        }
        if (hasConstraint(code, codes, "Size", "Length")) {
            if ("description".equals(safeField)) {
                return new FieldError(safeField, "MAX_LENGTH", "Description must be at most 500 characters.");
            }
            return new FieldError(safeField, "INVALID_LENGTH", "Name must be between 1 and 36 characters.");
        }
        return new FieldError(safeField, "INVALID", "The value provided for '" + safeField + "' is invalid.");
    }

    private static void mergeError(Map<String, FieldError> byField, FieldError candidate) {
        byField.merge(candidate.field(), candidate, (existing, replacement) -> {
            if ("REQUIRED".equals(existing.code())) {
                return existing;
            }
            if ("REQUIRED".equals(replacement.code())) {
                return replacement;
            }
            return existing;
        });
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
        java.util.ArrayList<String> candidates = new java.util.ArrayList<>();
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

    private static String parameterName(@Nullable MethodParameter parameter) {
        if (parameter != null) {
            String name = parameter.getParameterName();
            if (name != null && !name.isBlank()) {
                return name;
            }
            if (parameter.getParameterIndex() >= 0) {
                return "arg" + parameter.getParameterIndex();
            }
        }
        return "request";
    }

    private static String lastPathProperty(MismatchedInputException exception) {
        List<tools.jackson.core.JacksonException.Reference> path = exception.getPath();
        for (int index = path.size() - 1; index >= 0; index--) {
            String propertyName = path.get(index).getPropertyName();
            if (propertyName != null && !propertyName.isBlank()) {
                return propertyName;
            }
        }
        return "body";
    }

    @Nullable
    private static <T extends Throwable> T findCause(@Nullable Throwable throwable, Class<T> type) {
        Throwable current = throwable;
        int depth = 0;
        while (current != null && depth < 32) {
            if (type.isInstance(current)) {
                return type.cast(current);
            }
            Throwable cause = current.getCause();
            if (cause == current) {
                break;
            }
            current = cause;
            depth++;
        }
        return null;
    }

    private static ResponseEntity<ProblemDetail> problemResponse(ProblemDetail problem) {
        return ResponseEntity.status(problem.getStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }
}
