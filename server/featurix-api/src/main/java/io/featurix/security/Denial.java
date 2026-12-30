package io.featurix.security;

import io.featurix.core.access.DenialReason;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.web.server.ServerWebExchange;

/**
 * Carries the reason of an access denial from the place that decides to the handler that answers. An exception type
 * cannot hold it, so the reason travels as an exchange attribute that managers and the flag create filter set and
 * {@link ProblemAccessDeniedHandler} reads. Only the closed {@link DenialReason} set is stored, never a message, an
 * identity or a token.
 */
public final class Denial {

    /** Name of the exchange attribute that holds the {@link DenialReason}. */
    public static final String ATTRIBUTE = Denial.class.getName() + ".REASON";

    private Denial() {
    }

    /**
     * Stores the reason on the exchange and returns an explicit refusal for a chain manager to hand back. A manager
     * must never answer with an empty result, because the framework treats that as an approval.
     *
     * @param exchange current exchange
     * @param reason why the request is refused
     * @return a denied decision
     */
    public static AuthorizationDecision deny(ServerWebExchange exchange, DenialReason reason) {
        record(exchange, reason);
        return new AuthorizationDecision(false);
    }

    /**
     * Stores the reason on the exchange.
     *
     * @param exchange current exchange
     * @param reason why the request is refused
     */
    public static void record(ServerWebExchange exchange, DenialReason reason) {
        exchange.getAttributes().put(ATTRIBUTE, reason);
    }

    /**
     * Chooses the logged reason of a denial: the stored one, or {@link FailureReason#NOT_AN_ADMINISTRATOR} when
     * nothing was stored, which is the answer of the plain administration rule.
     *
     * @param exchange current exchange
     * @param denied the denial raised by the chain
     * @return the reason to log
     */
    public static FailureReason reasonFor(ServerWebExchange exchange, AccessDeniedException denied) {
        Object stored = exchange.getAttribute(ATTRIBUTE);
        if (stored instanceof DenialReason reason) {
            return switch (reason) {
                case NOT_AN_ADMINISTRATOR -> FailureReason.NOT_AN_ADMINISTRATOR;
                case USER_NOT_REGISTERED -> FailureReason.USER_NOT_REGISTERED;
                case MISSING_GRANT -> FailureReason.MISSING_GRANT;
            };
        }
        return FailureReasonMapper.reasonFor(denied);
    }
}
