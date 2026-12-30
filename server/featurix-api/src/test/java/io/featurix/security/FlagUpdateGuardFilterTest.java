package io.featurix.security;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import io.featurix.core.access.DenialReason;
import io.featurix.core.role.RoleRules;
import io.featurix.featureflag.repository.FeatureFlagRepository;
import io.featurix.featureflag.repository.FlagPlacement;
import io.featurix.user.entity.AccessRow;
import io.featurix.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

/** Unit tests of the flag update guard: decision order, reasons, team-only body check and failing closed. */
class FlagUpdateGuardFilterTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final UUID DEV = UUID.randomUUID();
    private static final UUID TEST = UUID.randomUUID();
    private static final UUID FLAG = UUID.randomUUID();
    private static final UUID P = UUID.randomUUID();
    private static final UUID S = UUID.randomUUID();
    private static final UUID USER = UUID.randomUUID();

    private final UserRepository users = mock(UserRepository.class);
    private final FeatureFlagRepository flags = mock(FeatureFlagRepository.class);
    private final FlagUpdateGuardFilter filter = new FlagUpdateGuardFilter(new AccessAuthorizer(users, flags,
            new SecurityProperties("iss", "aud", "tid", null, null, null, null, "oid", null)), JSON,
            new ProblemAccessDeniedHandler(JSON));
    private final WebFilterChain chain = mock(WebFilterChain.class);
    private final AtomicReference<ServerWebExchange> passed = new AtomicReference<>();

    private static JwtAuthenticationToken auth(Object... claims) {
        Jwt.Builder builder = Jwt.withTokenValue("t").header("alg", "RS256").issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60)).claim("filler", "x");
        for (int i = 0; i < claims.length; i += 2) {
            builder.claim((String) claims[i], claims[i + 1]);
        }
        return new JwtAuthenticationToken(builder.build(), List.of());
    }

    private static MockServerWebExchange put(String id, String contentType, String body) {
        MockServerHttpRequest.BodyBuilder builder = MockServerHttpRequest.put("/api/v1/features/" + id);
        if (contentType != null) {
            builder.contentType(MediaType.parseMediaType(contentType));
        }
        return MockServerWebExchange.from(body == null ? builder.build() : builder.body(body));
    }

    private static MockServerWebExchange put() {
        return put(FLAG.toString(), "application/json", "{\"name\":\"x\"}");
    }

    private void run(MockServerWebExchange exchange, JwtAuthenticationToken authentication) {
        when(chain.filter(any())).thenAnswer(invocation -> {
            passed.set(invocation.getArgument(0));
            return Mono.empty();
        });
        filter.filter(exchange, chain).contextWrite(ReactiveSecurityContextHolder.withAuthentication(authentication))
                .block();
    }

    private void direct(String grant) {
        when(users.findAccessRows("dev-1")).thenReturn(Flux.just(
                new AccessRow(USER, UUID.randomUUID(), DEV, grant)));
    }

    private void team(UUID workspace, String grant) {
        when(users.findAccessRows("tm-1")).thenReturn(Flux.just(new AccessRow(USER, null, null, null),
                new AccessRow(USER, UUID.randomUUID(), DEV, grant, workspace)));
    }

    private void placed(UUID workspace) {
        when(flags.findPlacementById(FLAG)).thenReturn(Mono.just(new FlagPlacement(DEV, workspace)));
    }

    private static boolean denied(MockServerWebExchange exchange) {
        return exchange.getResponse().getStatusCode() == HttpStatus.FORBIDDEN;
    }

    @Test
    void bootstrapPassesWithNoQueryAndTheBodyUnread() {
        MockServerWebExchange exchange = put();
        run(exchange, auth("roles", List.of("featurix-admin")));

        assertTrue(passed.get() != null);
        verifyNoInteractions(users, flags);
    }

    @Test
    void anAdministratorPassesWithoutReadingTheFlag() {
        when(users.findAccessRows("a-1")).thenReturn(Flux.just(new AccessRow(USER, RoleRules.ADMIN_ID, TEST, null)));
        run(put(), auth("oid", "a-1"));

        assertTrue(passed.get() != null);
        verify(flags, never()).findPlacementById(any());
    }

    @Test
    void aCallerWithNoEditCapableGrantIsRefusedWithoutReadingTheFlag() {
        direct("View-Flag");
        MockServerWebExchange exchange = put();
        run(exchange, auth("oid", "dev-1"));

        assertTrue(denied(exchange));
        assertEquals(DenialReason.MISSING_GRANT, exchange.getAttribute(Denial.ATTRIBUTE));
        verify(flags, never()).findPlacementById(any());
    }

    @Test
    void editOrManageOnTheFlagsEnvironmentPassesAndAnotherEnvironmentIsRefused() {
        direct("Edit-Flag");
        placed(P);
        run(put(), auth("oid", "dev-1"));
        assertTrue(passed.get() != null);

        passed.set(null);
        direct("Manage-Flag");
        run(put(), auth("oid", "dev-1"));
        assertTrue(passed.get() != null);

        passed.set(null);
        when(flags.findPlacementById(FLAG)).thenReturn(Mono.just(new FlagPlacement(TEST, P)));
        MockServerWebExchange exchange = put();
        run(exchange, auth("oid", "dev-1"));
        assertNull(passed.get());
        assertTrue(denied(exchange));
    }

    @Test
    void anUnregisteredCallerIsRefusedAsUnregistered() {
        when(users.findAccessRows("none")).thenReturn(Flux.empty());
        MockServerWebExchange exchange = put();
        run(exchange, auth("oid", "none"));

        assertEquals(DenialReason.USER_NOT_REGISTERED, exchange.getAttribute(Denial.ATTRIBUTE));
    }

    @Test
    void aMissingFlagAndANonUuidPathAreRefusedAsMissingGrant() {
        direct("Edit-Flag");
        when(flags.findPlacementById(FLAG)).thenReturn(Mono.empty());
        MockServerWebExchange missing = put();
        MockServerWebExchange malformed = put("not-a-uuid", "application/json", "{}");
        run(missing, auth("oid", "dev-1"));
        run(malformed, auth("oid", "dev-1"));

        assertEquals(DenialReason.MISSING_GRANT, missing.getAttribute(Denial.ATTRIBUTE));
        assertEquals(DenialReason.MISSING_GRANT, malformed.getAttribute(Denial.ATTRIBUTE));
        assertNull(passed.get());
    }

    @Test
    void anErrorFromEitherRepositoryErrorsAndNeverAllows() {
        when(users.findAccessRows("down")).thenReturn(Flux.error(new IllegalStateException("db down")));
        assertThrows(AccessCheckFailedException.class, () -> run(put(), auth("oid", "down")));

        direct("Edit-Flag");
        when(flags.findPlacementById(FLAG)).thenReturn(Mono.error(new IllegalStateException("db down")));
        assertThrows(AccessCheckFailedException.class, () -> run(put(), auth("oid", "dev-1")));
        assertNull(passed.get());
    }

    @Test
    @DisplayName("WST-FLG-01 a team-only caller passes in its own workspace and replays identical bytes")
    void teamCallerUpdatesInPlace() {
        team(P, "Edit-Flag");
        placed(P);
        String body = "{\"name\":\"x\",\"workspaceId\":\"" + P + "\"}";
        run(put(FLAG.toString(), "application/json", body), auth("oid", "tm-1"));

        byte[] seen = DataBufferUtils.join(passed.get().getRequest().getBody()).map(buffer -> {
            byte[] copy = new byte[buffer.readableByteCount()];
            buffer.read(copy);
            DataBufferUtils.release(buffer);
            return copy;
        }).block();
        assertArrayEquals(body.getBytes(StandardCharsets.UTF_8), seen);
    }

    @Test
    @DisplayName("WST-FLG-02 to 10 a team-only caller cannot move a flag out, in from elsewhere or with a bad body")
    void teamCallerMoveRule() {
        team(P, "Edit-Flag");
        placed(P);
        String[] refused = {"{\"workspaceId\":\"" + S + "\"}", "{\"name\":\"x\"}", "{\"workspaceId\":null}",
                "{\"workspaceId\":5}", "{\"workspaceId\":\"" + P.toString().replace("-", "") + "\"}", "{not json",
                "[]", ""};
        for (String body : refused) {
            MockServerWebExchange exchange = put(FLAG.toString(), "application/json", body);
            run(exchange, auth("oid", "tm-1"));
            assertTrue(denied(exchange), body);
        }
        MockServerWebExchange wrongType = put(FLAG.toString(), "text/plain", "{\"workspaceId\":\"" + P + "\"}");
        run(wrongType, auth("oid", "tm-1"));
        assertTrue(denied(wrongType));
        assertNull(passed.get());
    }

    @Test
    @DisplayName("WST-FLG-05 a team of another workspace is refused before the body is read")
    void otherWorkspaceTeamIsRefused() {
        team(S, "Edit-Flag");
        placed(P);
        MockServerWebExchange exchange = put();
        run(exchange, auth("oid", "tm-1"));

        assertTrue(denied(exchange));
        assertNull(passed.get());
    }

    @Test
    void otherRoutesAndMethodsAreNotTouched() {
        when(chain.filter(any())).thenReturn(Mono.empty());
        for (MockServerWebExchange exchange : List.of(
                MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/features/" + FLAG)),
                MockServerWebExchange.from(MockServerHttpRequest.put("/api/v1/features")),
                MockServerWebExchange.from(MockServerHttpRequest.put("/api/v1/features/" + FLAG + "/x")),
                MockServerWebExchange.from(MockServerHttpRequest.put("/api/v1/roles/" + FLAG)))) {
            filter.filter(exchange, chain).block();
        }
        verify(chain, org.mockito.Mockito.times(4)).filter(any());
        verifyNoInteractions(users, flags);
    }
}
