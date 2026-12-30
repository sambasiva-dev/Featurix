package io.featurix.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import io.featurix.core.role.RoleRules;
import io.featurix.featureflag.repository.FeatureFlagRepository;
import io.featurix.featureflag.repository.FlagPlacement;
import io.featurix.user.entity.AccessRow;
import io.featurix.user.repository.UserRepository;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.PooledByteBufAllocator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.core.io.buffer.NettyDataBufferFactory;
import org.springframework.http.MediaType;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

/**
 * Buffer accounting of both flag guards over a pooled allocator: every chunk a filter reads ends released exactly
 * once whatever the outcome, a body the filter must not read is never subscribed, and after the whole outcome matrix
 * the allocator has no live allocation (WST-B-01, WST-B-02, WST-B-04).
 */
class FlagGuardBufferReleaseTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final UUID DEV = UUID.randomUUID();
    private static final UUID FLAG = UUID.randomUUID();
    private static final UUID P = UUID.randomUUID();
    private static final UUID S = UUID.randomUUID();
    private static final int LIMIT = BufferedJsonBody.MAX_BYTES;

    private final PooledByteBufAllocator pool = new PooledByteBufAllocator(false, 1, 0, 8192, 9, 0, 0, false);
    private final NettyDataBufferFactory factory = new NettyDataBufferFactory(pool);
    private final UserRepository users = mock(UserRepository.class);
    private final FeatureFlagRepository flags = mock(FeatureFlagRepository.class);
    private final AccessAuthorizer authorizer = new AccessAuthorizer(users, flags,
            new SecurityProperties("iss", "aud", "tid", null, null, null, null, "oid", null));
    private final ProblemAccessDeniedHandler denied = new ProblemAccessDeniedHandler(JSON);
    private final FlagUpdateGuardFilter update = new FlagUpdateGuardFilter(authorizer, JSON, denied);
    private final FlagCreateGuardFilter create = new FlagCreateGuardFilter(authorizer, JSON, denied);
    private final WebFilterChain chain = mock(WebFilterChain.class);
    private final List<ByteBuf> chunks = new ArrayList<>();
    private final AtomicInteger subscriptions = new AtomicInteger();

    @BeforeEach
    void setUp() {
        when(chain.filter(any())).thenAnswer(invocation -> {
            ServerWebExchange passed = invocation.getArgument(0);
            return DataBufferUtils.join(passed.getRequest().getBody()).doOnNext(DataBufferUtils::release).then();
        });
        when(users.findAccessRows("tm")).thenReturn(Flux.just(new AccessRow(UUID.randomUUID(), null, null, null),
                new AccessRow(UUID.randomUUID(), UUID.randomUUID(), DEV, "Edit-Flag", P),
                new AccessRow(UUID.randomUUID(), UUID.randomUUID(), DEV, "Manage-Flag", P)));
        when(flags.findPlacementById(FLAG)).thenReturn(Mono.just(new FlagPlacement(DEV, P)));
    }

    private static JwtAuthenticationToken auth(Object... claims) {
        Jwt.Builder builder = Jwt.withTokenValue("t").header("alg", "RS256").issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60)).claim("filler", "x");
        for (int i = 0; i < claims.length; i += 2) {
            builder.claim((String) claims[i], claims[i + 1]);
        }
        return new JwtAuthenticationToken(builder.build(), List.of());
    }

    private Flux<DataBuffer> body(byte[]... parts) {
        return Flux.defer(() -> {
            subscriptions.incrementAndGet();
            List<DataBuffer> buffers = new ArrayList<>();
            for (byte[] part : parts) {
                ByteBuf buf = pool.heapBuffer(Math.max(part.length, 1));
                buf.writeBytes(part);
                chunks.add(buf);
                buffers.add(factory.wrap(buf));
            }
            return Flux.fromIterable(buffers);
        });
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private MockServerWebExchange put(String contentType, Flux<DataBuffer> body) {
        MockServerHttpRequest.BodyBuilder builder = MockServerHttpRequest.put("/api/v1/features/" + FLAG);
        if (contentType != null) {
            builder.contentType(MediaType.parseMediaType(contentType));
        }
        return MockServerWebExchange.from(builder.body(body));
    }

    private MockServerWebExchange post(Flux<DataBuffer> body) {
        return MockServerWebExchange.from(MockServerHttpRequest.post("/api/v1/features")
                .contentType(MediaType.APPLICATION_JSON).body(body));
    }

    private void run(WebFilter filter, MockServerWebExchange exchange, JwtAuthenticationToken authentication) {
        filter.filter(exchange, chain).contextWrite(ReactiveSecurityContextHolder.withAuthentication(authentication))
                .block();
    }

    private void assertEveryChunkReleased() {
        for (ByteBuf buf : chunks) {
            assertEquals(0, buf.refCnt());
        }
    }

    private long activeAllocations() {
        return pool.metric().heapArenas().stream().mapToLong(arena -> arena.numActiveAllocations()).sum();
    }

    private static String move(Object target) {
        return "{\"name\":\"x\",\"workspaceId\":" + target + "}";
    }

    @Test
    @DisplayName("WST-B-02 the team-only update outcomes each release every chunk, and the pool ends empty")
    void teamOnlyUpdateMatrix() {
        String[] bodies = {move("\"" + P + "\""), move("\"" + S + "\""), "{\"name\":\"x\"}", move("null"), move("5"),
                move("\"" + P.toString().replace("-", "") + "\""), "{not json", "[]"};
        for (String content : bodies) {
            run(update, put("application/json", body(bytes(content))), auth("oid", "tm"));
        }
        run(update, put("application/json", body(bytes(move("\"" + P + "\"").substring(0, 8)),
                bytes(move("\"" + P + "\"").substring(8, 14)), bytes(move("\"" + P + "\"").substring(14)))),
                auth("oid", "tm"));
        assertTrue(subscriptions.get() >= 9);
        assertEveryChunkReleased();
        assertEquals(0L, activeAllocations());
    }

    @Test
    @DisplayName("WST-B-02 an over-limit body in two chunks and a body that errors both release what was read")
    void oversizeAndErroring() {
        run(update, put("application/json", body(new byte[LIMIT / 2 + 1], new byte[LIMIT / 2 + 1])),
                auth("oid", "tm"));
        Flux<DataBuffer> failing = body(bytes("{\"name\"")).concatWith(Flux.error(new IllegalStateException("io")));
        run(update, put("application/json", failing), auth("oid", "tm"));

        assertEveryChunkReleased();
        assertEquals(0L, activeAllocations());
    }

    @Test
    @DisplayName("WST-B-02 bootstrap, administrator, direct holder, early refusal, bad path, no flag, wrong type, errors: body never subscribed")
    void untouchedBodies() {
        // a chain that does not read the body: any subscription then came from the filter
        org.mockito.Mockito.doReturn(Mono.empty()).when(chain).filter(any());
        when(users.findAccessRows("adm")).thenReturn(Flux.just(
                new AccessRow(UUID.randomUUID(), RoleRules.ADMIN_ID, DEV, null)));
        when(users.findAccessRows("direct")).thenReturn(Flux.just(
                new AccessRow(UUID.randomUUID(), UUID.randomUUID(), DEV, "Edit-Flag")));
        when(users.findAccessRows("view")).thenReturn(Flux.just(
                new AccessRow(UUID.randomUUID(), UUID.randomUUID(), DEV, "View-Flag")));
        when(users.findAccessRows("down")).thenReturn(Flux.error(new IllegalStateException("db")));
        when(users.findAccessRows("none")).thenReturn(Flux.empty());

        run(update, put("application/json", body(bytes("{}"))), auth("roles", List.of("featurix-admin")));
        run(update, put("application/json", body(bytes("{}"))), auth("oid", "adm"));
        run(update, put("application/json", body(bytes("{}"))), auth("oid", "direct"));
        run(update, put("application/json", body(bytes("{}"))), auth("oid", "view"));
        run(update, put("application/json", body(bytes("{}"))), auth("oid", "none"));
        run(update, put("text/plain", body(bytes("{}"))), auth("oid", "tm"));
        MockServerWebExchange badPath = MockServerWebExchange.from(MockServerHttpRequest.put("/api/v1/features/nope")
                .contentType(MediaType.APPLICATION_JSON).body(body(bytes("{}"))));
        run(update, badPath, auth("oid", "tm"));
        when(flags.findPlacementById(FLAG)).thenReturn(Mono.empty());
        run(update, put("application/json", body(bytes("{}"))), auth("oid", "tm"));
        assertThrows(AccessCheckFailedException.class,
                () -> run(update, put("application/json", body(bytes("{}"))), auth("oid", "down")));
        when(flags.findPlacementById(FLAG)).thenReturn(Mono.error(new IllegalStateException("db")));
        assertThrows(AccessCheckFailedException.class,
                () -> run(update, put("application/json", body(bytes("{}"))), auth("oid", "tm")));

        assertEquals(0, subscriptions.get(), "the filter never reads these bodies");
    }

    @Test
    @DisplayName("WST-B-01 the create outcomes release every chunk and the pool ends empty")
    void createMatrix() {
        for (String content : new String[] {"{\"environmentId\":\"" + DEV + "\",\"workspaceId\":\"" + P + "\"}",
                "{\"environmentId\":\"" + UUID.randomUUID() + "\",\"workspaceId\":\"" + P + "\"}", "{not json", "[]",
                "{\"workspaceId\":\"" + P + "\"}"}) {
            run(create, post(body(bytes(content))), auth("oid", "tm"));
        }
        run(create, post(body(new byte[LIMIT / 2 + 1], new byte[LIMIT / 2 + 1])), auth("oid", "tm"));
        run(create, post(body(bytes("{\"environmentId\"")).concatWith(Flux.error(new IllegalStateException("io")))),
                auth("oid", "tm"));

        assertEveryChunkReleased();
        assertEquals(0L, activeAllocations());
    }
}
