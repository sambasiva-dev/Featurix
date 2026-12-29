package io.featurix;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.springframework.http.MediaType;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;

/**
 * Base for role integration tests: shares the full-stack harness of {@link AbstractWorkflowIT} and adds request helpers
 * for {@code /api/v1/roles}. The shared fixture empties the role, workspace, workflow and environment tables around
 * every test, seeded roles included, so each test creates the environments and roles it needs through the real APIs.
 */
@Tag("integration")
abstract class AbstractRoleIT extends AbstractWorkflowIT {

    protected static final String ROLES = "/api/v1/roles";

    /**
     * Builds a role request body.
     *
     * @param name role name
     * @param description role description
     * @return JSON body
     */
    protected static String roleBody(String name, String description) {
        return "{\"name\":\"" + name + "\",\"description\":\"" + description + "\"}";
    }

    /**
     * Creates the four environments {@code Dev}, {@code Test}, {@code Stage} and {@code Production} through the API.
     *
     * @return environment identifier by name, in creation order
     */
    protected Map<String, String> fourEnvironments() {
        Map<String, String> ids = new LinkedHashMap<>();
        for (String name : new String[] {"Dev", "Test", "Stage", "Production"}) {
            ids.put(name, createEnvironment(name));
        }
        return ids;
    }

    protected Response createRole(String name, String description) {
        return createRole(roleBody(name, description));
    }

    protected Response createRole(String body) {
        return read(client.post().uri(ROLES).contentType(MediaType.APPLICATION_JSON).bodyValue(body).exchange());
    }

    protected Response getRole(String id) {
        return get(ROLES + "/" + id);
    }

    protected Response listRoles() {
        return get(ROLES);
    }

    protected Response putRole(String id, String body, String... ifMatch) {
        return read(client.put().uri(ROLES + "/" + id)
                .headers(headers -> Arrays.stream(ifMatch).forEach(headers::setIfMatch))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange());
    }

    protected Response deleteRole(String id, String... ifMatch) {
        return read(client.delete().uri(ROLES + "/" + id)
                .headers(headers -> Arrays.stream(ifMatch).forEach(headers::setIfMatch))
                .exchange());
    }

    protected Response addGrant(String roleId, String responsibility, String environmentId, String... ifMatch) {
        return read(client.put().uri(grantPath(roleId, responsibility, environmentId))
                .headers(headers -> Arrays.stream(ifMatch).forEach(headers::setIfMatch))
                .exchange());
    }

    protected Response removeGrant(String roleId, String responsibility, String environmentId, String... ifMatch) {
        return read(client.delete().uri(grantPath(roleId, responsibility, environmentId))
                .headers(headers -> Arrays.stream(ifMatch).forEach(headers::setIfMatch))
                .exchange());
    }

    protected static String grantPath(String roleId, String responsibility, String environmentId) {
        return ROLES + "/" + roleId + "/grants/" + responsibility + "/environments/" + environmentId;
    }

    /**
     * Returns the {@code responsibility@environmentName} pairs of one grant array of a role body.
     *
     * @param array a {@code grants} or {@code effectiveGrants} node
     * @return the pairs
     */
    protected static Set<String> grantsOf(JsonNode array) {
        return array.valueStream()
                .map(grant -> grant.path("responsibility").asString() + "@"
                        + grant.path("environment").path("name").asString())
                .collect(Collectors.toSet());
    }

    /**
     * Returns the {@code responsibility@environmentName} pairs of a grant array in body order.
     *
     * @param array a {@code grants} or {@code effectiveGrants} node
     * @return the pairs in order
     */
    protected static java.util.List<String> grantListOf(JsonNode array) {
        return array.valueStream()
                .map(grant -> grant.path("responsibility").asString() + "@"
                        + grant.path("environment").path("name").asString())
                .toList();
    }

    /**
     * Runs a single-value query on a fresh connection and returns the first column of the first row as text.
     *
     * @param sql query returning one text value
     * @return the value
     */
    protected String text(String sql) {
        return Mono.from(connectionFactory.create())
                .flatMap(connection -> Mono.from(connection.createStatement(sql).execute())
                        .flatMap(result -> Mono.from(result.map((row, metadata) -> row.get(0, String.class))))
                        .flatMap(value -> Mono.from(connection.close()).thenReturn(value)))
                .block();
    }

    /**
     * Counts the grant rows of a role straight from the database.
     *
     * @param roleId role identifier
     * @return number of stored grant rows
     */
    protected long grantRows(String roleId) {
        return scalar("SELECT count(*) FROM role_grants WHERE role_id = '" + roleId + "'");
    }

    /**
     * Polls until the given number of sessions wait on a lock, failing after a bounded time. Lock waits are the only
     * observable proof that a request reached the point it must be held at; nothing here sleeps.
     *
     * @param expected number of sessions that must be waiting
     */
    protected void awaitLockWaiters(int expected) {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(10));
        while (scalar("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' "
                + "AND pid <> pg_backend_pid()") < expected) {
            Assertions.assertTrue(Instant.now().isBefore(deadline),
                    "expected " + expected + " sessions waiting on a lock");
            Thread.onSpinWait();
        }
    }

    /**
     * Asserts that no grant points at a missing environment: every environment shown in a role still exists under
     * the same name, and a direct query (which the API's join could hide) finds no grant without an environment.
     */
    protected void assertNoDanglingGrants() {
        for (JsonNode role : listRoles().body()) {
            for (String array : new String[] {"grants", "effectiveGrants"}) {
                for (JsonNode grant : role.path(array)) {
                    String id = grant.path("environment").path("id").asString();
                    Response environment = get(PATH + "/" + id);
                    Assertions.assertEquals(200, environment.status(), "grant refers to missing environment " + id);
                    Assertions.assertEquals(grant.path("environment").path("name").asString(),
                            environment.text("name"));
                }
            }
        }
        Assertions.assertEquals(0, scalar("SELECT count(*) FROM role_grants g LEFT JOIN environments e "
                + "ON e.id = g.environment_id WHERE e.id IS NULL"));
    }
}
