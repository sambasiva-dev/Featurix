package io.featurix.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import io.featurix.core.access.DenialReason;
import io.featurix.core.role.RoleRules;
import io.featurix.user.entity.AccessRow;
import io.featurix.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.server.authorization.AuthorizationContext;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Unit tests of the administration and user-read managers: reasons, zero queries for bootstrap, fail closed. */
class AdministrationAccessManagerTest {

    private final UserRepository repository = mock(UserRepository.class);
    private final AccessAuthorizer authorizer = new AccessAuthorizer(repository, mock(io.featurix.featureflag.repository.FeatureFlagRepository.class),
            new SecurityProperties("iss", "aud", "tid", null, null, null, null, "oid", null));
    private final AdministrationAccessManager administration = new AdministrationAccessManager(authorizer);
    private final UserReadAccessManager userRead = new UserReadAccessManager(authorizer);

    private static Mono<Authentication> auth(Object... claims) {
        Jwt.Builder builder = Jwt.withTokenValue("t").header("alg", "RS256").issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60)).claim("filler", "x");
        for (int i = 0; i < claims.length; i += 2) {
            builder.claim((String) claims[i], claims[i + 1]);
        }
        return Mono.just(new JwtAuthenticationToken(builder.build(), List.of()));
    }

    private static MockServerWebExchange exchange() {
        return MockServerWebExchange.from(MockServerHttpRequest.post("/api/v1/roles"));
    }

    private static AuthorizationContext context(MockServerWebExchange exchange) {
        return new AuthorizationContext(exchange);
    }

    @Test
    void bootstrapIsGrantedWithNoQueryAndNoReasonSet() {
        MockServerWebExchange exchange = exchange();

        AuthorizationResult result = administration.authorize(auth("roles", List.of("featurix-admin")),
                context(exchange)).block();

        assertTrue(result.isGranted());
        verifyNoInteractions(repository);
        org.junit.jupiter.api.Assertions.assertNull(exchange.getAttribute(Denial.ATTRIBUTE));
    }

    @Test
    void anUnregisteredCallerIsDeniedAsNotAnAdministrator() {
        when(repository.findAccessRows("u-1")).thenReturn(Flux.empty());
        MockServerWebExchange exchange = exchange();

        AuthorizationResult result = administration.authorize(auth("oid", "u-1"), context(exchange)).block();

        assertFalse(result.isGranted());
        assertEquals(DenialReason.NOT_AN_ADMINISTRATOR, exchange.getAttribute(Denial.ATTRIBUTE));
    }

    @Test
    void aStoredAdministratorIsGranted() {
        when(repository.findAccessRows("u-1")).thenReturn(Flux.just(
                new AccessRow(UUID.randomUUID(), RoleRules.ADMIN_ID, UUID.randomUUID(), null)));

        assertTrue(administration.authorize(auth("oid", "u-1"), context(exchange())).block().isGranted());
        verify(repository).findAccessRows("u-1");
    }

    @Test
    void anEmptyAuthenticationIsAnExplicitDenial() {
        MockServerWebExchange exchange = exchange();

        AuthorizationResult result = administration.authorize(Mono.empty(), context(exchange)).block();

        assertFalse(result.isGranted());
        assertEquals(DenialReason.NOT_AN_ADMINISTRATOR, exchange.getAttribute(Denial.ATTRIBUTE));
    }

    @Test
    void aProfileLoadErrorErrorsAndNeverEmitsAnAllow() {
        when(repository.findAccessRows("u-1")).thenReturn(Flux.error(new IllegalStateException("db down")));

        Mono<AuthorizationResult> result = administration.authorize(auth("oid", "u-1"), context(exchange()));

        assertThrows(AccessCheckFailedException.class, result::block);
    }

    @Test
    void userReadReasonsAndFailClosedBehaviour() {
        UUID user = UUID.randomUUID();
        MockServerWebExchange unregistered = exchange();
        when(repository.findAccessRows("none")).thenReturn(Flux.empty());
        when(repository.findAccessRows("bare")).thenReturn(Flux.just(new AccessRow(user, null, null, null)));
        when(repository.findAccessRows("mgr")).thenReturn(Flux.just(
                new AccessRow(user, UUID.randomUUID(), UUID.randomUUID(), "Manage-Workspace")));
        MockServerWebExchange missing = exchange();

        assertFalse(userRead.authorize(auth("oid", "none"), context(unregistered)).block().isGranted());
        assertFalse(userRead.authorize(auth("oid", "bare"), context(missing)).block().isGranted());
        assertTrue(userRead.authorize(auth("oid", "mgr"), context(exchange())).block().isGranted());

        assertEquals(DenialReason.USER_NOT_REGISTERED, unregistered.getAttribute(Denial.ATTRIBUTE));
        assertEquals(DenialReason.MISSING_GRANT, missing.getAttribute(Denial.ATTRIBUTE));
        MockServerWebExchange empty = exchange();
        assertEquals(DenialReason.USER_NOT_REGISTERED, userReasonForEmpty(empty));
    }

    private DenialReason userReasonForEmpty(MockServerWebExchange exchange) {
        assertFalse(userRead.authorize(Mono.empty(), context(exchange)).block().isGranted());
        return exchange.getAttribute(Denial.ATTRIBUTE);
    }

    @Test
    void userReadBootstrapMakesNoQueryAndAProfileErrorNeverAllows() {
        assertTrue(userRead.authorize(auth("roles", List.of("featurix-admin")), context(exchange())).block()
                .isGranted());
        verifyNoInteractions(repository);
        when(repository.findAccessRows("u-1")).thenReturn(Flux.error(new IllegalStateException("db down")));

        assertThrows(AccessCheckFailedException.class,
                () -> userRead.authorize(auth("oid", "u-1"), context(exchange())).block());
    }
}
