package io.featurix;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * I-01 and X-01: a missing audience, issuer, tenant id or identity claim stops start-up before any port is bound, so no request can
 * be served.
 */
@Tag("integration")
class SecurityStartupIT {

    private static final PostgreSQLContainer POSTGRES = PostgresSupport.start();

    @ParameterizedTest
    @ValueSource(strings = {"audience", "issuer", "tenant-id", "identity-claim"})
    void startupFailsNamingTheMissingPropertyAndNeverBindsThePort(String missing) throws IOException {
        int port = freePort();
        List<String> arguments = new ArrayList<>();
        List<String> properties = new ArrayList<>(List.of(
                "server.port=" + port,
                "FEATURIX_DB_HOST=" + POSTGRES.getHost(),
                "FEATURIX_DB_PORT=" + POSTGRES.getMappedPort(5432),
                "FEATURIX_DB_NAME=" + POSTGRES.getDatabaseName(),
                "FEATURIX_DB_USER=" + POSTGRES.getUsername(),
                "FEATURIX_DB_PASSWORD=" + POSTGRES.getPassword()));
        if (missing.equals("identity-claim")) {
            // The test classpath supplies a default claim, so "missing" is a blank command line value here.
            arguments.add("--featurix.security.identity-claim=");
        }
        for (String setting : List.of("issuer=https://idp.example/featurix", "audience=featurix-api",
                "tenant-id=11111111-1111-1111-1111-111111111111", "identity-claim=oid")) {
            if (!setting.startsWith(missing + "=")) {
                properties.add("featurix.security." + setting);
            }
        }
        ConfigurableApplicationContext started = null;
        RuntimeException failure = null;
        try {
            started = new SpringApplicationBuilder(FeaturixApiApplication.class)
                    .web(WebApplicationType.REACTIVE)
                    .properties(properties.toArray(String[]::new))
                    .run(arguments.toArray(String[]::new));
        } catch (RuntimeException e) {
            failure = e;
        } finally {
            if (started != null) {
                started.close();
            }
        }

        assertNotNull(failure, "start-up must fail without featurix.security." + missing);
        String text = chain(failure);
        String reported = switch (missing) {
            case "tenant-id" -> "tenantId";
            case "identity-claim" -> "identityClaim";
            default -> missing;
        };
        assertTrue(text.contains("featurix.security." + reported),
                "failure must name featurix.security." + reported + " but was: " + text);
        assertThrows(IOException.class, () -> connect(port), "port must never be bound");
    }

    /** UAC-AUT-74: with the identity claim and the other three settings, the API starts and reports health. */
    @Test
    void startsAndReportsHealthWhenTheIdentityClaimIsSet() {
        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(FeaturixApiApplication.class)
                .web(WebApplicationType.REACTIVE)
                .properties("server.port=0",
                        "FEATURIX_DB_HOST=" + POSTGRES.getHost(),
                        "FEATURIX_DB_PORT=" + POSTGRES.getMappedPort(5432),
                        "FEATURIX_DB_NAME=" + POSTGRES.getDatabaseName(),
                        "FEATURIX_DB_USER=" + POSTGRES.getUsername(),
                        "FEATURIX_DB_PASSWORD=" + POSTGRES.getPassword(),
                        "featurix.security.issuer=https://idp.example/featurix",
                        "featurix.security.audience=featurix-api",
                        "featurix.security.tenant-id=11111111-1111-1111-1111-111111111111",
                        "featurix.security.identity-claim=oid")
                .run()) {
            int port = Integer.parseInt(context.getEnvironment().getProperty("local.server.port"));
            WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build()
                    .get().uri("/actuator/health").exchange()
                    .expectStatus().isOk()
                    .expectBody().jsonPath("$.status").isEqualTo("UP");
        }
    }

    private static String chain(Throwable failure) {
        StringBuilder text = new StringBuilder();
        for (Throwable t = failure; t != null; t = t.getCause() == t ? null : t.getCause()) {
            text.append(t.getClass().getSimpleName()).append(": ").append(t.getMessage()).append('\n');
        }
        return text.toString();
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private static void connect(int port) throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("localhost", port), 1000);
        }
    }
}
