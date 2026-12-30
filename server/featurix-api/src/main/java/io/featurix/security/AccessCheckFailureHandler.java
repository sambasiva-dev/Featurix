package io.featurix.security;

import io.featurix.exception.ProblemFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebExceptionHandler;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

/**
 * Answers a failed access check with a 500 {@code application/problem+json} body. The security filter chain and the
 * flag create filter run before the controller advice, which cannot reach them, so their one failure type is handled
 * here and nothing else is: every other error keeps its existing handler. One ERROR line records the request id,
 * method, path and the type of the cause, never the token, the identity or any message text.
 */
@Component
@Order(-2)
public class AccessCheckFailureHandler implements WebExceptionHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(AccessCheckFailureHandler.class);

    private final ProblemResponseWriter writer;

    /**
     * Creates the handler.
     *
     * @param jsonMapper application JSON mapper used to write the problem body
     */
    public AccessCheckFailureHandler(JsonMapper jsonMapper) {
        this.writer = new ProblemResponseWriter(jsonMapper);
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable failure) {
        if (!(failure instanceof AccessCheckFailedException)) {
            return Mono.error(failure);
        }
        Throwable cause = failure.getCause() == null ? failure : failure.getCause();
        LOGGER.error("Access check failed requestId={} method={} path={} cause={}", exchange.getRequest().getId(),
                exchange.getRequest().getMethod(), exchange.getRequest().getPath().value(),
                cause.getClass().getName());
        return writer.write(exchange, ProblemFactory.internalServerError(exchange), null);
    }
}
