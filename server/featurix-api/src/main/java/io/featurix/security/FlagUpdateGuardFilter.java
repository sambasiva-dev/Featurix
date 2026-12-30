package io.featurix.security;

import java.util.Optional;
import java.util.UUID;

import io.featurix.core.access.AccessDecision;
import io.featurix.core.access.AccessProfile;
import io.featurix.core.access.AccessRules;
import io.featurix.core.access.DenialReason;
import io.featurix.core.role.Responsibility;
import io.featurix.featureflag.repository.FlagPlacement;
import org.springframework.http.HttpMethod;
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
 * Decides who may update a feature flag. It acts only on {@code PUT /api/v1/features/{id}}.
 *
 * <p>Order: the bootstrap token and a stored administrator pass unread; a caller holding {@code Edit-Flag} nowhere is
 * refused before any flag is read; a path id that is not a UUID and a flag that does not exist are refused; a direct
 * holder on the flag's environment passes with the body unread. Only a caller who holds the right through the owning
 * workspace's team alone has the body buffered, because the update may move the flag: the target {@code workspaceId}
 * must then also be usable through that workspace's team. The same bytes are replayed on an allow. It fails closed:
 * every step ends in an explicit decision and a failed lookup is an error, never an allow.
 */
public final class FlagUpdateGuardFilter implements WebFilter {

    private static final String PREFIX = "/api/v1/features/";

    private final AccessAuthorizer authorizer;
    private final BufferedJsonBody body;
    private final ProblemAccessDeniedHandler deniedHandler;

    /**
     * Creates the filter.
     *
     * @param authorizer loads the caller's profile and the flag's placement
     * @param jsonMapper application JSON mapper used to read {@code workspaceId}
     * @param deniedHandler handler that writes the 403 problem the chain gives
     */
    public FlagUpdateGuardFilter(AccessAuthorizer authorizer, JsonMapper jsonMapper,
            ProblemAccessDeniedHandler deniedHandler) {
        this.authorizer = authorizer;
        this.body = new BufferedJsonBody(jsonMapper);
        this.deniedHandler = deniedHandler;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String path = exchange.getRequest().getPath().value();
        if (exchange.getRequest().getMethod() != HttpMethod.PUT || !path.startsWith(PREFIX)
                || path.length() == PREFIX.length() || path.indexOf('/', PREFIX.length()) >= 0) {
            return chain.filter(exchange);
        }
        String flagId = path.substring(PREFIX.length());
        return ReactiveSecurityContextHolder.getContext()
                .map(SecurityContext::getAuthentication)
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .flatMap(authentication -> authentication.isPresent()
                        ? guard(exchange, chain, authentication.get(), flagId)
                        : deny(exchange, DenialReason.USER_NOT_REGISTERED));
    }

    private Mono<Void> guard(ServerWebExchange exchange, WebFilterChain chain, Authentication authentication,
            String flagId) {
        if (!(authentication instanceof JwtAuthenticationToken token)) {
            return deny(exchange, DenialReason.USER_NOT_REGISTERED);
        }
        Jwt jwt = token.getToken();
        if (authorizer.isBootstrap(jwt)) {
            return chain.filter(exchange);
        }
        return authorizer.profile(jwt).flatMap(profile -> {
            if (AccessRules.isAdministrator(profile)) {
                return chain.filter(exchange);
            }
            AccessDecision early = AccessRules.flagWriteSomewhere(profile, Responsibility.EDIT_FLAG);
            if (!early.allowed()) {
                return deny(exchange, early.reason());
            }
            UUID id;
            try {
                id = UUID.fromString(flagId);
            } catch (IllegalArgumentException malformed) {
                return deny(exchange, DenialReason.MISSING_GRANT);
            }
            return authorizer.placement(id)
                    .map(Optional::of)
                    .defaultIfEmpty(Optional.empty())
                    .flatMap(placement -> placement.isEmpty()
                            ? deny(exchange, DenialReason.MISSING_GRANT)
                            : decide(exchange, chain, profile, placement.get()));
        });
    }

    private Mono<Void> decide(ServerWebExchange exchange, WebFilterChain chain, AccessProfile profile,
            FlagPlacement placement) {
        if (AccessRules.flagWrite(profile, Responsibility.EDIT_FLAG, placement.environmentId()).allowed()) {
            return chain.filter(exchange);
        }
        if (!AccessRules.permitsThroughTeam(profile, Responsibility.EDIT_FLAG, placement.environmentId(),
                placement.workspaceId())) {
            return deny(exchange, DenialReason.MISSING_GRANT);
        }
        if (!body.hasJsonContentType(exchange.getRequest())) {
            return deny(exchange, DenialReason.MISSING_GRANT);
        }
        return body.buffer(exchange.getRequest())
                .map(bytes -> new Buffered(bytes, decideMove(profile, placement, bytes)))
                .onErrorResume(failure -> true,
                        failure -> Mono.just(new Buffered(null, AccessDecision.deny(DenialReason.MISSING_GRANT))))
                .flatMap(buffered -> buffered.decision().allowed()
                        ? chain.filter(exchange.mutate()
                                .request(BufferedJsonBody.replay(exchange.getRequest(), buffered.bytes())).build())
                        : deny(exchange, buffered.decision().reason()));
    }

    private AccessDecision decideMove(AccessProfile profile, FlagPlacement placement, byte[] bytes) {
        UUID target = body.parseObject(bytes).flatMap(node -> BufferedJsonBody.uuidField(node, "workspaceId"))
                .orElse(null);
        return AccessRules.flagUpdateTarget(profile, Responsibility.EDIT_FLAG, placement.environmentId(),
                placement.workspaceId(), target);
    }

    private Mono<Void> deny(ServerWebExchange exchange, DenialReason reason) {
        Denial.record(exchange, reason);
        return deniedHandler.handle(exchange, new AccessDeniedException("Access Denied"));
    }

    /** The buffered bytes and the decision taken on them; bytes are absent when the body was refused. */
    private record Buffered(byte[] bytes, AccessDecision decision) {
    }
}
