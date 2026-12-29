package io.featurix;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import io.featurix.AbstractApiIT.Response;
import io.r2dbc.spi.ConnectionFactory;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;

/**
 * Request and query helpers for the integration classes that own a seeded container ({@link SeededRolesIT} and
 * {@link SeededMutationIT}). Environment and role identifiers are read from the API at run time, never copied.
 */
final class SeededApi {

    static final String ROLES = "/api/v1/roles";
    static final String ENVIRONMENTS = "/api/v1/environments";

    private final WebTestClient client;
    private final ConnectionFactory connectionFactory;

    SeededApi(WebTestClient client, ConnectionFactory connectionFactory) {
        this.client = client;
        this.connectionFactory = connectionFactory;
    }

    Response get(String path) {
        return AbstractApiIT.read(client.get().uri(path).exchange());
    }

    Response post(String path, String body) {
        return AbstractApiIT.read(client.post().uri(path).contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body).exchange());
    }

    Response put(String path, String body, String... ifMatch) {
        return AbstractApiIT.read(client.put().uri(path)
                .headers(headers -> Arrays.stream(ifMatch).forEach(headers::setIfMatch))
                .contentType(MediaType.APPLICATION_JSON).bodyValue(body).exchange());
    }

    Response putNoBody(String path, String... ifMatch) {
        return AbstractApiIT.read(client.put().uri(path)
                .headers(headers -> Arrays.stream(ifMatch).forEach(headers::setIfMatch)).exchange());
    }

    Response delete(String path, String... ifMatch) {
        return AbstractApiIT.read(client.delete().uri(path)
                .headers(headers -> Arrays.stream(ifMatch).forEach(headers::setIfMatch)).exchange());
    }

    /** Returns the seeded environment identifiers by name, read from the environment list. */
    Map<String, String> environments() {
        Map<String, String> ids = new LinkedHashMap<>();
        for (JsonNode environment : get(ENVIRONMENTS).body()) {
            ids.put(environment.path("name").asString(), environment.path("id").asString());
        }
        return ids;
    }

    /** Returns the identifier of the listed role with the given name, or fails when there is none. */
    String roleId(String name) {
        for (JsonNode role : get(ROLES).body()) {
            if (name.equals(role.path("name").asString())) {
                return role.path("id").asString();
            }
        }
        throw new IllegalStateException("no role named " + name);
    }

    Response role(String name) {
        return get(ROLES + "/" + roleId(name));
    }

    static String grantPath(String roleId, String responsibility, String environmentId) {
        return ROLES + "/" + roleId + "/grants/" + responsibility + "/environments/" + environmentId;
    }

    /** Returns {@code responsibility@environmentName} for each element of a grants array. */
    static Set<String> grantSet(JsonNode array) {
        return array.valueStream()
                .map(grant -> grant.path("responsibility").asString() + "@"
                        + grant.path("environment").path("name").asString())
                .collect(Collectors.toSet());
    }

    /** Returns {@code responsibility@environmentId} for each element of a grants array. */
    static Set<String> grantIdSet(JsonNode array) {
        return array.valueStream()
                .map(grant -> grant.path("responsibility").asString() + "@"
                        + grant.path("environment").path("id").asString())
                .collect(Collectors.toSet());
    }

    long scalar(String sql) {
        return Mono.from(connectionFactory.create())
                .flatMap(connection -> Mono.from(connection.createStatement(sql).execute())
                        .flatMap(result -> Mono.from(result.map((row, metadata) -> row.get(0, Long.class))))
                        .flatMap(value -> Mono.from(connection.close()).thenReturn(value)))
                .block();
    }

    String text(String sql) {
        return Mono.from(connectionFactory.create())
                .flatMap(connection -> Mono.from(connection.createStatement(sql).execute())
                        .flatMap(result -> Mono.from(result.map((row, metadata) -> row.get(0, String.class))))
                        .flatMap(value -> Mono.from(connection.close()).thenReturn(value)))
                .block();
    }
}
