package io.featurix.security;

import java.util.UUID;

import io.featurix.core.access.AccessDecision;
import io.featurix.core.access.AccessProfile;
import io.featurix.core.access.AccessRules;
import io.featurix.core.access.DenialReason;
import io.featurix.core.role.Responsibility;
import org.springframework.http.HttpMethod;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

/**
 * Decides who may create a feature flag, which depends on the environment named in the body and so cannot be decided
 * from the route alone. It acts only on {@code POST /api/v1/features}.
 *
 * <p>The bootstrap token and a stored administrator pass without the body being read, so their 400 and 413 answers are
 * the ones they always were. Anyone else has the body buffered (at most {@value BufferedJsonBody#MAX_BYTES} bytes) and
 * {@code environmentId} read leniently; the request goes on only when the caller holds {@code Manage-Flag} on that
 * environment, and the controller then sees the identical bytes. A body that cannot be decoded, a wrong content type,
 * a missing, null, malformed or unheld {@code environmentId} and an oversize body are all refused with the same 403
 * as the chain gives. It fails closed: an empty or failed lookup is never an allow, and a failed lookup is a 500.
 * Every buffer is released exactly once.
 */
public final class FlagCreateGuardFilter implements WebFilter {

    private static final String PATH = "/api/v1/features";

    private final AccessAuthorizer authorizer;
    private final BufferedJsonBody body;
    private final ProblemAccessDeniedHandler deniedHandler;

    /**
     * Creates the filter.
     *
     * @param authorizer loads the caller's profile
     * @param jsonMapper application JSON mapper used to read {@code environmentId}
     * @param deniedHandler handler that writes the 403 problem and the WARN line
     */
    public FlagCreateGuardFilter(AccessAuthorizer authorizer, JsonMapper jsonMapper,
            ProblemAccessDeniedHandler deniedHandler) {
        this.authorizer = authorizer;
        this.body = new BufferedJsonBody(jsonMapper);
        this.deniedHandler = deniedHandler;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        if (request.getMethod() != HttpMethod.POST || !PATH.equals(request.getPath().value())) {
            return chain.filter(exchange);
        }
        // The guard itself completes empty (a Mono of Void), so "no authentication" must be told apart before it runs.
        return ReactiveSecurityContextHolder.getContext()
                .map(SecurityContext::getAuthentication)
                .map(java.util.Optional::of)
                .defaultIfEmpty(java.util.Optional.empty())
                .flatMap(authentication -> authentication.isPresent()
                        ? guard(exchange, chain, authentication.get())
                        : deny(exchange, DenialReason.USER_NOT_REGISTERED));
    }

    private Mono<Void> guard(ServerWebExchange exchange, WebFilterChain chain, Authentication authentication) {
        if (!(authentication instanceof JwtAuthenticationToken token)) {
            return deny(exchange, DenialReason.USER_NOT_REGISTERED);
        }
        Jwt jwt = token.getToken();
        if (authorizer.isBootstrap(jwt)) {
            return chain.filter(exchange);
        }
        return authorizer.profile(jwt).flatMap(profile -> AccessRules.isAdministrator(profile)
                ? chain.filter(exchange)
                : guardNonAdministrator(exchange, chain, profile));
    }

    private Mono<Void> guardNonAdministrator(ServerWebExchange exchange, WebFilterChain chain,
            AccessProfile profile) {
        DenialReason refusal = profile.registered() ? DenialReason.MISSING_GRANT : DenialReason.USER_NOT_REGISTERED;
        if (!body.hasJsonContentType(exchange.getRequest())) {
            return deny(exchange, refusal);
        }
        return body.buffer(exchange.getRequest())
                .map(bytes -> new Buffered(bytes, decide(profile, bytes)))
                .onErrorResume(failure -> true, failure -> Mono.just(new Buffered(null, AccessDecision.deny(refusal))))
                .flatMap(buffered -> buffered.decision().allowed()
                        ? chain.filter(exchange.mutate()
                                .request(BufferedJsonBody.replay(exchange.getRequest(), buffered.bytes())).build())
                        : deny(exchange, buffered.decision().reason()));
    }

    /** One decision per body: the caller needs {@code Manage-Flag} on the environment the body names, directly or through the named workspace's team. */
    private AccessDecision decide(AccessProfile profile, byte[] bytes) {
        DenialReason refusal = profile.registered() ? DenialReason.MISSING_GRANT : DenialReason.USER_NOT_REGISTERED;
        var object = body.parseObject(bytes);
        UUID environment = object.flatMap(node -> BufferedJsonBody.uuidField(node, "environmentId")).orElse(null);
        if (environment == null) {
            return AccessDecision.deny(refusal);
        }
        UUID workspace = object.flatMap(node -> BufferedJsonBody.uuidField(node, "workspaceId")).orElse(null);
        return AccessRules.flagWrite(profile, Responsibility.MANAGE_FLAG, environment, workspace);
    }

    private Mono<Void> deny(ServerWebExchange exchange, DenialReason reason) {
        Denial.record(exchange, reason);
        return deniedHandler.handle(exchange, new AccessDeniedException("Access Denied"));
    }

    /** The buffered bytes and the decision taken on them; bytes are absent when the body was refused unread. */
    private record Buffered(byte[] bytes, AccessDecision decision) {
    }
}
