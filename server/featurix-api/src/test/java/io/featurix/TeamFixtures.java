package io.featurix;

import java.util.Map;

import org.junit.jupiter.api.Assertions;
import org.springframework.http.MediaType;

/**
 * Fixtures for team tests: two workspaces, {@code P} (Payments team) and {@code S} (Search team), the four
 * environments, and helpers that give a user a team assignment and return its token. Everything goes through the API
 * with the bootstrap token.
 */
abstract class TeamFixtures extends AbstractAccessIT {

    protected static final String WORKSPACES = "/api/v1/workspaces";

    protected Map<String, String> envs;
    protected String p;
    protected String s;

    /** Creates the environments, a workflow and the two workspaces. Call from {@code @BeforeEach}. */
    protected void teamWorld() {
        envs = environments();
        String workflow = createWorkflow(workflowBody("Release path", "Main", envs.get("Dev"), envs.get("Test"))).id();
        p = workspace("Payments team", workflow);
        s = workspace("Search team", workflow);
    }

    private String workspace(String name, String workflow) {
        Response created = read(client.post().uri(WORKSPACES).contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"" + name + "\",\"description\":\"d\",\"defaultWorkflowId\":\"" + workflow
                        + "\"}").exchange());
        Assertions.assertEquals(201, created.status(), () -> "workspace fixture: " + created.body());
        return created.id();
    }

    protected static String teamPath(String workspace) {
        return WORKSPACES + "/" + workspace + "/team";
    }

    protected static String teamAssignmentPath(String workspace, String user, String role, String environment) {
        return teamPath(workspace) + "/assignments/" + user + "/" + role + "/environments/" + environment;
    }

    /** Puts one team assignment with the bootstrap token. */
    protected Reply team(String workspace, String user, String role, String environment) {
        return putAs(bootstrap(), teamAssignmentPath(workspace, user, role, environment), null);
    }

    /**
     * Registers a user, creates a role with the grants on one environment, gives the user that role through the
     * team of one workspace only, and returns its token.
     */
    protected String tm(String workspace, String identity, String roleName, String environment,
            String... responsibilities) {
        Response created = createRole(roleName, "Fixture");
        Assertions.assertEquals(201, created.status(), () -> "role fixture: " + created.body());
        for (String responsibility : responsibilities) {
            Assertions.assertEquals(200, addGrant(created.id(), responsibility, environment).status());
        }
        String user = registerUser(identity).id();
        Reply assigned = team(workspace, user, created.id(), environment);
        Assertions.assertEquals(200, assigned.status(), assigned.text());
        return tokens.withIdentity(TestTokens.IDENTITY_CLAIM, identity);
    }

    protected String userId(String identity) {
        return text("SELECT id::text FROM users WHERE identity = '" + identity + "'");
    }

    protected String roleId(String name) {
        return text("SELECT id::text FROM roles WHERE name = '" + name + "'");
    }
}
