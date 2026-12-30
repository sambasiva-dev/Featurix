package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import io.featurix.AbstractApiIT.Response;
import io.featurix.core.workspace.WorkspaceRules;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.springframework.http.MediaType;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Base for feature flag integration tests against the full host: the real database, Liquibase and security chain.
 *
 * <p>Each test starts from an empty database, then creates one default workflow and the Global row. The migration seeds
 * Global, and the per-test truncation removes it, so this class inserts it again exactly as the migration does. Nothing
 * else is faked.
 */
@Tag("integration")
abstract class AbstractFeatureFlagIT extends AbstractWorkspaceIT {

    protected static final String FEATURES = "/api/v1/features";
    protected static final String GLOBAL_ID = WorkspaceRules.GLOBAL_ID.toString();
    protected static final String DESCRIPTION = "Toggle for the team";
    protected static final String BOOLEAN_VALUE = "{\"enabled\":true}";

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /** The default workflow that every test workspace and the Global row point at; created once per test. */
    protected String defaultWorkflow;

    /** Identifier of the Dev environment created with the default workflow; the default environment of flag bodies. */
    protected static String devId;

    /** Identifier of the Test environment created with the default workflow. */
    protected static String testEnvId;

    @BeforeEach
    void seedFeatureFlagFixture() {
        defaultWorkflow = workflowFixture();
        devId = text("SELECT id::text FROM environments WHERE name = 'Dev'");
        testEnvId = text("SELECT id::text FROM environments WHERE name = 'Test'");
        execute("INSERT INTO workspaces (id, name, description, default_workflow_id, version, created_at, updated_at)"
                + " VALUES ('" + GLOBAL_ID + "', 'Global', 'Shared by the whole organization', '" + defaultWorkflow
                + "', 1, now(), now())");
    }

    /**
     * Creates a workspace through the API, on the default workflow.
     *
     * @param name workspace name
     * @return workspace identifier
     */
    protected String workspace(String name) {
        Response created = createWorkspace(workspaceBody(name, "Team workspace", defaultWorkflow));
        assertEquals(201, created.status(), () -> "workspace " + name + " was not created: " + created.body());
        return created.id();
    }

    /**
     * Creates a feature flag and requires 201.
     *
     * @param body JSON request body
     * @return the 201 response
     */
    protected Response createOk(String body) {
        Response created = createFlag(body);
        assertEquals(201, created.status(), () -> "flag was not created: " + created.body());
        return created;
    }

    protected Response createFlag(String body) {
        return read(client.post().uri(FEATURES).contentType(MediaType.APPLICATION_JSON).bodyValue(body).exchange());
    }

    protected Response getFlag(String id) {
        return read(client.get().uri(FEATURES + "/" + id).exchange());
    }

    /**
     * Lists the flags a workspace sees. A {@code null} name sends no filter, which means Global.
     *
     * @param workspaceName the workspace name filter, or {@code null}
     * @return the list response
     */
    protected Response listFlags(String workspaceName) {
        return read(client.get().uri(uriBuilder -> {
            uriBuilder.path(FEATURES);
            if (workspaceName != null) {
                uriBuilder.queryParam("workspaceName", workspaceName);
            }
            return uriBuilder.build();
        }).exchange());
    }

    protected Response putFlag(String id, String body, String... ifMatch) {
        return read(client.put().uri(FEATURES + "/" + id)
                .headers(headers -> Arrays.stream(ifMatch).forEach(headers::setIfMatch))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange());
    }

    protected Response deleteFlag(String id) {
        return read(client.delete().uri(FEATURES + "/" + id).exchange());
    }

    /**
     * Builds a feature flag body with the default description and no shares or status property.
     *
     * @param name flag name as submitted
     * @param owner owning workspace identifier
     * @param type feature flag type
     * @param value value JSON text
     * @return JSON body
     */
    protected static String flagBody(String name, String owner, String type, String value) {
        return flagBody(name, DESCRIPTION, owner, type, value, null, null);
    }

    /**
     * Builds a feature flag body with the default description. A {@code null} argument leaves that property out.
     *
     * @param name flag name as submitted
     * @param owner owning workspace identifier
     * @param type feature flag type
     * @param value value JSON text
     * @param sharesJson JSON array text of shared workspaces, or {@code null}
     * @param statusJson JSON boolean text for status, or {@code null}
     * @return JSON body
     */
    protected static String flagBody(String name, String owner, String type, String value, String sharesJson,
            String statusJson) {
        return flagBody(name, DESCRIPTION, owner, type, value, sharesJson, statusJson);
    }

    /**
     * Builds a feature flag body. A {@code null} argument leaves that property out.
     *
     * @param name flag name as submitted
     * @param description flag description as submitted
     * @param owner owning workspace identifier
     * @param type feature flag type
     * @param value value JSON text
     * @param sharesJson JSON array text of shared workspaces, or {@code null}
     * @param statusJson JSON boolean text for status, or {@code null}
     * @return JSON body
     */
    protected static String flagBody(String name, String description, String owner, String type, String value,
            String sharesJson, String statusJson) {
        return flagBodyIn(name, description, owner, devId, type, value, sharesJson, statusJson);
    }

