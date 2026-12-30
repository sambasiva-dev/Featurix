package io.featurix.security;

import io.featurix.core.access.DenialReason;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.authorization.ReactiveAuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.server.authorization.AuthorizationContext;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * Allows an update of one feature flag to an administrator or to a holder of {@code Edit-Flag} (directly or through
 * {@code Manage-Flag}) on the flag's stored environment. The flag is read only when its environment can matter. It
 * fails closed: an empty result is an explicit {@code MISSING_GRANT} denial, and a repository error propagates.
 */
@Component
public class FlagUpdateAccessManager implements ReactiveAuthorizationManager<AuthorizationContext> {

    /** Name of the path variable that holds the flag identifier. */
    public static final String FLAG_ID_VARIABLE = "featureId";

    private final AccessAuthorizer authorizer;

    /**
     * Creates the manager.
     *
     * @param authorizer decides from the token, the stored profile and the flag's environment
     */
    public FlagUpdateAccessManager(AccessAuthorizer authorizer) {
        this.authorizer = authorizer;
    }

    @Override
    public Mono<AuthorizationResult> authorize(Mono<Authentication> authentication, AuthorizationContext context) {
        Object flagId = context.getVariables().get(FLAG_ID_VARIABLE);
        return JwtAccess.tokenOf(authentication)
                .flatMap(token -> authorizer.flagUpdate(token, String.valueOf(flagId)))
                .<AuthorizationResult>map(decision -> decision.allowed()
                        ? new AuthorizationDecision(true)
                        : Denial.deny(context.getExchange(), decision.reason()))
                .switchIfEmpty(Mono.fromSupplier(
                        () -> Denial.deny(context.getExchange(), DenialReason.MISSING_GRANT)));
    }
}
