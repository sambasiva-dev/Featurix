package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Administration writes (roles, users, assignments, environments, workflows) are for administrators only. */
@Tag("integration")
class AdministrationWriteAuthorizationIT extends AbstractAccessIT {

    private String devId() {
        return environments().get("Dev");
    }

    @Test
    @DisplayName("UAC-AUT-01 bootstrap administers every kind of resource [WST-AUT-08]")
    void bootstrapAdministersEverything() {
        Map<String, String> envs = environments();

        assertEquals(201, postAs(bootstrap(), ROLES, VALID_ROLE_BODY).status());
        assertEquals(201, postAs(bootstrap(), "/api/v1/environments", "{\"name\":\"Fresh\"}").status());
        assertEquals(201, postAs(bootstrap(), USERS, userBody("u-1")).status());
        Reply workflow = postAs(bootstrap(), WORKFLOWS, workflowBody("Main path", "Main", envs.get("Dev"), envs.get("Test")));
        assertEquals(201, workflow.status(), workflow.text());
    }

    @Test
    @DisplayName("UAC-AUT-02 a stored administrator administers, on any environment [WST-AUT-09]")
    void storedAdministratorAdministers() {
        String token = storedAdmin("a-1", environments().get("Test"));

        assertEquals(201, postAs(token, ROLES, VALID_ROLE_BODY).status());
        assertEquals(201, postAs(token, "/api/v1/environments", "{\"name\":\"Fresh\"}").status());
        assertEquals(201, postAs(token, USERS, userBody("u-2")).status());
    }

    @Test
    @DisplayName("UAC-AUT-03 everyone else is forbidden on every administration write and nothing is stored")
    void everyoneElseIsForbidden() {
        Map<String, String> envs = environments();
        String developer = holder("dev-1", "Developer", envs.get("Dev"), "Manage-Flag", "Edit-Flag",
                "Manage-Workspace");
        String bare = bare("bare-1");
        String target = registerUser("target").id();
        String role = createRole("Other", "Fixture").id();
        long roles = roleCount();
        long environments = environmentCount();
        long users = userCount();
        long workflows = scalar("SELECT count(*) FROM workflows");
        long assignments = scalar("SELECT count(*) FROM user_role_assignments");

        for (String token : List.of(developer, bare, nouser(), cc(), tokens.reader())) {
            assertForbidden(postAs(token, ROLES, VALID_ROLE_BODY), ROLES);
            assertForbidden(putAs(token, ROLES + "/" + role, VALID_ROLE_BODY), ROLES + "/" + role);
            assertForbidden(deleteAs(token, ROLES + "/" + role), ROLES + "/" + role);
            assertForbidden(postAs(token, "/api/v1/environments", "{\"name\":\"Nope\"}"), "/api/v1/environments");
            assertForbidden(deleteAs(token, "/api/v1/environments/" + envs.get("Production")),
                    "/api/v1/environments/" + envs.get("Production"));
            assertForbidden(postAs(token, WORKFLOWS, workflowBody("Other path", "d", envs.get("Dev"))), WORKFLOWS);
            assertForbidden(postAs(token, USERS, userBody("u-x")), USERS);
            String assignment = assignmentPath(target, role, envs.get("Dev"));
            assertForbidden(send(org.springframework.http.HttpMethod.PUT, assignment, bearer(token), null),
                    assignment);
            assertForbidden(deleteAs(token, USERS + "/" + target), USERS + "/" + target);
        }

        assertEquals(roles, roleCount());
        assertEquals(environments, environmentCount());
        assertEquals(users, userCount());
        assertEquals(workflows, scalar("SELECT count(*) FROM workflows"));
        assertEquals(assignments, scalar("SELECT count(*) FROM user_role_assignments"));
    }

    @Test
    @DisplayName("UAC-AUT-05 no token is 401 on an administration write [WST-AUT-12]")
    void noTokenIs401() {
        assertUnauthorizedNoToken(postAs(null, USERS, userBody("u-1")), USERS);
        assertUnauthorizedNoToken(postAs(null, "/api/v1/environments", "{\"name\":\"x\"}"), "/api/v1/environments");
    }

    @Test
    @DisplayName("UAC-AUT-07 (replaced by WST-AUT-01) workspace writes now need an administrator or Manage-Workspace [WST-AUT-07] [WST-AUT-14]")
    void workspaceWritesNowNeedAGrant() {
        String body = workspaceBodyWithWorkflow();

        assertForbidden(postAs(cc(), "/api/v1/workspaces", body), "/api/v1/workspaces");
        Reply created = postAs(bootstrap(), "/api/v1/workspaces", body);

        assertEquals(201, created.status(), created.text());
    }

    @Test
    @DisplayName("UAC-AUT-08 reads stay open to any valid token")
    void readsStayOpen() {
        for (String path : List.of("/api/v1/roles", "/api/v1/environments", "/api/v1/workflows",
                "/api/v1/features", "/api/v1/workspaces")) {
            assertEquals(200, getAs(cc(), path).status(), path);
            assertEquals(200, getAs(nouser(), path).status(), path);
        }
    }

    @Test
    @DisplayName("UAC-AUT-09 a denial is not an allow: a registered Admin-named custom role grants nothing")
    void aRoleNamedAdminThatIsNotTheProtectedOneGrantsNothing() {
        String lookalike = createRole("Admin2", "Not the real Admin").id();
        String user = registerUser("look-1").id();
        assign(user, lookalike, devId());

        assertForbidden(postAs(tokens.withIdentity("oid", "look-1"), ROLES, VALID_ROLE_BODY), ROLES);
        assertFalse(roleCount() == 0);
    }

    private String workspaceBodyWithWorkflow() {
        Map<String, String> envs = environments();
        String workflow = createWorkflow(workflowBody("Release path", "Main route", envs.get("Dev"),
                envs.get("Test"))).id();
        return "{\"name\":\"Payments team\",\"description\":\"d\",\"defaultWorkflowId\":\"" + workflow + "\"}";
    }
}
