package io.featurix.security;

import java.time.Duration;
import java.util.List;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.server.resource.web.server.authentication.ServerBearerTokenAuthenticationConverter;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.authentication.ServerAuthenticationConverter;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatchers;
import reactor.core.publisher.Mono;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.security.web.server.savedrequest.NoOpServerRequestCache;
import tools.jackson.databind.json.JsonMapper;

/**
 * Secures the API as an OAuth2 resource server for bearer JWTs. Every rule lives in the one {@link
 * SecurityWebFilterChain}, so a missing token or role is answered before any body is bound or any lookup runs, and
 * the whole access policy can be reviewed in one place. There is no switch and no profile that turns it off.
 */
@Configuration(proxyBeanMethods = false)
@EnableWebFluxSecurity
public class SecurityConfiguration {

    /** Allowed clock difference on {@code exp} and {@code nbf}. */
    static final Duration CLOCK_SKEW = Duration.ofSeconds(60);

    private static final String HEALTH = "/actuator/health";
    private static final String ROLES = "/api/v1/roles/**";
    private static final String USERS = "/api/v1/users/**";
    private static final String FLAG = "/api/v1/features/{" + FlagUpdateAccessManager.FLAG_ID_VARIABLE + "}";
    private static final String WORKSPACES = "/api/v1/workspaces/**";
    private static final String WORKSPACE = "/api/v1/workspaces/{" + WorkspaceEditAccessManager.WORKSPACE_ID_VARIABLE + "}";
    private static final String TEAM = "/api/v1/workspaces/{" + WorkspaceEditAccessManager.WORKSPACE_ID_VARIABLE
            + "}/team/**";
    private static final String ENVIRONMENTS = "/api/v1/environments/**";
    private static final String WORKFLOWS = "/api/v1/workflows/**";
    private static final String API = "/api/v1/**";

