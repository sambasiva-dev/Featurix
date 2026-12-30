package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Changes to assignments and users take effect on the very next request; nothing is cached. */
class AssignmentFreshnessIT extends AbstractAccessIT {

    private String flagBody(String workspace, String environment) {
        return "{\"name\":\"payments-api\",\"description\":\"Toggle\",\"workspaceId\":\"" + workspace
                + "\",\"environmentId\":\"" + environment + "\",\"type\":\"BOOLEAN\",\"value\":{\"enabled\":true}}";
    }

    private String workspaceIn(Map<String, String> envs) {
        String workflow = createWorkflow(workflowBody("Release path", "Main", envs.get("Dev"), envs.get("Test")))
                .id();
        return read(client.post().uri("/api/v1/workspaces").contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"Payments team\",\"description\":\"d\",\"defaultWorkflowId\":\"" + workflow
                        + "\"}").exchange()).id();
    }

    @Test
    @DisplayName("UAC-AUT-75 the first write after the assignment returns is allowed")
    void firstWriteAfterAssignment() {
        Map<String, String> envs = environments();
        String workspace = workspaceIn(envs);
        String role = createRole("Developer", "Builds").id();
        addGrant(role, "Manage-Flag", envs.get("Dev"));
        String user = registerUser("dev-1").id();
        String token = tokens.withIdentity("oid", "dev-1");
        assertEquals(403, postAs(token, "/api/v1/features", flagBody(workspace, envs.get("Dev"))).status());

        assign(user, role, envs.get("Dev"));

        assertEquals(201, postAs(token, "/api/v1/features", flagBody(workspace, envs.get("Dev"))).status());
    }

    @Test
    @DisplayName("UAC-AUT-76 a deleted user's next write is refused")
    void deletedUserIsRefusedAtOnce() {
        Map<String, String> envs = environments();
        String workspace = workspaceIn(envs);
        String token = holder("dev-1", "Developer", envs.get("Dev"), "Manage-Flag");
        assertEquals(201, postAs(token, "/api/v1/features", flagBody(workspace, envs.get("Dev"))).status());
        String user = text("SELECT id::text FROM users WHERE identity = 'dev-1'");

        assertEquals(204, deleteUser(user).status());

        Reply refused = postAs(token, "/api/v1/features", flagBody(workspace, envs.get("Dev")).replace("payments-api",
                "second-flag"));
        assertEquals(403, refused.status());
    }

    @Test
    @DisplayName("a grant removed from the role takes effect on the next request")
    void removedGrantTakesEffectAtOnce() {
        Map<String, String> envs = environments();
        String workspace = workspaceIn(envs);
        String token = holder("dev-1", "Developer", envs.get("Dev"), "Manage-Flag");
        String role = text("SELECT id::text FROM roles WHERE name = 'Developer'");
        assertEquals(201, postAs(token, "/api/v1/features", flagBody(workspace, envs.get("Dev"))).status());

        assertEquals(200, removeGrant(role, "Manage-Flag", envs.get("Dev")).status());

        assertEquals(403, postAs(token, "/api/v1/features", flagBody(workspace, envs.get("Dev")).replace(
                "payments-api", "second-flag")).status());
    }
}
