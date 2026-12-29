package io.featurix.security;

import java.util.Locale;

import io.featurix.exception.ProblemFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

/**
 * Answers every unauthenticated request with a 401 {@code application/problem+json} body and a
 * {@code WWW-Authenticate: Bearer} challenge. The challenge adds {@code error="invalid_token"} only when a bearer
 * token was presented. One WARN line records the request id, method, path and a {@link FailureReason}; neither the
 * token nor the exception text is logged or returned.
 */
public final class ProblemAuthenticationEntryPoint implements ServerAuthenticationEntryPoint {

    private static final Logger LOGGER = LoggerFactory.getLogger(ProblemAuthenticationEntryPoint.class);
    private static final String BEARER = "Bearer";
    private static final String BEARER_PREFIX = "bearer ";

    private final ProblemResponseWriter writer;

    /**
     * Creates the entry point.
     *
     * @param jsonMapper application JSON mapper used to write the problem body
     */
    public ProblemAuthenticationEntryPoint(JsonMapper jsonMapper) {
        this.writer = new ProblemResponseWriter(jsonMapper);
    }

    @Override
    public Mono<Void> commence(ServerWebExchange exchange, AuthenticationException exception) {
        FailureReason reason = FailureReasonMapper.reasonFor(exception);
        LOGGER.warn("Request rejected requestId={} method={} path={} reason={}", exchange.getRequest().getId(),
                exchange.getRequest().getMethod(), exchange.getRequest().getPath().value(), reason.text());
        String challenge = tokenPresented(exchange) ? BEARER + " error=\"invalid_token\"" : BEARER;
        return writer.write(exchange, ProblemFactory.unauthorized(exchange), challenge);
    }

    private static boolean tokenPresented(ServerWebExchange exchange) {
        String header = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        return header != null && header.toLowerCase(Locale.ROOT).startsWith(BEARER_PREFIX)
                && !header.substring(BEARER_PREFIX.length()).isBlank();
    }
}
