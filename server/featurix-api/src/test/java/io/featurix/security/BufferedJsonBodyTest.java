package io.featurix.security;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.buffer.UnpooledByteBufAllocator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.core.io.buffer.NettyDataBufferFactory;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import reactor.core.publisher.Flux;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The shared buffering mechanics: limit, release counts, lenient parse and byte-identical replay. */
class BufferedJsonBodyTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final NettyDataBufferFactory FACTORY = new NettyDataBufferFactory(UnpooledByteBufAllocator.DEFAULT);

    private final BufferedJsonBody body = new BufferedJsonBody(JSON);

    /** Wraps chunks and retains each once, so a released-once chunk ends at refCnt 1 and a leak or double release shows. */
    private static ServerHttpRequest requestOf(List<ByteBuf> tracked, byte[]... chunks) {
        List<DataBuffer> buffers = new ArrayList<>();
        for (byte[] chunk : chunks) {
            ByteBuf buf = Unpooled.wrappedBuffer(chunk);
            buf.retain();
            tracked.add(buf);
            buffers.add(FACTORY.wrap(buf));
        }
        return MockServerHttpRequest.post("/api/v1/features").contentType(MediaType.APPLICATION_JSON)
                .body(Flux.fromIterable(buffers));
    }

    private static void assertReleasedOnce(List<ByteBuf> tracked) {
        for (ByteBuf buf : tracked) {
            assertEquals(1, buf.refCnt());
        }
    }

    @Test
    @DisplayName("WST-B-03 a body of exactly 256 KB passes and every chunk is released once")
    void atTheLimitPasses() {
        List<ByteBuf> tracked = new ArrayList<>();
        byte[] half = new byte[BufferedJsonBody.MAX_BYTES / 2];

        byte[] bytes = body.buffer(requestOf(tracked, half, half)).block();

        assertEquals(BufferedJsonBody.MAX_BYTES, bytes.length);
        assertReleasedOnce(tracked);
    }

    @Test
    @DisplayName("WST-B-03 one byte over the limit fails and both chunks are released once")
    void overTheLimitFails() {
        List<ByteBuf> tracked = new ArrayList<>();
        byte[] half = new byte[BufferedJsonBody.MAX_BYTES / 2];

        assertThrows(RuntimeException.class,
                () -> body.buffer(requestOf(tracked, half, new byte[BufferedJsonBody.MAX_BYTES / 2 + 1])).block());

        assertReleasedOnce(tracked);
    }

    @Test
    @DisplayName("WST-B-03 undecodable bytes parse to an empty Optional and the chunk is released once")
    void undecodableBytes() {
        List<ByteBuf> tracked = new ArrayList<>();
        byte[] garbage = "{not json".getBytes(StandardCharsets.UTF_8);

        byte[] bytes = body.buffer(requestOf(tracked, garbage)).block();

        assertEquals(Optional.empty(), body.parseObject(bytes));
        assertEquals(Optional.empty(), body.parseObject(new byte[0]));
        assertEquals(Optional.empty(), body.parseObject("[]".getBytes(StandardCharsets.UTF_8)));
        assertReleasedOnce(tracked);
    }

    @Test
    @DisplayName("WST-B-03 replayed bytes equal the original, are fresh on every read, and an empty body replays empty")
    void replayIsIdentical() {
        byte[] original = "{\"name\":\"payments-api\"}".getBytes(StandardCharsets.UTF_8);
        List<ByteBuf> tracked = new ArrayList<>();
        ServerHttpRequest request = requestOf(tracked, original);

        ServerHttpRequest replayed = BufferedJsonBody.replay(request, body.buffer(request).block());

        for (int read = 0; read < 2; read++) {
            byte[] seen = DataBufferUtils.join(replayed.getBody()).map(buffer -> {
                byte[] copy = new byte[buffer.readableByteCount()];
                buffer.read(copy);
                DataBufferUtils.release(buffer);
                return copy;
            }).block();
            assertArrayEquals(original, seen);
        }
        ServerHttpRequest emptyReplay = BufferedJsonBody.replay(request, new byte[0]);
        assertEquals(0, DataBufferUtils.join(emptyReplay.getBody()).map(DataBuffer::readableByteCount).block());
    }

    @Test
    void anEmptyBodyBuffersToEmptyAndUuidFieldsAreStrict() {
        ServerHttpRequest empty = MockServerHttpRequest.post("/x").contentType(MediaType.APPLICATION_JSON).build();
        assertEquals(0, body.buffer(empty).block().length);

        UUID id = UUID.randomUUID();
        JsonNode object = body.parseObject(("{\"a\":\"" + id + "\",\"b\":5,\"c\":null,\"d\":\"not-a-uuid\"}")
                .getBytes(StandardCharsets.UTF_8)).orElseThrow();
        assertEquals(Optional.of(id), BufferedJsonBody.uuidField(object, "a"));
        for (String name : new String[] {"b", "c", "d", "missing"}) {
            assertEquals(Optional.empty(), BufferedJsonBody.uuidField(object, name));
        }
        assertTrue(body.hasJsonContentType(empty));
        assertFalse(body.hasJsonContentType(MockServerHttpRequest.post("/x").contentType(MediaType.TEXT_PLAIN).build()));
        assertFalse(body.hasJsonContentType(MockServerHttpRequest.post("/x").build()));
    }
}
