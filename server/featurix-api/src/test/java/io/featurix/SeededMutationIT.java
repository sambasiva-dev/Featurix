package io.featurix;

import java.time.Duration;

import io.r2dbc.spi.ConnectionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Base of the seed-mutating (M) integration classes. All subclasses share one container, and the seed is restored
 * before every test through {@link SeedReset#restore}, so each test starts on the migration's own seed and the order
 * of tests does not matter. The container is not stopped explicitly: the cached application context of the
 * subclasses keeps using it until the JVM exits, as with the shared fixture of {@link AbstractApiIT}.
 *
 * <p>Reset mechanism, verified empirically: Liquibase {@code dropAll} followed by {@code update} while the
 * application's pooled R2DBC connections stay open.
 */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
abstract class SeededMutationIT {

    private static final PostgreSQLContainer POSTGRES = PostgresSupport.start();

    @Autowired
    private ConnectionFactory connectionFactory;

    protected SeededApi api;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        PostgresSupport.register(registry, POSTGRES);
        MockOAuth2Support.register(registry);
    }

    @BeforeEach
    void restoreSeedAndBindClient(@Value("${local.server.port}") int port) {
        SeedReset.restore(POSTGRES);
        WebTestClient client = WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + port)
                .defaultHeader("Authorization", "Bearer " + MockOAuth2Support.tokens().admin())
                .responseTimeout(Duration.ofSeconds(20))
                .build();
        api = new SeededApi(client, connectionFactory);
    }
}
