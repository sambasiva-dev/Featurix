package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;

import io.featurix.environment.entity.EnvironmentEntity;
import io.featurix.environment.repository.EnvironmentRepository;
import io.featurix.workflow.repository.WorkflowRepository;
import io.r2dbc.spi.ConnectionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.postgresql.PostgreSQLContainer;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Full-stack integration harness: the real application on a random port against one shared PostgreSQL container and
 * the shared mock identity provider, with an empty {@code environments} table around every test. {@link #client}
 * sends an {@code ADMIN} bearer token by default, so the existing tests keep their meaning; a test that needs another
 * identity overrides the {@code Authorization} header per request.
 */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
abstract class AbstractApiIT {

    protected static final String PATH = "/api/v1/environments";
    protected static final Instant FIXTURE_TIME = Instant.parse("2026-12-20T10:00:00Z");

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final PostgreSQLContainer POSTGRES = PostgresSupport.start();

    @Autowired
    protected EnvironmentRepository repository;

    @Autowired
    protected WorkflowRepository workflowRepository;

    @Autowired
    protected ConnectionFactory connectionFactory;

    protected WebTestClient client;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        PostgresSupport.register(registry, POSTGRES);
        MockOAuth2Support.register(registry);
    }

    @BeforeEach
    void prepare(@Value("${local.server.port}") int port) {
        client = WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + port)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + MockOAuth2Support.tokens().admin())
                .responseTimeout(Duration.ofSeconds(20))
                .build();
        clearAll();
    }

    @AfterEach
    void cleanUp() {
        clearAll();
    }

    /**
     * Empties the feature flag, user, role, workspace, workflow and environment tables, without re-seeding. Role
     * grants and user assignments go through the foreign keys of the truncation, and users are listed explicitly
     * because nothing refers to them. The seeded roles, including the protected Admin row, are removed
     * too; {@code TRUNCATE} bypasses the Admin row trigger that a row delete would hit. Feature flags are
     * deleted first, so their shares cascade; the foreign keys from flags to workspaces are NO ACTION and would
     * otherwise refuse the workspace truncation. The seeded "Standard Release" workflow and the Global workspace are
     * removed too; tests that need them use {@code SeededSystemIT}, which never truncates. {@code TRUNCATE} is used
     * instead of {@code deleteAll()} because the seeded Global row is protected from row deletes by a database trigger.
     */
    protected void clearAll() {
        execute("DELETE FROM feature_flags");
        execute("DELETE FROM workspace_team_assignments");
        execute("TRUNCATE TABLE users, roles, workspaces, workflows, environments CASCADE");
    }

    /**
     * Runs a single-value query on a fresh connection and returns the first column of the first row as a long.
     *
     * @param sql query returning one bigint
     * @return the value
     */
    protected long scalar(String sql) {
        return Mono.from(connectionFactory.create())
                .flatMap(connection -> Mono.from(connection.createStatement(sql).execute())
                        .flatMap(result -> Mono.from(result.map((row, metadata) -> row.get(0, Long.class))))
                        .flatMap(value -> Mono.from(connection.close()).thenReturn(value)))
                .block();
    }

    /**
     * Runs a statement that returns no rows, such as DDL or a data change, on a fresh connection.
     *
     * @param sql statement to run
     */
    protected void execute(String sql) {
        Mono.from(connectionFactory.create())
                .flatMap(connection -> Mono.from(connection.createStatement(sql).execute())
                        .flatMap(result -> Mono.from(result.getRowsUpdated()))
                        .then(Mono.from(connection.close())))
                .block();
    }

    protected EnvironmentEntity insert(String name, String description, long version) {
        EnvironmentEntity row = repository.save(new EnvironmentEntity(
                UUID.randomUUID(), name, description, FIXTURE_TIME, FIXTURE_TIME, 0L)).block();
        while (row.version() < version) {
            row = repository.save(row).block();
        }
        return row;
    }

    protected Response get(String path) {
        return read(client.get().uri(path).exchange());
    }

    protected Response post(String body) {
        return read(client.post().uri(PATH).contentType(MediaType.APPLICATION_JSON).bodyValue(body).exchange());
    }

    protected Response put(String id, String body, String... ifMatch) {
        return read(client.put().uri(PATH + "/" + id)
                .headers(headers -> Arrays.stream(ifMatch).forEach(headers::setIfMatch))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange());
    }

    /** Sends a PUT to one environment, given the path suffix after the environment collection, such as {@code /id}. */
    protected Response putEnvironment(String suffix, String body) {
        return read(client.put().uri(PATH + suffix)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange());
    }

    protected Response delete(String id, String... ifMatch) {
        return read(client.delete().uri(PATH + "/" + id)
                .headers(headers -> Arrays.stream(ifMatch).forEach(headers::setIfMatch))
                .exchange());
    }

    protected static void assertProblem(Response response, int status, String instance) {
        assertEquals(status, response.status());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, response.headers().getContentType());
        assertEquals(status, response.body().path("status").asInt());
        assertEquals(instance, response.body().path("instance").asString());
        assertFalse(response.body().path("title").asString().isBlank());
        assertFalse(response.body().path("detail").asString().isBlank());
        assertFalse(response.body().has("trace"));
        assertFalse(response.body().has("stackTrace"));
    }

    protected static Response read(WebTestClient.ResponseSpec spec) {
        EntityExchangeResult<byte[]> result = spec.expectBody().returnResult();
        byte[] bytes = result.getResponseBody();
        JsonNode body = bytes == null || bytes.length == 0 ? null : JSON.readTree(bytes);
        return new Response(result.getStatus().value(), result.getResponseHeaders(), body);
    }

    /** Status, headers, and parsed JSON body ({@code null} when empty) of one exchange. */
    protected record Response(int status, HttpHeaders headers, JsonNode body) {

        String id() {
            return body.path("id").asString();
        }

        String text(String property) {
            return body.path(property).asString();
        }

        String etag() {
            return headers.getETag();
        }
    }
}
