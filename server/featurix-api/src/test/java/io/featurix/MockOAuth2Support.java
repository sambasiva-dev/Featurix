package io.featurix;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import com.github.dockerjava.api.model.ExposedPort;
import com.github.dockerjava.api.model.PortBinding;
import com.github.dockerjava.api.model.Ports;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Starts one {@code mock-oauth2-server} container per JVM and points the application's {@code featurix.security.*}
 * settings at it. The container's signing key is the run-time key of {@link TestTokens}, so tokens signed locally
 * verify against the JWKS the mock publishes, and the mock also issues real client-credentials tokens for
 * {@value #ADMIN_CLIENT} and {@value #NOROLES_CLIENT}.
 */
final class MockOAuth2Support {

    /** Client id whose tokens carry the {@code featurix-admin} role. */
    static final String ADMIN_CLIENT = "featurix-admin-client";
    /** Client id whose tokens carry no roles claim. */
    static final String NOROLES_CLIENT = "featurix-noroles-client";

    private static final String IMAGE = "ghcr.io/navikt/mock-oauth2-server:2.1.10";
    private static final int PORT = 8080;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private MockOAuth2Support() {
    }

    /** Holder idiom: the container starts on first use and lives until the JVM exits. */
    private static final class Holder {
        private static final GenericContainer<?> CONTAINER = start();
    }

    /**
     * Starts a new mock container configured with the test signing key.
     *
     * @return the started container
     */
    static GenericContainer<?> start() {
        return start(true, null);
    }

    /**
     * Starts a new mock container.
     *
     * @param withTestSigningKey {@code true} to publish the run-time test key; {@code false} to let the mock
     *         generate its own key, whose private half only the mock's token endpoint can use
     * @param hostPort fixed host port, so a restarted container keeps its issuer URL, or {@code null} for a random one
     * @return the started container
     */
    static GenericContainer<?> start(boolean withTestSigningKey, Integer hostPort) {
        try {
            Path config = Files.createTempFile("mock-oauth2-config", ".json");
            config.toFile().deleteOnExit();
            Files.writeString(config, JSON.writeValueAsString(config(withTestSigningKey)));
            GenericContainer<?> container = new GenericContainer<>(IMAGE)
                    .withExposedPorts(PORT)
                    .withEnv("JSON_CONFIG_PATH", "/config/config.json")
                    .withCopyFileToContainer(MountableFile.forHostPath(config), "/config/config.json")
                    .waitingFor(Wait.forHttp("/isalive").forPort(PORT).forStatusCode(200));
            if (hostPort != null) {
                container.withCreateContainerCmdModifier(command -> command.getHostConfig().withPortBindings(
                        new PortBinding(Ports.Binding.bindPort(hostPort), new ExposedPort(PORT))));
            }
            container.start();
            return container;
        } catch (IOException e) {
            throw new IllegalStateException("cannot write the mock-oauth2-server config", e);
        }
    }

    /**
     * Returns the shared container, starting it on first use.
     *
     * @return the container
     */
    static GenericContainer<?> container() {
        return Holder.CONTAINER;
    }

    /**
     * Returns the issuer the shared mock puts in its tokens: its mapped URL plus the issuer id.
     *
     * @return issuer URL
     */
    static String issuer() {
        return issuer(container());
    }

    /**
     * Returns the issuer of the given mock container.
     *
     * @param container started mock container
     * @return issuer URL
     */
    static String issuer(GenericContainer<?> container) {
        return "http://" + container.getHost() + ":" + container.getMappedPort(PORT) + "/" + TestTokens.ISSUER_ID;
    }

    /**
     * Registers the required {@code featurix.security.*} settings for the shared mock.
     *
     * @param registry dynamic property registry of the test class
     */
    static void register(DynamicPropertyRegistry registry) {
        registry.add("featurix.security.issuer", MockOAuth2Support::issuer);
        registry.add("featurix.security.audience", () -> TestTokens.AUDIENCE);
        registry.add("featurix.security.tenant-id", () -> TestTokens.TENANT);
        registry.add("featurix.security.identity-claim", () -> TestTokens.IDENTITY_CLAIM);
    }

    /**
     * Creates a token factory whose valid tokens claim the shared mock's issuer.
     *
     * @return token factory
     */
    static TestTokens tokens() {
        return new TestTokens(issuer());
    }

    /**
     * Fetches an access token for a client from the shared mock's token endpoint.
     *
     * @param clientId client id selecting the claim mapping
     * @return the compact access token
     */
    static String clientCredentialsToken(String clientId) {
        return clientCredentialsToken(container(), clientId);
    }

    /**
     * Fetches an access token for a client from the given mock's token endpoint.
     *
     * @param container started mock container
     * @param clientId client id selecting the claim mapping
     * @return the compact access token
     */
    static String clientCredentialsToken(GenericContainer<?> container, String clientId) {
        String form = "grant_type=client_credentials&client_id=" + clientId + "&client_secret=secret";
        HttpRequest request = HttpRequest.newBuilder(URI.create(issuer(container) + "/token"))
                .timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build();
        try {
            HttpResponse<String> response = HttpClient.newHttpClient()
                    .send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new IllegalStateException("token endpoint answered " + response.statusCode());
            }
            return JSON.readTree(response.body()).path("access_token").asString();
        } catch (IOException e) {
            throw new IllegalStateException("token request failed", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("token request interrupted", e);
        }
    }

    private static JsonNode config(boolean withTestSigningKey) {
        ObjectNode root = JSON.createObjectNode();
        root.put("interactiveLogin", false);
        root.put("httpServer", "NettyWrapper");
        if (withTestSigningKey) {
            ObjectNode keyProvider = root.putObject("tokenProvider").putObject("keyProvider");
            keyProvider.put("initialKeys", TestTokens.signingKeyJson());
            keyProvider.put("algorithm", "RS256");
        }
        ObjectNode callback = root.putArray("tokenCallbacks").addObject();
        callback.put("issuerId", TestTokens.ISSUER_ID);
        callback.put("tokenExpiry", 3600);
        ArrayNode mappings = callback.putArray("requestMappings");
        mapping(mappings, ADMIN_CLIENT, true);
        mapping(mappings, NOROLES_CLIENT, false);
        return root;
    }

    private static void mapping(ArrayNode mappings, String clientId, boolean admin) {
        ObjectNode mapping = mappings.addObject();
        mapping.put("requestParam", "client_id");
        mapping.put("match", clientId);
        ObjectNode claims = mapping.putObject("claims");
        claims.put("sub", clientId);
        claims.putArray("aud").add(TestTokens.AUDIENCE);
        claims.put("tid", TestTokens.TENANT);
        if (admin) {
            claims.putArray("roles").add(TestTokens.ADMIN_ROLE);
        }
    }
}
