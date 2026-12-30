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
 * Allows a read of the user registry to an administrator or to a holder of {@code Manage-Workspace} on any
 * environment, decided by grant and never by role name. It fails closed like the other managers: an empty result is
 * an explicit denial and a repository error propagates.
 */
@Component
public class UserReadAccessManager implements ReactiveAuthorizationManager<AuthorizationContext> {

    private final AccessAuthorizer authorizer;

    /**
     * Creates the manager.
     *
     * @param authorizer decides from the token and the stored profile
     */
    public UserReadAccessManager(AccessAuthorizer authorizer) {
        this.authorizer = authorizer;
    }

    @Override
    public Mono<AuthorizationResult> authorize(Mono<Authentication> authentication, AuthorizationContext context) {
        return JwtAccess.tokenOf(authentication)
                .flatMap(authorizer::userRead)
                .<AuthorizationResult>map(decision -> decision.allowed()
                        ? new AuthorizationDecision(true)
                        : Denial.deny(context.getExchange(), decision.reason()))
                .switchIfEmpty(Mono.fromSupplier(() -> Denial.deny(context.getExchange(), DenialReason.USER_NOT_REGISTERED)));
    }
}
