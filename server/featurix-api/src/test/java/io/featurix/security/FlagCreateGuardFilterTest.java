package io.featurix.security;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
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
import io.featurix.user.entity.AccessRow;
import io.featurix.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.buffer.DataBuffer;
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

/** [WST-B-05] regression guard: these cases are unchanged since the extraction onto BufferedJsonBody. Unit tests of the flag create guard: who passes unread, who is refused, and what the controller then sees. */
class FlagCreateGuardFilterTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final UUID DEV = UUID.randomUUID();
    private static final UUID TEST = UUID.randomUUID();

    private final UserRepository users = mock(UserRepository.class);
    private final AccessAuthorizer authorizer = new AccessAuthorizer(users, mock(FeatureFlagRepository.class),
            new SecurityProperties("iss", "aud", "tid", null, null, null, null, "oid", null));
    private final FlagCreateGuardFilter filter = new FlagCreateGuardFilter(authorizer, JSON,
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

    private static MockServerWebExchange post(String contentType, String body) {
        MockServerHttpRequest.BodyBuilder builder = MockServerHttpRequest.post("/api/v1/features");
        if (contentType != null) {
            builder.contentType(MediaType.parseMediaType(contentType));
        }
        return MockServerWebExchange.from(body == null ? builder.build() : builder.body(body));
    }

    private void run(MockServerWebExchange exchange, JwtAuthenticationToken authentication) {
        when(chain.filter(any())).thenAnswer(invocation -> {
            passed.set(invocation.getArgument(0));
            return Mono.empty();
        });
        filter.filter(exchange, chain).contextWrite(ReactiveSecurityContextHolder.withAuthentication(authentication))
                .block();
    }

    private void holdsManageFlagOnDev() {
        when(users.findAccessRows("dev-1")).thenReturn(Flux.just(
                new AccessRow(UUID.randomUUID(), UUID.randomUUID(), DEV, "Manage-Flag")));
    }

    private static String body(Object environment) {
        return "{\"name\":\"payments-api\",\"environmentId\":" + (environment == null ? "null" : "\"" + environment + "\"")
                + "}";
    }

    @Test
    void bootstrapPassesWithTheBodyUnreadAndNoQuery() {
        MockServerWebExchange exchange = post("text/plain", "not json");

        run(exchange, auth("roles", List.of("featurix-admin")));

        verifyNoInteractions(users);
        assertEquals(exchange, passed.get());
    }

    @Test
    void aStoredAdministratorPassesWithTheBodyUnread() {
        when(users.findAccessRows("a-1")).thenReturn(Flux.just(
                new AccessRow(UUID.randomUUID(), RoleRules.ADMIN_ID, DEV, null)));
        MockServerWebExchange exchange = post("text/plain", "not json");

        run(exchange, auth("oid", "a-1"));

        assertEquals(exchange, passed.get());
    }

    @Test
    void anAllowedNonAdministratorReachesTheControllerWithByteIdenticalContent() {
        holdsManageFlagOnDev();
        String text = body(DEV).replace("payments-api", "paymënts-ap\u00e9");

        run(post("application/json", text), auth("oid", "dev-1"));

        byte[] seen = DataBufferUtils.join(passed.get().getRequest().getBody()).map(buffer -> {
            byte[] bytes = new byte[buffer.readableByteCount()];
            buffer.read(bytes);
            DataBufferUtils.release(buffer);
            return bytes;
        }).block();
        assertArrayEquals(text.getBytes(StandardCharsets.UTF_8), seen);
    }

    @Test
    void aNonAdministratorIsRefusedForEveryUnusableBodyAndTheChainIsNeverInvoked() {
        holdsManageFlagOnDev();
        String[] bodies = {"{not json", "", "[]", "\"x\"", "{}", body(null), body("not-a-uuid"), body(TEST),
                "{\"environmentId\":5}"};
        for (String content : bodies) {
            MockServerWebExchange exchange = post("application/json", content.isEmpty() ? null : content);

            run(exchange, auth("oid", "dev-1"));

            assertEquals(HttpStatus.FORBIDDEN, exchange.getResponse().getStatusCode(), "body: " + content);
        }
        MockServerWebExchange wrongType = post("text/plain", body(DEV));
        run(wrongType, auth("oid", "dev-1"));
        assertEquals(HttpStatus.FORBIDDEN, wrongType.getResponse().getStatusCode());
        MockServerWebExchange noType = post(null, body(DEV));
        run(noType, auth("oid", "dev-1"));
        assertEquals(HttpStatus.FORBIDDEN, noType.getResponse().getStatusCode());
        verify(chain, never()).filter(any());
    }

    @Test
    void anOversizeBodyIsRefused() {
        holdsManageFlagOnDev();
        String oversize = "{\"environmentId\":\"" + DEV + "\",\"pad\":\"" + "x".repeat(300 * 1024) + "\"}";
        MockServerWebExchange exchange = post("application/json", oversize);

        run(exchange, auth("oid", "dev-1"));

        assertEquals(HttpStatus.FORBIDDEN, exchange.getResponse().getStatusCode());
        verify(chain, never()).filter(any());
    }

    @Test
    void denialReasonsAreUnregisteredOrMissingGrant() {
        when(users.findAccessRows("none")).thenReturn(Flux.empty());
        MockServerWebExchange unregistered = post("application/json", body(DEV));
        MockServerWebExchange noGrant = post("application/json", body(TEST));
        holdsManageFlagOnDev();

        run(unregistered, auth("oid", "none"));
        run(noGrant, auth("oid", "dev-1"));

        assertEquals(DenialReason.USER_NOT_REGISTERED, unregistered.getAttribute(Denial.ATTRIBUTE));
        assertEquals(DenialReason.MISSING_GRANT, noGrant.getAttribute(Denial.ATTRIBUTE));
    }

    @Test
    void anEmptyProfileResultIsADenialAndAFailedLookupIsAnErrorNeverAnAllow() {
        when(users.findAccessRows("none")).thenReturn(Flux.empty());
        MockServerWebExchange empty = post("application/json", body(DEV));
        run(empty, auth("oid", "none"));
        assertEquals(HttpStatus.FORBIDDEN, empty.getResponse().getStatusCode());

        when(users.findAccessRows("down")).thenReturn(Flux.error(new IllegalStateException("db down")));
        MockServerWebExchange failing = post("application/json", body(DEV));
        org.junit.jupiter.api.Assertions.assertThrows(AccessCheckFailedException.class, () -> run(failing,
                auth("oid", "down")));
        assertNull(failing.getResponse().getStatusCode());
        verify(chain, never()).filter(any());
    }

    @Test
    void otherRoutesAndMethodsAreNotTouched() {
        MockServerWebExchange get = MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/features"));
        MockServerWebExchange other = MockServerWebExchange.from(MockServerHttpRequest.post("/api/v1/roles"));

        run(get, auth("oid", "x"));
        assertEquals(get, passed.get());
        run(other, auth("oid", "x"));
        assertEquals(other, passed.get());
        verifyNoInteractions(users);
        assertTrue(true);
    }

    private MockServerWebExchange trackedPost(String content, java.util.List<io.netty.buffer.ByteBuf> tracked) {
        org.springframework.core.io.buffer.NettyDataBufferFactory factory =
                new org.springframework.core.io.buffer.NettyDataBufferFactory(
                        io.netty.buffer.UnpooledByteBufAllocator.DEFAULT);
        io.netty.buffer.ByteBuf buf = io.netty.buffer.Unpooled.copiedBuffer(content, StandardCharsets.UTF_8);
        tracked.add(buf);
        MockServerHttpRequest request = MockServerHttpRequest.post("/api/v1/features")
                .contentType(MediaType.APPLICATION_JSON).body(Flux.just(factory.wrap(buf)));
        return MockServerWebExchange.from(request);
    }

    // UAC-D-22 every buffer the filter reads is released exactly once, whether the request is allowed or refused
    @Test
    void theBufferIsReleasedOnceWhenAllowedAndWhenRefused() {
        holdsManageFlagOnDev();
        java.util.List<io.netty.buffer.ByteBuf> tracked = new java.util.ArrayList<>();

        run(trackedPost(body(DEV), tracked), auth("oid", "dev-1"));
        run(trackedPost(body(TEST), tracked), auth("oid", "dev-1"));
        run(trackedPost("{not json", tracked), auth("oid", "dev-1"));

        for (io.netty.buffer.ByteBuf buf : tracked) {
            assertEquals(0, buf.refCnt());
        }
    }

    @Test
    @org.junit.jupiter.api.DisplayName("WST-F-02 a team-only caller whose body fails after the first chunk is refused, the chain is never invoked, the chunk is released")
    void aTeamOnlyCallerWithAFailingBodyIsRefused() {
        UUID workspace = UUID.randomUUID();
        when(users.findAccessRows("tm-1")).thenReturn(Flux.just(new AccessRow(UUID.randomUUID(), null, null, null),
                new AccessRow(UUID.randomUUID(), UUID.randomUUID(), DEV, "Manage-Flag", workspace)));
        java.util.List<io.netty.buffer.ByteBuf> tracked = new java.util.ArrayList<>();
        org.springframework.core.io.buffer.NettyDataBufferFactory factory =
                new org.springframework.core.io.buffer.NettyDataBufferFactory(
                        io.netty.buffer.UnpooledByteBufAllocator.DEFAULT);
        io.netty.buffer.ByteBuf first = io.netty.buffer.Unpooled.copiedBuffer("{\"environmentId\"", StandardCharsets.UTF_8);
        tracked.add(first);
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.post("/api/v1/features")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Flux.just((org.springframework.core.io.buffer.DataBuffer) factory.wrap(first))
                        .concatWith(Flux.error(new IllegalStateException("io")))));

        run(exchange, auth("oid", "tm-1"));

        assertEquals(HttpStatus.FORBIDDEN, exchange.getResponse().getStatusCode());
        assertNull(passed.get());
        for (io.netty.buffer.ByteBuf buf : tracked) {
            assertEquals(0, buf.refCnt());
        }
    }
}