    /**
     * Builds a feature flag body in a given environment. A {@code null} argument leaves that property out.
     *
     * @param name flag name as submitted
     * @param description flag description as submitted
     * @param owner owning workspace identifier
     * @param environment environment identifier, or {@code null} to leave it out
     * @param type feature flag type
     * @param value value JSON text
     * @param sharesJson JSON array text of shared workspaces, or {@code null}
     * @param statusJson JSON boolean text for status, or {@code null}
     * @return JSON body
     */
    protected static String flagBodyIn(String name, String description, String owner, String environment,
            String type, String value, String sharesJson, String statusJson) {
        StringBuilder body = new StringBuilder("{\"name\":\"").append(name)
                .append("\",\"description\":\"").append(description)
                .append("\",\"workspaceId\":\"").append(owner);
        if (environment != null) {
            body.append("\",\"environmentId\":\"").append(environment);
        }
        body.append("\",\"type\":\"").append(type)
                .append("\",\"value\":").append(value);
        if (sharesJson != null) {
            body.append(",\"sharedWorkspaces\":").append(sharesJson);
        }
        if (statusJson != null) {
            body.append(",\"status\":").append(statusJson);
        }
        return body.append('}').toString();
    }

    /**
     * Builds a JSON array of workspace identifiers in the given order.
     *
     * @param workspaceIds identifiers
     * @return JSON array text
     */
    protected static String shares(String... workspaceIds) {
        return Arrays.stream(workspaceIds)
                .map(id -> "\"" + id + "\"")
                .collect(Collectors.joining(",", "[", "]"));
    }

    /**
     * Parses JSON text into a tree, for comparison with a response body.
     *
     * @param text JSON text
     * @return the tree
     */
    protected static JsonNode json(String text) {
        return MAPPER.readTree(text);
    }

    /**
     * Returns the shared workspace identifiers of a flag response, in the order the response gives them.
     *
     * @param flag flag response
     * @return identifiers
     */
    protected static List<String> sharedOf(Response flag) {
        List<String> ids = new ArrayList<>();
        for (JsonNode share : flag.body().path("sharedWorkspaces")) {
            ids.add(share.asString());
        }
        return ids;
    }

    /**
     * Returns the names of a list response, in the order the response gives them.
     *
     * @param list list response
     * @return names
     */
    protected static List<String> namesOf(Response list) {
        List<String> names = new ArrayList<>();
        for (JsonNode flag : list.body()) {
            names.add(flag.path("name").asString());
        }
        return names;
    }

    /**
     * Asserts a problem response with a field error for the given field, and the given code when one is named.
     *
     * @param response the response
     * @param status expected HTTP status
     * @param field the {@code errors[].field} value expected
     * @param code the {@code errors[].code} value expected, or {@code null} to accept any code
     */
    protected static void assertFieldError(Response response, int status, String field, String code) {
        assertEquals(status, response.status(), () -> "unexpected status, body " + response.body());
        for (JsonNode error : response.body().path("errors")) {
            boolean codeMatches = code == null || code.equals(error.path("code").asString());
            if (field.equals(error.path("field").asString()) && codeMatches) {
                return;
            }
        }
        fail("no error for field " + field + (code == null ? "" : " with code " + code) + " in " + response.body());
    }

    /**
     * Asserts that a pair of statuses is one of the allowed pairs.
     *
     * @param allowed allowed (first, second) pairs
     * @param first status of the first writer
     * @param second status of the second writer
     */
    protected static void assertOneOf(List<List<Integer>> allowed, int first, int second) {
        assertTrue(allowed.contains(List.of(first, second)),
                () -> "statuses (" + first + ", " + second + ") not in " + allowed);
    }

    /** Reads one text column of the first row of a query. Cast non-text columns in the SQL. */
    protected String text(String sql) {
        return Mono.from(connectionFactory.create())
                .flatMap(connection -> Mono.from(connection.createStatement(sql).execute())
                        .flatMap(result -> Mono.from(result.map((row, metadata) -> row.get(0, String.class))))
                        .flatMap(value -> Mono.from(connection.close()).thenReturn(value)))
                .block();
    }

    /**
     * Checks the invariants that every concurrent outcome must keep: no row refers to a missing workspace, and no
     * workspace's view holds one stored name on two flags.
     */
    protected void assertInvariants() {
        assertEquals(0L, scalar("SELECT count(*) FROM feature_flag_shares s WHERE NOT EXISTS"
                + " (SELECT 1 FROM workspaces w WHERE w.id = s.workspace_id)"), "share refers to a missing workspace");
        assertEquals(0L, scalar("SELECT count(*) FROM feature_flags f WHERE NOT EXISTS"
                + " (SELECT 1 FROM workspaces w WHERE w.id = f.workspace_id)"), "flag refers to a missing workspace");
        assertEquals(0L, scalar("SELECT count(*) FROM (SELECT v.workspace_id, v.name FROM ("
                + " SELECT f.workspace_id AS workspace_id, f.name AS name FROM feature_flags f"
                + " UNION ALL"
                + " SELECT s.workspace_id, f.name FROM feature_flag_shares s"
                + " JOIN feature_flags f ON f.id = s.feature_flag_id"
                + ") v GROUP BY v.workspace_id, v.name HAVING count(*) > 1) dup"),
                "a workspace sees one stored name on two flags");
    }
}
