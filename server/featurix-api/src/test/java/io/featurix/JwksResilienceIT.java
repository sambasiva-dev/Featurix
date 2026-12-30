package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.atomic.AtomicReference;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * X-04 and X-05: what the API does while its identity provider is unreachable, and when keys change. The class owns a
 * dedicated mock container on a fixed host port, so stopping and restarting it keeps the issuer URL and never touches
 * the mock the other test classes share.
 */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class JwksResilienceIT {

    private static final String PATH = "/api/v1/environments";
    private static final PostgreSQLContainer POSTGRES = PostgresSupport.start();
    private static final int MOCK_PORT = freePort();

    private static GenericContainer<?> mock = MockOAuth2Support.start(true, MOCK_PORT);

    /**
     * The mock publishes its signing key under the issuer id as {@code kid}, so a restarted mock can never present a
     * new {@code kid} at the same URL. The application therefore reads its keys through this relay, which forwards to
     * the mock under whichever issuer id is current; changing it is the test's stand-in for a rotation that
     * publishes a new key id at the same key-set address.
     */
    private static final AtomicReference<String> KEYS_ISSUER_ID = new AtomicReference<>(TestTokens.ISSUER_ID);
    private static final HttpServer RELAY = startRelay();

    private WebTestClient client;
    private ListAppender<ILoggingEvent> appender;
    private Logger root;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        PostgresSupport.register(registry, POSTGRES);
        registry.add("featurix.security.issuer", () -> MockOAuth2Support.issuer(mock));
        registry.add("featurix.security.jwk-set-uri", () -> "http://127.0.0.1:" + RELAY.getAddress().getPort() + "/jwks");
        registry.add("featurix.security.audience", () -> TestTokens.AUDIENCE);
        registry.add("featurix.security.tenant-id", () -> TestTokens.TENANT);
        registry.add("featurix.security.identity-claim", () -> TestTokens.IDENTITY_CLAIM);
    }

    @BeforeEach
    void prepare(@Value("${local.server.port}") int port) {
        client = WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + port)
                .responseTimeout(Duration.ofSeconds(30))
                .build();
        root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        appender = new ListAppender<>();
        appender.start();
        root.addAppender(appender);
    }

    @AfterEach
    void detach() {
        root.detachAppender(appender);
        appender.stop();
    }

    @AfterAll
    static void stopDedicatedMock() {
        RELAY.stop(0);
        if (mock.isRunning()) {
            mock.stop();
        }
    }

    private int statusOf(String token) {
        return client.get().uri(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange().expectBody().returnResult().getStatus().value();
    }

    private List<String> warnings() {
        List<String> messages = new ArrayList<>();
        for (ILoggingEvent event : new ArrayList<>(appender.list)) {
            if (event.getLevel().isGreaterOrEqual(ch.qos.logback.classic.Level.WARN)) {
                messages.add(event.getFormattedMessage());
            }
        }
        return messages;
    }

    @Test
    @DisplayName("X-04 cached keys survive an outage, an unknown kid is 401, and a new key is accepted after restart")
    void x04OutageAndRotation() {
        TestTokens tokens = new TestTokens(MockOAuth2Support.issuer(mock));
        String cached = tokens.admin();
        assertEquals(200, statusOf(cached), "warm-up must succeed before the outage");

        mock.stop();

        // The keys fetched during warm-up are still cached.
        assertEquals(200, statusOf(cached), "a token whose key is cached must still be accepted");

        // A kid the cache does not know forces a refetch, which fails: 401 (never 500) with the reason logged.
        String unknownKid = tokens.signedByUnknownKid();
        int before = warnings().size();
        assertEquals(401, statusOf(unknownKid));
        List<String> after = warnings().subList(before, warnings().size());
        assertTrue(after.stream().anyMatch(message -> message.contains("reason=invalid token")),
                () -> "no 'invalid token' WARN in " + after);
        assertFalse(after.stream().anyMatch(message -> message.contains(unknownKid)), "token must not be logged");

        // The failed refetch must not have damaged the cache.
        assertEquals(200, statusOf(cached), "the cached key must survive a failed refetch");

        // Observed limitation: the mock restarts with a NEW key but the SAME kid (it names the key after the issuer
        // id). The cached key still matches that kid, so there is no refetch and the signature check fails.
        mock.stop();
        mock = MockOAuth2Support.start(false, MOCK_PORT);
        String sameKidNewKey = MockOAuth2Support.clientCredentialsToken(mock, MockOAuth2Support.ADMIN_CLIENT);
        assertEquals(401, statusOf(sameKidNewKey), "same kid, new key: the cache is not refreshed");
        assertTrue(warnings().stream().anyMatch(message -> message.contains("reason=invalid signature")),
                () -> "no 'invalid signature' WARN in " + warnings());

        // Rotation with a new kid: publish the key under another kid; the unknown kid forces a refetch that succeeds.
        mock.stop();
        mock = MockOAuth2Support.start(true, MOCK_PORT);
        KEYS_ISSUER_ID.set("rotated");
        String rotated = tokens.spec().keyId("rotated").sign();
        assertEquals(200, statusOf(rotated), "a token with a new kid is accepted once the keys are refetched");

        // The refetched set replaced the old one, so the retired kid is no longer accepted.
        assertEquals(401, statusOf(cached), "the retired kid is unknown after the refetch");
    }

    @Test
    @DisplayName("X-05 cold start with the identity provider down starts, answers 401 on the API and 200 on health")
    void x05ColdStartWithIdentityProviderDown() {
        String issuer = "http://localhost:" + freePort() + "/" + TestTokens.ISSUER_ID;
        String token = new TestTokens(issuer).admin();
        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(FeaturixApiApplication.class)
                .web(WebApplicationType.REACTIVE)
                .properties("server.port=0",
                        "FEATURIX_DB_HOST=" + POSTGRES.getHost(),
                        "FEATURIX_DB_PORT=" + POSTGRES.getMappedPort(5432),
                        "FEATURIX_DB_NAME=" + POSTGRES.getDatabaseName(),
                        "FEATURIX_DB_USER=" + POSTGRES.getUsername(),
                        "FEATURIX_DB_PASSWORD=" + POSTGRES.getPassword(),
                        "featurix.security.issuer=" + issuer,
                        "featurix.security.audience=" + TestTokens.AUDIENCE,
                        "featurix.security.tenant-id=" + TestTokens.TENANT,
                        "featurix.security.identity-claim=" + TestTokens.IDENTITY_CLAIM)
                .run()) {
            assertTrue(context.isRunning(), "the context must start without the identity provider");
            int port = Integer.parseInt(context.getEnvironment().getProperty("local.server.port"));
            WebTestClient cold = WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port)
                    .responseTimeout(Duration.ofSeconds(30)).build();

            int api = cold.get().uri(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .exchange().expectBody().returnResult().getStatus().value();
            int health = cold.get().uri("/actuator/health").exchange().expectBody().returnResult().getStatus().value();

            assertEquals(401, api);
            assertEquals(200, health);
        }
    }

    private static HttpServer startRelay() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            HttpClient upstream = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
            server.createContext("/jwks", exchange -> {
                int status;
                byte[] body;
                try {
                    URI target = URI.create("http://localhost:" + MOCK_PORT + "/" + KEYS_ISSUER_ID.get() + "/jwks");
                    HttpResponse<byte[]> answer = upstream.send(
                            HttpRequest.newBuilder(target).timeout(Duration.ofSeconds(3)).build(),
                            HttpResponse.BodyHandlers.ofByteArray());
                    status = answer.statusCode();
                    body = answer.body();
                } catch (IOException e) {
                    status = 502;
                    body = new byte[0];
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    status = 502;
                    body = new byte[0];
                }
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
                if (body.length > 0) {
                    exchange.getResponseBody().write(body);
                }
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException("cannot start the key-set relay", e);
        }
    }

    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException("no free port", e);
        }
    }
}
