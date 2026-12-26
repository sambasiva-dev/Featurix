package io.featurix.exception;

import java.net.URI;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.web.server.ServerWebExchange;

/**
 * Builds RFC 7807 problem details with stable titles, details, types, and request instances.
 */
public final class ProblemFactory {

    private static final String TYPE_BASE = "https://featurix.io/problems/";

    private ProblemFactory() {
    }

    /**
     * Creates a 400 problem for one or more field validation errors.
     *
     * @param exchange current exchange providing the request instance path
     * @param errors field-level validation errors
     * @return problem details
     */
    public static ProblemDetail validationFailed(ServerWebExchange exchange, List<FieldError> errors) {
        return create(exchange, HttpStatus.BAD_REQUEST, "validation-failed", "Request validation failed",
                "One or more fields failed validation.", errors);
    }

    /**
     * Creates a 400 problem for an unparseable or missing request body.
     *
     * @param exchange current exchange providing the request instance path
     * @return problem details
     */
    public static ProblemDetail malformedRequest(ServerWebExchange exchange) {
        return create(exchange, HttpStatus.BAD_REQUEST, "malformed-request", "Malformed request",
                "The request body could not be parsed as JSON.", null);
    }

    /**
     * Creates a 400 problem for an unsupported request content type.
     *
     * @param exchange current exchange providing the request instance path
     * @return problem details
     */
    public static ProblemDetail unsupportedMediaType(ServerWebExchange exchange) {
        return create(exchange, HttpStatus.BAD_REQUEST, "unsupported-media-type", "Unsupported content type",
                "The request content type is not supported; expected application/json.", null);
    }

    /**
     * Creates a 404 problem for an environment that does not exist.
     *
     * @param exchange current exchange providing the request instance path
     * @return problem details
     */
    public static ProblemDetail notFound(ServerWebExchange exchange) {
        return create(exchange, HttpStatus.NOT_FOUND, "environment-not-found", "Environment not found",
                "The requested environment does not exist.", null);
    }

    /**
     * Creates a 409 problem for a duplicate environment name.
     *
     * @param exchange current exchange providing the request instance path
     * @return problem details
     */
    public static ProblemDetail duplicateName(ServerWebExchange exchange) {
        return create(exchange, HttpStatus.CONFLICT, "environment-name-conflict", "Environment name conflict",
                "An environment with the same name already exists.", null);
    }

    /**
     * Creates a 409 problem for an update that could not be applied because of concurrent changes.
     *
     * @param exchange current exchange providing the request instance path
     * @return problem details
     */
    public static ProblemDetail concurrentUpdate(ServerWebExchange exchange) {
        return create(exchange, HttpStatus.CONFLICT, "environment-concurrent-update", "Concurrent update conflict",
                "The environment was changed by another request. Retry the update.", null);
    }

    /**
     * Creates a 412 problem for a failed {@code If-Match} precondition.
     *
     * @param exchange current exchange providing the request instance path
     * @return problem details
     */
    public static ProblemDetail preconditionFailed(ServerWebExchange exchange) {
        return create(exchange, HttpStatus.PRECONDITION_FAILED, "precondition-failed", "Precondition failed",
                "The If-Match header does not match the current version of the environment.", null);
    }

    /**
     * Creates a problem for a request the framework rejected, keeping its status.
     *
     * @param exchange current exchange providing the request instance path
     * @param status framework response status
     * @return problem details
     */
    public static ProblemDetail requestRejected(ServerWebExchange exchange, HttpStatusCode status) {
        HttpStatus known = HttpStatus.valueOf(status.value());
        return create(exchange, known, "request-rejected", known.getReasonPhrase(),
                "The request could not be processed.", null);
    }

    /**
     * Creates a generic 500 problem without internal exception details.
     *
     * @param exchange current exchange providing the request instance path
     * @return problem details
     */
    public static ProblemDetail internalServerError(ServerWebExchange exchange) {
        return create(exchange, HttpStatus.INTERNAL_SERVER_ERROR, "internal-server-error", "Internal Server Error",
                "An unexpected error occurred.", null);
    }

    private static ProblemDetail create(ServerWebExchange exchange, HttpStatus status, String type, String title,
            String detail, List<FieldError> errors) {
        ProblemDetail problem = ProblemDetail.forStatus(status);
        problem.setType(URI.create(TYPE_BASE + type));
        problem.setTitle(title);
        problem.setDetail(detail);
        problem.setInstance(URI.create(exchange.getRequest().getPath().value()));
        if (errors != null && !errors.isEmpty()) {
            problem.setProperty("errors", errors);
        }
        return problem;
    }
}
