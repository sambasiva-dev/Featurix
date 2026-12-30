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
 * Allows a write on an administration route (roles, users, assignments, environments, workflows) only to an
 * administrator: the bootstrap token, or a registered user assigned {@code Admin}. It fails closed: a missing or
 * unreadable authentication and an empty result are explicit denials, because the framework treats an empty result as
 * an approval. A repository error is not caught here; it reaches the caller as a server error and never as an allow.
 */
@Component
public class AdministrationAccessManager implements ReactiveAuthorizationManager<AuthorizationContext> {

    private final AccessAuthorizer authorizer;

    /**
     * Creates the manager.
     *
     * @param authorizer decides from the token and the stored profile
     */
    public AdministrationAccessManager(AccessAuthorizer authorizer) {
        this.authorizer = authorizer;
    }

    @Override
    public Mono<AuthorizationResult> authorize(Mono<Authentication> authentication, AuthorizationContext context) {
        return JwtAccess.tokenOf(authentication)
                .flatMap(authorizer::administration)
                .<AuthorizationResult>map(decision -> decision.allowed()
                        ? new AuthorizationDecision(true)
                        : Denial.deny(context.getExchange(), decision.reason()))
                .switchIfEmpty(Mono.fromSupplier(() -> Denial.deny(context.getExchange(), DenialReason.NOT_AN_ADMINISTRATOR)));
    }
}
