package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import io.featurix.AbstractApiIT.Response;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;

/**
 * Checks the seeded system: the Standard Release workflow, the Global workspace and the seeded environments as the
 * API reports them on a freshly migrated database.
 *
 * <p>This class owns its own container and never truncates it. Mutating a seeded row here is a defect: every test
 * leaves the seed as it found it, and {@link #removeClientWorkflows()} deletes only the workflows a test created.
 * The other integration classes truncate their database, so they cannot share this container.
 */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SeededSystemIT {

    private static final String WORKFLOWS = "/api/v1/workflows";
    private static final String WORKSPACES = "/api/v1/workspaces";
    private static final String GLOBAL_ID = "01a2b0c4-5b00-7001-9c42-2b6e8d14f0a7";
    private static final String ENVIRONMENTS = "/api/v1/environments";
    private static final String STANDARD_RELEASE_ID = "01a2b0c4-5b00-7fd4-b857-804c0e29542d";
    private static final String DEV = "01a2afa5-ac00-7000-9573-f3341b7b3b4e";
    private static final String TEST = "01a2afa5-ac00-7001-a92d-4138eb8e064e";
    private static final String STAGE = "01a2afa5-ac00-7002-b05d-01cc00614e28";
    private static final String PRODUCTION = "01a2afa5-ac00-7003-84c3-8b15867ab5b4";

    private static final PostgreSQLContainer POSTGRES = PostgresSupport.start();

    private WebTestClient client;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        PostgresSupport.register(registry, POSTGRES);
        MockOAuth2Support.register(registry);
    }

    @BeforeEach
    void bindClient(@Value("${local.server.port}") int port) {
        client = WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + port)
                .defaultHeader("Authorization", "Bearer " + MockOAuth2Support.tokens().admin())
                .responseTimeout(Duration.ofSeconds(20))
                .build();
    }

    @AfterEach
    void removeClientWorkflows() {
        for (JsonNode workflow : get(WORKFLOWS).body()) {
            if (!STANDARD_RELEASE_ID.equals(workflow.path("id").asString())) {
                delete(WORKFLOWS + "/" + workflow.path("id").asString());
            }
        }
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    void freshSystemHasOnlyStandardReleaseWithFourOrderedSteps() {
        Response list = get(WORKFLOWS);

        assertEquals(200, list.status());
        assertEquals(1, list.body().size());
        JsonNode standardRelease = list.body().get(0);
        assertEquals(STANDARD_RELEASE_ID, standardRelease.path("id").asString());
        assertEquals("Standard Release", standardRelease.path("name").asString());
        assertEquals(List.of("Dev", "Test", "Stage", "Production"), stepNames(standardRelease));
    }

    @Test
    void standardReleaseStepsReferenceTheSeededEnvironmentsById() {
        JsonNode standardRelease = get(WORKFLOWS + "/" + STANDARD_RELEASE_ID).body();

        List<String> ids = new ArrayList<>();
        for (JsonNode step : standardRelease.path("steps")) {
            ids.add(step.path("environmentId").asString());
        }
        assertEquals(List.of(DEV, TEST, STAGE, PRODUCTION), ids);
        for (String id : ids) {
            assertEquals(200, get(ENVIRONMENTS + "/" + id).status());
        }
    }

    @Test
    void workflowNamedStandardReleaseInOtherCaseReturns409() {
        Response duplicate = post(WORKFLOWS, workflowBody("standard release", "Another route", DEV, TEST));

        AbstractApiIT.assertProblem(duplicate, 409, WORKFLOWS);
        assertEquals(1, get(WORKFLOWS).body().size());
    }

    @Test
    void seededEnvironmentIsInUseByStandardRelease() {
        Response refused = delete(ENVIRONMENTS + "/" + DEV);

        AbstractApiIT.assertProblem(refused, 409, ENVIRONMENTS + "/" + DEV);
        assertEquals("The environment is used by these workflows: Standard Release.", refused.text("detail"));
        assertEquals(200, get(ENVIRONMENTS + "/" + DEV).status());
    }

    @Test
    void workflowsAreListedByNameAlongsideStandardRelease() {
        post(WORKFLOWS, workflowBody("beta path", "Second", DEV, TEST));
        post(WORKFLOWS, workflowBody("Alpha path", "First", DEV, TEST));

        List<String> names = new ArrayList<>();
        for (JsonNode workflow : get(WORKFLOWS).body()) {
            names.add(workflow.path("name").asString());
        }
        assertEquals(List.of("Alpha path", "beta path", "Standard Release"), names);
    }

    @Test
    void freshSystemWorkflowListIsOnlyStandardRelease() {
        JsonNode list = get(WORKFLOWS).body();

        assertEquals(1, list.size());
        assertEquals("Standard Release", list.get(0).path("name").asString());
    }

    @Test
    void deletingEveryClientWorkflowLeavesStandardRelease() {
        String created = post(WORKFLOWS, workflowBody("Temp route", "Temporary", DEV, TEST)).id();
        assertEquals(204, delete(WORKFLOWS + "/" + created).status());

        JsonNode list = get(WORKFLOWS).body();

        assertEquals(1, list.size());
        assertEquals(STANDARD_RELEASE_ID, list.get(0).path("id").asString());
    }

    @Test
    void freshSystemListsOneWorkspaceGlobalWithStandardRelease() {
        JsonNode list = get(WORKSPACES).body();

        assertEquals(1, list.size());
        assertEquals(GLOBAL_ID, list.get(0).path("id").asString());
        assertEquals("Global", list.get(0).path("name").asString());
        assertEquals("Standard Release", list.get(0).path("defaultWorkflow").path("name").asString());
    }

    @Test
    void freshSystemGlobalHasEtagOneAndStableId() {
        Response global = get(WORKSPACES + "/" + GLOBAL_ID);

        assertEquals(200, global.status());
        assertEquals("\"1\"", global.etag());
        assertEquals(GLOBAL_ID, global.id());
    }

    @Test
    void freshSystemListIsASingleGlobalElement() {
        JsonNode list = get(WORKSPACES).body();

        assertEquals(1, list.size());
        assertEquals("Global", list.get(0).path("name").asString());
    }

    @Test
    void createGlobalReturns409AndLeavesOneGlobal() {
        Response refused = post(WORKSPACES, "{\"name\":\"Global\",\"description\":\"Second\","
                + "\"defaultWorkflowId\":\"" + STANDARD_RELEASE_ID + "\"}");

        AbstractApiIT.assertProblem(refused, 409, WORKSPACES);
        JsonNode list = get(WORKSPACES).body();
        assertEquals(1, list.size());
        assertEquals(GLOBAL_ID, list.get(0).path("id").asString());
    }

    @Test
    void workspacesAreListedByNameIgnoringCase() {
        String beta = post(WORKSPACES, "{\"name\":\"beta team\",\"description\":\"Second\","
                + "\"defaultWorkflowId\":\"" + STANDARD_RELEASE_ID + "\"}").id();
        String alpha = post(WORKSPACES, "{\"name\":\"Alpha team\",\"description\":\"First\","
                + "\"defaultWorkflowId\":\"" + STANDARD_RELEASE_ID + "\"}").id();
        try {
            List<String> names = new ArrayList<>();
            for (JsonNode workspace : get(WORKSPACES).body()) {
                names.add(workspace.path("name").asString());
            }
            assertEquals(List.of("Alpha team", "beta team", "Global"), names);
        } finally {
            delete(WORKSPACES + "/" + beta);
            delete(WORKSPACES + "/" + alpha);
        }
    }

    @Test
    void standardReleaseCannotBeDeletedWhileGlobalUsesIt() {
        Response refused = delete(WORKFLOWS + "/" + STANDARD_RELEASE_ID);

        AbstractApiIT.assertProblem(refused, 409, WORKFLOWS + "/" + STANDARD_RELEASE_ID);
        assertEquals("The workflow is the default workflow of these workspaces: Global.",
                refused.body().path("detail").asString());
        assertEquals(200, get(WORKFLOWS + "/" + STANDARD_RELEASE_ID).status());
    }

    @Test
    void deleteOfGlobalReturns409AndGlobalRemains() {
        Response refused = delete(WORKSPACES + "/" + GLOBAL_ID);

        AbstractApiIT.assertProblem(refused, 409, WORKSPACES + "/" + GLOBAL_ID);
        assertEquals("Global workspace undeletable", refused.body().path("title").asString());
        assertEquals(GLOBAL_ID, get(WORKSPACES + "/" + GLOBAL_ID).id());
    }

    private static List<String> stepNames(JsonNode workflow) {
        List<String> names = new ArrayList<>();
        for (JsonNode step : workflow.path("steps")) {
            names.add(step.path("name").asString());
        }
        return names;
    }

    private static String workflowBody(String name, String description, String... environmentIds) {
        StringBuilder ids = new StringBuilder();
        for (String id : environmentIds) {
            ids.append(ids.isEmpty() ? "" : ",").append('"').append(id).append('"');
        }
        return "{\"name\":\"" + name + "\",\"description\":\"" + description + "\",\"environmentIds\":[" + ids + "]}";
    }

    private Response get(String path) {
        return AbstractApiIT.read(client.get().uri(path).exchange());
    }

    private Response post(String path, String body) {
        return AbstractApiIT.read(client.post().uri(path).contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body).exchange());
    }

    private Response delete(String path) {
        return AbstractApiIT.read(client.delete().uri(path).exchange());
    }
}
