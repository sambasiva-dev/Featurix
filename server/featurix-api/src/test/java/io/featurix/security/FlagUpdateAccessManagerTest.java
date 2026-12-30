package io.featurix.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.featurix.core.access.DenialReason;
import io.featurix.core.role.RoleRules;
import io.featurix.featureflag.repository.FeatureFlagRepository;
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

/** Unit tests of the flag update manager: the order of its decisions, reasons, and failing closed. */
class FlagUpdateAccessManagerTest {

    private static final UUID DEV = UUID.randomUUID();
    private static final UUID TEST = UUID.randomUUID();
    private static final UUID FLAG = UUID.randomUUID();

    private final UserRepository users = mock(UserRepository.class);
    private final FeatureFlagRepository flags = mock(FeatureFlagRepository.class);
    private final FlagUpdateAccessManager manager = new FlagUpdateAccessManager(new AccessAuthorizer(users, flags,
            new SecurityProperties("iss", "aud", "tid", null, null, null, null, "oid", null)));

    private static Mono<Authentication> auth(Object... claims) {
        Jwt.Builder builder = Jwt.withTokenValue("t").header("alg", "RS256").issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60)).claim("filler", "x");
        for (int i = 0; i < claims.length; i += 2) {
            builder.claim((String) claims[i], claims[i + 1]);
        }
        return Mono.just(new JwtAuthenticationToken(builder.build(), List.of()));
    }

    private static AuthorizationContext context(MockServerWebExchange exchange, String flagId) {
        return new AuthorizationContext(exchange, Map.of(FlagUpdateAccessManager.FLAG_ID_VARIABLE, flagId));
    }

    private static MockServerWebExchange exchange() {
        return MockServerWebExchange.from(MockServerHttpRequest.put("/api/v1/features/" + FLAG));
    }

    private void editsOnDev(String capability) {
        when(users.findAccessRows("dev-1")).thenReturn(Flux.just(
                new AccessRow(UUID.randomUUID(), UUID.randomUUID(), DEV, capability)));
    }

    @Test
    void bootstrapIsGrantedWithNoQuery() {
        AuthorizationResult result = manager.authorize(auth("roles", List.of("featurix-admin")),
                context(exchange(), FLAG.toString())).block();

        assertTrue(result.isGranted());
        verifyNoInteractions(users, flags);
    }

    @Test
    void anAdministratorIsGrantedWithoutReadingTheFlag() {
        when(users.findAccessRows("a-1")).thenReturn(Flux.just(
                new AccessRow(UUID.randomUUID(), RoleRules.ADMIN_ID, TEST, null)));

        assertTrue(manager.authorize(auth("oid", "a-1"), context(exchange(), FLAG.toString())).block().isGranted());
        verify(flags, never()).findEnvironmentIdById(FLAG);
    }

    @Test
    void aCallerWithNoEditCapableGrantIsDeniedWithoutReadingTheFlag() {
        editsOnDev("View-Flag");
        MockServerWebExchange exchange = exchange();

        AuthorizationResult result = manager.authorize(auth("oid", "dev-1"), context(exchange, FLAG.toString()))
                .block();

        assertFalse(result.isGranted());
        assertEquals(DenialReason.MISSING_GRANT, exchange.getAttribute(Denial.ATTRIBUTE));
        verify(flags, never()).findEnvironmentIdById(FLAG);
    }

    @Test
    void editOrManageOnTheFlagsEnvironmentIsGrantedAndOnAnotherIsDenied() {
        editsOnDev("Edit-Flag");
        when(flags.findEnvironmentIdById(FLAG)).thenReturn(Mono.just(DEV));
        assertTrue(manager.authorize(auth("oid", "dev-1"), context(exchange(), FLAG.toString())).block().isGranted());

        editsOnDev("Manage-Flag");
        assertTrue(manager.authorize(auth("oid", "dev-1"), context(exchange(), FLAG.toString())).block().isGranted());

        when(flags.findEnvironmentIdById(FLAG)).thenReturn(Mono.just(TEST));
        assertFalse(manager.authorize(auth("oid", "dev-1"), context(exchange(), FLAG.toString())).block()
                .isGranted());
    }

    @Test
    void anUnregisteredCallerIsDeniedAsUnregistered() {
        when(users.findAccessRows("none")).thenReturn(Flux.empty());
        MockServerWebExchange exchange = exchange();

        assertFalse(manager.authorize(auth("oid", "none"), context(exchange, FLAG.toString())).block().isGranted());
        assertEquals(DenialReason.USER_NOT_REGISTERED, exchange.getAttribute(Denial.ATTRIBUTE));
    }

    @Test
    void aMissingFlagAndANonUuidPathAreDeniedAsMissingGrant() {
        editsOnDev("Edit-Flag");
        when(flags.findEnvironmentIdById(FLAG)).thenReturn(Mono.empty());
        MockServerWebExchange missing = exchange();
        MockServerWebExchange malformed = exchange();

        assertFalse(manager.authorize(auth("oid", "dev-1"), context(missing, FLAG.toString())).block().isGranted());
        assertFalse(manager.authorize(auth("oid", "dev-1"), context(malformed, "not-a-uuid")).block().isGranted());

        assertEquals(DenialReason.MISSING_GRANT, missing.getAttribute(Denial.ATTRIBUTE));
        assertEquals(DenialReason.MISSING_GRANT, malformed.getAttribute(Denial.ATTRIBUTE));
    }

    @Test
    void anErrorFromEitherRepositoryErrorsAndNeverAllows() {
        when(users.findAccessRows("down")).thenReturn(Flux.error(new IllegalStateException("db down")));
        assertThrows(AccessCheckFailedException.class,
                () -> manager.authorize(auth("oid", "down"), context(exchange(), FLAG.toString())).block());

        editsOnDev("Edit-Flag");
        when(flags.findEnvironmentIdById(FLAG)).thenReturn(Mono.error(new IllegalStateException("db down")));
        assertThrows(AccessCheckFailedException.class,
                () -> manager.authorize(auth("oid", "dev-1"), context(exchange(), FLAG.toString())).block());
    }
}
