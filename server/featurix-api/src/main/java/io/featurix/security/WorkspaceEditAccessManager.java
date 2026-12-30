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
 * Allows editing one workspace and every write of its team to whoever may write a workspace, or to a holder of
 * {@code Manage-Workspace} through that workspace's own team. It fails closed like the other managers: an empty result is an explicit denial with a reason, and a
 * repository error propagates and never allows.
 */
@Component
public class WorkspaceEditAccessManager implements ReactiveAuthorizationManager<AuthorizationContext> {

    /** Name of the path variable that holds the workspace identifier. */
    public static final String WORKSPACE_ID_VARIABLE = "workspaceId";

    private final AccessAuthorizer authorizer;

    /**
     * Creates the manager.
     *
     * @param authorizer decides from the token and the stored profile
     */
    public WorkspaceEditAccessManager(AccessAuthorizer authorizer) {
        this.authorizer = authorizer;
    }

    @Override
    public Mono<AuthorizationResult> authorize(Mono<Authentication> authentication, AuthorizationContext context) {
        return JwtAccess.tokenOf(authentication)
                .flatMap(token -> authorizer.workspaceEdit(token, String.valueOf(context.getVariables().get(WORKSPACE_ID_VARIABLE))))
                .<AuthorizationResult>map(decision -> decision.allowed()
                        ? new AuthorizationDecision(true)
                        : Denial.deny(context.getExchange(), decision.reason()))
                .switchIfEmpty(Mono.fromSupplier(
                        () -> Denial.deny(context.getExchange(), DenialReason.USER_NOT_REGISTERED)));
    }
}
