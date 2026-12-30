package io.featurix.security;

import java.util.UUID;
import java.util.regex.Pattern;

import io.featurix.core.access.AccessDecision;
import io.featurix.core.access.AccessProfile;
import io.featurix.core.access.AccessRules;
import io.featurix.core.access.DenialReason;
import io.featurix.core.role.Responsibility;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpRequestDecorator;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Decides who may create a feature flag, which depends on the environment named in the body and so cannot be decided
 * from the route alone. It acts only on {@code POST /api/v1/features}.
 *
 * <p>The bootstrap token and a stored administrator pass without the body being read, so their 400 and 413 answers are
 * the ones they always were. Anyone else has the body buffered (at most {@value #MAX_BODY_BYTES} bytes) and
 * {@code environmentId} read leniently; the request goes on only when the caller holds {@code Manage-Flag} on that
 * environment, and the controller then sees the identical bytes. A body that cannot be decoded, a wrong content type,
 * a missing, null, malformed or unheld {@code environmentId} and an oversize body are all refused with the same 403
 * as the chain gives. It fails closed: an empty or failed lookup is never an allow, and a failed lookup is a 500.
 * Every buffer is released exactly once.
 */
public final class FlagCreateGuardFilter implements WebFilter {

    /** Largest body a non-administrator may send, the same limit the codecs apply. */
    static final int MAX_BODY_BYTES = 256 * 1024;

    private static final String PATH = "/api/v1/features";
    private static final Pattern UUID_TEXT = Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    private final AccessAuthorizer authorizer;
    private final JsonMapper jsonMapper;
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
        this.jsonMapper = jsonMapper;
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
        MediaType contentType = exchange.getRequest().getHeaders().getContentType();
        if (contentType == null || !MediaType.APPLICATION_JSON.isCompatibleWith(contentType)) {
            return deny(exchange, refusal);
        }
        return DataBufferUtils.join(exchange.getRequest().getBody(), MAX_BODY_BYTES)
                .map(FlagCreateGuardFilter::bytesOf)
                .map(bytes -> new Buffered(bytes, decide(profile, bytes)))
                .onErrorResume(failure -> true, failure -> Mono.just(new Buffered(null, AccessDecision.deny(refusal))))
                .switchIfEmpty(Mono.fromSupplier(() -> new Buffered(null, AccessDecision.deny(refusal))))
                .flatMap(buffered -> buffered.decision().allowed()
                        ? chain.filter(exchange.mutate().request(replaying(exchange.getRequest(), buffered.bytes()))
                                .build())
                        : deny(exchange, buffered.decision().reason()));
    }

    /** One decision per body: the caller needs {@code Manage-Flag} on the environment the body names. */
    private AccessDecision decide(AccessProfile profile, byte[] bytes) {
        DenialReason refusal = profile.registered() ? DenialReason.MISSING_GRANT : DenialReason.USER_NOT_REGISTERED;
        UUID environment = environmentOf(bytes);
        if (environment == null) {
            return AccessDecision.deny(refusal);
        }
        return AccessRules.flagWrite(profile, Responsibility.MANAGE_FLAG, environment);
    }

    /** Reads {@code environmentId} from the body without validating anything else; anything unusable is null. */
    private UUID environmentOf(byte[] bytes) {
        try {
            JsonNode body = jsonMapper.readTree(bytes);
            if (body == null || !body.isObject()) {
                return null;
            }
            JsonNode node = body.get("environmentId");
            if (node == null || !node.isString() || !UUID_TEXT.matcher(node.asString()).matches()) {
                return null;
            }
            return UUID.fromString(node.asString());
        } catch (RuntimeException failure) {
            return null;
        }
    }

    private static byte[] bytesOf(DataBuffer buffer) {
        try {
            byte[] bytes = new byte[buffer.readableByteCount()];
            buffer.read(bytes);
            return bytes;
        } finally {
            DataBufferUtils.release(buffer);
        }
    }

    private static ServerHttpRequest replaying(ServerHttpRequest request, byte[] bytes) {
        return new ServerHttpRequestDecorator(request) {
            @Override
            public Flux<DataBuffer> getBody() {
                return Flux.defer(() -> Flux.just(
                        org.springframework.core.io.buffer.DefaultDataBufferFactory.sharedInstance.wrap(bytes)));
            }
        };
    }

    private Mono<Void> deny(ServerWebExchange exchange, DenialReason reason) {
        Denial.record(exchange, reason);
        return deniedHandler.handle(exchange, new AccessDeniedException("Access Denied"));
    }

    /** The buffered bytes and the decision taken on them; bytes are absent when the body was refused unread. */
    private record Buffered(byte[] bytes, AccessDecision decision) {
    }
}
