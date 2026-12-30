package io.featurix.team;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.StreamSupport;

import io.featurix.config.WebJsonConfiguration;
import io.featurix.core.team.AdminNotAssignableToTeamException;
import io.featurix.core.team.TeamAssignment;
import io.featurix.core.team.WorkspaceTeam;
import io.featurix.core.workspace.WorkspaceNotFoundException;
import io.featurix.exception.ApiExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Contract of the team routes over the real controller and exception handler, with the service mocked. */
class WorkspaceTeamControllerContractTest {

    private static final UUID W = UUID.randomUUID();
    private static final UUID U = UUID.randomUUID();
    private static final UUID R = UUID.randomUUID();
    private static final UUID E = UUID.randomUUID();
    private static final String ASSIGNMENT = "/api/v1/workspaces/" + W + "/team/assignments/" + U + "/" + R
            + "/environments/" + E;

    private final WorkspaceTeamService service = mock(WorkspaceTeamService.class);
    private final JsonMapper jsonMapper = WebJsonConfiguration.createJsonMapper();
    private WebTestClient client;

    @BeforeEach
    void setUp() {
        client = WebTestClient.bindToController(new WorkspaceTeamController(service, new TeamMapper()))
                .controllerAdvice(new ApiExceptionHandler())
                .httpMessageCodecs(configurer -> WebJsonConfiguration.configureCodecs(configurer, jsonMapper))
                .build();
    }

    private JsonNode body(WebTestClient.ResponseSpec spec) {
        return jsonMapper.readTree(spec.expectBody().returnResult().getResponseBody());
    }

    @Test
    @DisplayName("WST-D-24 the team body is exactly workspaceId and assignments, with no ETag")
    void teamBodyShape() {
        when(service.get(W)).thenReturn(Mono.just(new WorkspaceTeam(W,
                List.of(new TeamAssignment(U, "dev-1", R, "Developer", E, "Dev")))));

        WebTestClient.ResponseSpec spec = client.get().uri("/api/v1/workspaces/" + W + "/team").exchange()
                .expectStatus().isOk();
        JsonNode json = body(spec);

        assertEquals(Set.of("workspaceId", "assignments"),
                Set.copyOf(StreamSupport.stream(json.propertyNames().spliterator(), false).toList()));
        JsonNode element = json.path("assignments").get(0);
        assertEquals(Set.of("user", "role", "environment"),
                Set.copyOf(StreamSupport.stream(element.propertyNames().spliterator(), false).toList()));
        assertEquals(Set.of("id", "identity"),
                Set.copyOf(StreamSupport.stream(element.path("user").propertyNames().spliterator(), false).toList()));
        assertEquals("dev-1", element.path("user").path("identity").asString());
        assertEquals("Developer", element.path("role").path("name").asString());
        assertEquals("Dev", element.path("environment").path("name").asString());
    }

    @Test
    @DisplayName("WST-D-24 no ETag on read or write responses")
    void noEtag() {
        when(service.get(W)).thenReturn(Mono.just(new WorkspaceTeam(W, List.of())));
        when(service.add(W, U, R, E)).thenReturn(Mono.just(new WorkspaceTeam(W, List.of())));
        when(service.remove(W, U, R, E)).thenReturn(Mono.just(new WorkspaceTeam(W, List.of())));

        for (var spec : List.of(client.get().uri("/api/v1/workspaces/" + W + "/team").exchange(),
                client.put().uri(ASSIGNMENT).exchange(), client.delete().uri(ASSIGNMENT).exchange())) {
            spec.expectStatus().isOk().expectHeader().doesNotExist("ETag");
        }
    }

    @Test
    @DisplayName("WST-D-24 a non-UUID path is 400 and the service is never called")
    void malformedPathIsBadRequest() {
        client.get().uri("/api/v1/workspaces/not-a-uuid/team").exchange().expectStatus().isBadRequest();
        client.put().uri("/api/v1/workspaces/" + W + "/team/assignments/not-a-uuid/" + R + "/environments/" + E)
                .exchange().expectStatus().isBadRequest();

        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("WST-D-24 unknown workspace is a 404 problem, Admin through a team a 409 problem [WST-D-22]")
    void errorsAreProblems() {
        when(service.get(W)).thenReturn(Mono.error(new WorkspaceNotFoundException(W)));
        when(service.add(any(), any(), any(), any())).thenReturn(Mono.error(new AdminNotAssignableToTeamException()));

        client.get().uri("/api/v1/workspaces/" + W + "/team").exchange().expectStatus().isNotFound()
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody().jsonPath("$.instance").isEqualTo("/api/v1/workspaces/" + W + "/team");
        JsonNode conflict = body(client.put().uri(ASSIGNMENT).exchange().expectStatus().isEqualTo(409));
        assertEquals(409, conflict.path("status").asInt());
        assertEquals(ASSIGNMENT, conflict.path("instance").asString());
        assertNull(conflict.get("stackTrace"));
        assertEquals(false, conflict.path("detail").asString().contains("io.featurix"));
    }

    @Test
    @DisplayName("WST-TEM-09 POST and PUT on /team have no handler: 405")
    void noCreateOrReplace() {
        client.post().uri("/api/v1/workspaces/" + W + "/team").contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{}").exchange().expectStatus().isEqualTo(405);
        client.put().uri("/api/v1/workspaces/" + W + "/team").contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{}").exchange().expectStatus().isEqualTo(405);
    }
}