    /**
     * Builds the filter chain. Rules are checked in order and the first match wins: health is open; a feature flag update is decided by the flag's environment; writes on roles, users,
     * environments and workflows need an administrator; user reads and team reads need an administrator or a workspace manager; a workspace edit and every team write also accept a manager through that workspace's team; creating and deleting a workspace need an administrator or a direct workspace manager; every other API route and every other exchange needs a valid token. CSRF, form
     * login, HTTP Basic, sessions and the saved-request cache are off, and no CORS support is added.
     *
     * @param http security builder
     * @param decoder token decoder and validator
     * @param properties security settings
     * @param jsonMapper application JSON mapper, used to write 401 and 403 problem bodies
     * @param administration manager that lets only administrators through
     * @param userRead manager that lets administrators and workspace managers read users
     * @param flagUpdate manager that decides a flag update by the flag's own environment
     * @param authorizer decides access from the token and the stored profile
     * @param workspaceWrite manager for creating and deleting workspaces
     * @param workspaceEdit manager for editing a workspace and writing its team
     * @return the filter chain
     */
    @Bean
    public SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http, ReactiveJwtDecoder decoder,
            SecurityProperties properties, JsonMapper jsonMapper,
            AdministrationAccessManager administration, UserReadAccessManager userRead,
            FlagUpdateAccessManager flagUpdate, AccessAuthorizer authorizer,
            WorkspaceWriteAccessManager workspaceWrite, WorkspaceEditAccessManager workspaceEdit) {
        ProblemAuthenticationEntryPoint entryPoint = new ProblemAuthenticationEntryPoint(jsonMapper);
        ProblemAccessDeniedHandler accessDeniedHandler = new ProblemAccessDeniedHandler(jsonMapper);
        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)
                .requestCache(cache -> cache.requestCache(NoOpServerRequestCache.getInstance()))
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
                .addFilterAfter(new FlagCreateGuardFilter(authorizer, jsonMapper, accessDeniedHandler),
                        SecurityWebFiltersOrder.AUTHORIZATION)
                .authorizeExchange(exchanges -> exchanges
                        .pathMatchers(HttpMethod.GET, HEALTH).permitAll()
                        .pathMatchers(HttpMethod.POST, ROLES, USERS, ENVIRONMENTS, WORKFLOWS).access(administration)
                        .pathMatchers(HttpMethod.PUT, ROLES, USERS, ENVIRONMENTS, WORKFLOWS).access(administration)
                        .pathMatchers(HttpMethod.PATCH, ROLES, USERS, ENVIRONMENTS, WORKFLOWS).access(administration)
                        .pathMatchers(HttpMethod.DELETE, ROLES, USERS, ENVIRONMENTS, WORKFLOWS).access(administration)
                        .pathMatchers(HttpMethod.GET, USERS, TEAM).access(userRead)
                        .pathMatchers(HttpMethod.POST, TEAM).access(workspaceEdit)
                        .pathMatchers(HttpMethod.PUT, TEAM, WORKSPACE).access(workspaceEdit)
                        .pathMatchers(HttpMethod.PATCH, TEAM).access(workspaceEdit)
                        .pathMatchers(HttpMethod.DELETE, TEAM).access(workspaceEdit)
                        .pathMatchers(HttpMethod.POST, WORKSPACES).access(workspaceWrite)
                        .pathMatchers(HttpMethod.PUT, WORKSPACES).access(workspaceWrite)
                        .pathMatchers(HttpMethod.PATCH, WORKSPACES).access(workspaceWrite)
                        .pathMatchers(HttpMethod.DELETE, WORKSPACES).access(workspaceWrite)
                        .pathMatchers(HttpMethod.PUT, FLAG).access(flagUpdate)
                        .pathMatchers(API).authenticated()
                        .anyExchange().authenticated())
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDeniedHandler)
                        .bearerTokenConverter(openHealthIgnoringTokens(new ServerBearerTokenAuthenticationConverter()))
                        .jwt(jwt -> jwt
                                .jwtDecoder(decoder)
                                .jwtAuthenticationConverter(
                                        RolesAuthorityConverter.authenticationConverter(properties.rolesClaim()))))
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .build();
    }

    /**
     * Wraps the bearer token reader so the open health route never looks at a token: a probe that sends a stale or
     * malformed token still gets the health answer, because the route needs no authentication.
     */
    private static ServerAuthenticationConverter openHealthIgnoringTokens(ServerAuthenticationConverter delegate) {
        ServerWebExchangeMatcher health = ServerWebExchangeMatchers.pathMatchers(HttpMethod.GET, HEALTH);
        return exchange -> health.matches(exchange)
                .flatMap(match -> match.isMatch() ? Mono.empty() : delegate.convert(exchange));
    }

    /**
     * Builds the token decoder. Signing keys come from {@code jwk-set-uri} when set, otherwise from OIDC discovery at
     * the issuer. Neither is fetched at start-up: both are read without blocking on the first token, then cached.
     * The decoder checks signature, issuer, {@code exp} and {@code nbf} with a 60 second leeway, audience and tenant.
     * Any failure that is not already a bad-token failure, such as an unreachable key server, is reported as one, so
     * the caller gets 401 and never a server error.
     *
     * @param properties security settings
     * @return the decoder
     */
    @Bean
    public ReactiveJwtDecoder reactiveJwtDecoder(SecurityProperties properties) {
        NimbusReactiveJwtDecoder.JwkSetUriReactiveJwtDecoderBuilder builder = properties.jwkSetUri() != null
                ? NimbusReactiveJwtDecoder.withJwkSetUri(properties.jwkSetUri())
                : NimbusReactiveJwtDecoder.withIssuerLocation(properties.issuer());
        NimbusReactiveJwtDecoder decoder = builder.jwsAlgorithm(SignatureAlgorithm.RS256).build();
        List<OAuth2TokenValidator<Jwt>> validators = List.of(
                new JwtTimestampValidator(CLOCK_SKEW),
                new JwtIssuerValidator(properties.issuer()),
                new AudienceValidator(properties.audience(), properties.audienceClaim()),
                new TenantValidator(properties.tenantId(), properties.tenantClaim()));
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(validators));
        return token -> decoder.decode(token)
                .onErrorMap(failure -> !(failure instanceof BadJwtException),
                        failure -> new BadJwtException("The token could not be verified.", failure));
    }
}
