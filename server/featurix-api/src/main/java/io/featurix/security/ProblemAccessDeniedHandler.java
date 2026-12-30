package io.featurix.security;

import io.featurix.exception.ProblemFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

/**
 * Answers an authenticated caller who lacks the needed authority with a 403 {@code application/problem+json} body and
 * no {@code WWW-Authenticate} challenge. The reason is the one a manager or filter stored on the exchange with
 * {@link Denial}, or {@link FailureReason#NOT_AN_ADMINISTRATOR} when none was stored. One WARN line records the
 * request id, method, path and the reason; neither
 * the token nor the exception text is logged or returned.
 */
public final class ProblemAccessDeniedHandler implements ServerAccessDeniedHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(ProblemAccessDeniedHandler.class);

    private final ProblemResponseWriter writer;

    /**
     * Creates the handler.
     *
     * @param jsonMapper application JSON mapper used to write the problem body
     */
    public ProblemAccessDeniedHandler(JsonMapper jsonMapper) {
        this.writer = new ProblemResponseWriter(jsonMapper);
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, AccessDeniedException denied) {
        LOGGER.warn("Request forbidden requestId={} method={} path={} reason={}", exchange.getRequest().getId(),
                exchange.getRequest().getMethod(), exchange.getRequest().getPath().value(),
                Denial.reasonFor(exchange, denied).text());
        return writer.write(exchange, ProblemFactory.forbidden(exchange), null);
    }
}
