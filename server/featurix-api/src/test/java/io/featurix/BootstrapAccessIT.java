package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The bootstrap token acts as an administrator whatever the user registry holds. */
class BootstrapAccessIT extends AbstractAccessIT {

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
    @DisplayName("UAC-AUT-67 bootstrap writes a flag with an empty users table")
    void bootstrapWritesAFlagWithNoUsers() {
        Map<String, String> envs = environments();
        String workspace = workspaceIn(envs);
        assertEquals(0L, userCount());

        assertEquals(201, postAs(bootstrap(), "/api/v1/features", flagBody(workspace, envs.get("Dev"))).status());
    }

    @Test
    @DisplayName("UAC-AUT-68 a bootstrap token carrying a bare user's identity still writes")
    void bootstrapBeatsAStoredIdentity() {
        Map<String, String> envs = environments();
        String workspace = workspaceIn(envs);
        bare("bare-1");
        String token = tokens.spec().roles("featurix-admin").claim("oid", "bare-1").sign();

        assertEquals(201, postAs(token, "/api/v1/features", flagBody(workspace, envs.get("Dev"))).status());
    }

    @Test
    @DisplayName("UAC-AUT-69 bootstrap deletes a user while a stored administrator exists")
    void bootstrapDeletesAUser() {
        String dev = environments().get("Dev");
        storedAdmin("a-1", dev);
        String victim = registerUser("victim").id();

        assertEquals(204, deleteAs(bootstrap(), USERS + "/" + victim).status());
    }

    @Test
    @DisplayName("UAC-AUT-70 and 71 view grants are not needed for reads, whatever a role holds [WST-AUT-43]")
    void readsNeedNoGrant() {
        String dev = environments().get("Dev");
        String developer = holder("d-1", "Developer", dev, "Manage-Flag");
        for (String view : new String[] {"View-Flag", "View-Workspace", "View-Workflow", "View-Environment"}) {
            // best effort: the role may or may not hold the default view grants; the removal is idempotent
            removeGrant(roleIdOf("Developer"), view, dev);
        }

        assertEquals(200, getAs(developer, "/api/v1/features").status());
        assertEquals(200, getAs(developer, "/api/v1/workspaces").status());
        assertEquals(200, getAs(cc(), "/api/v1/environments").status());
    }

    private String roleIdOf(String name) {
        return text("SELECT id::text FROM roles WHERE name = '" + name + "'");
    }
}
