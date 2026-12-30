package io.featurix.security;

import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpRequestDecorator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The mechanics both flag guard filters share when the access decision depends on the request body: the content type
 * test, the size-limited buffering, the lenient parse, and the replay of the identical bytes to the controller. It
 * decides nothing. Every buffer it reads is released exactly once, whether the read succeeds, overflows or fails.
 */
final class BufferedJsonBody {

    /** Largest body a non-administrator may send, the same limit the codecs apply. */
    static final int MAX_BYTES = 256 * 1024;

    private static final Pattern UUID_TEXT = Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    private final JsonMapper jsonMapper;

    /**
     * Creates the helper.
     *
     * @param jsonMapper application JSON mapper used for the lenient parse
     */
    BufferedJsonBody(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    /**
     * Tells whether the request declares a JSON content type.
     *
     * @param request the request
     * @return {@code true} for {@code application/json} and compatible types
     */
    boolean hasJsonContentType(ServerHttpRequest request) {
        MediaType contentType = request.getHeaders().getContentType();
        return contentType != null && MediaType.APPLICATION_JSON.isCompatibleWith(contentType);
    }

    /**
     * Buffers the whole body up to {@link #MAX_BYTES}. An empty or missing body is an empty array. A body over the
     * limit fails the stream, and every chunk read is released.
     *
     * @param request the request
     * @return the body bytes; errors propagate to the caller, which must treat them as a refusal
     */
    Mono<byte[]> buffer(ServerHttpRequest request) {
        return DataBufferUtils.join(request.getBody(), MAX_BYTES)
                .map(BufferedJsonBody::bytesOf)
                .defaultIfEmpty(new byte[0]);
    }

    /**
     * Parses bytes as a JSON object without validating anything else.
     *
     * @param bytes the body
     * @return the object, empty for anything undecodable, empty, or not an object
     */
    Optional<JsonNode> parseObject(byte[] bytes) {
        try {
            JsonNode body = jsonMapper.readTree(bytes);
            return body != null && body.isObject() ? Optional.of(body) : Optional.empty();
        } catch (RuntimeException failure) {
            return Optional.empty();
        }
    }

    /**
     * Reads one property as a canonical UUID text.
     *
     * @param object the parsed body
     * @param name the property name
     * @return the UUID, empty when the property is missing, null, not text or not a canonical UUID
     */
    static Optional<UUID> uuidField(JsonNode object, String name) {
        JsonNode node = object.get(name);
        if (node == null || !node.isString() || !UUID_TEXT.matcher(node.asString()).matches()) {
            return Optional.empty();
        }
        return Optional.of(UUID.fromString(node.asString()));
    }

    /**
     * Wraps a request so the controller reads the given bytes, identical to what the client sent.
     *
     * @param request the original request
     * @param bytes the buffered body
     * @return a request whose body is a fresh buffer of {@code bytes} on every subscription
     */
    static ServerHttpRequest replay(ServerHttpRequest request, byte[] bytes) {
        return new ServerHttpRequestDecorator(request) {
            @Override
            public Flux<DataBuffer> getBody() {
                return Flux.defer(() -> Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(bytes)));
            }
        };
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
}
