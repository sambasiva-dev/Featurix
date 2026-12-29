package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * An environment delete that is refused leaves every role grant in place: the cascade is part of the delete
 * statement, so an aborted statement (in use) or a delete that matches no row (stale tag) never fires it.
 */
class EnvironmentGrantCascadeIT extends AbstractRoleIT {

    @Test
    void deleteOfEnvironmentInUseReturns409AndKeepsEveryGrant() {
        String dev = createEnvironment("Dev");
        String stage = createEnvironment("Stage");
        assertEquals(201, createWorkflow(workflowBody("Release path", "Route", dev, stage)).status());
        String first = createRole("Auditor", "Reads everything").id();
        String second = createRole("Reviewer", "Reviews flags").id();
        addGrant(first, "Edit-Flag", stage);
        Response firstBefore = getRole(first);
        Response secondBefore = getRole(second);
        long grants = scalar("SELECT count(*) FROM role_grants WHERE environment_id = '" + stage + "'");
        assertEquals(9, grants);

        Response refused = delete(stage);

        assertProblem(refused, 409, PATH + "/" + stage);
        assertTrue(refused.text("detail").contains("Release path"), refused.text("detail"));
        assertEquals(firstBefore.body(), getRole(first).body());
        assertEquals(firstBefore.etag(), getRole(first).etag());
        assertEquals(secondBefore.body(), getRole(second).body());
        assertEquals(secondBefore.etag(), getRole(second).etag());
        assertEquals(grants, scalar("SELECT count(*) FROM role_grants WHERE environment_id = '" + stage + "'"));
    }

    @Test
    void deleteWithStaleIfMatchReturns412AndKeepsEveryGrant() {
        Map<String, String> environments = fourEnvironments();
        String dev = environments.get("Dev");
        assertEquals("\"2\"", put(dev, "{\"name\":\"Dev\",\"description\":\"Second\"}").etag());
        String first = createRole("Auditor", "Reads everything").id();
        String second = createRole("Reviewer", "Reviews flags").id();
        Response firstBefore = getRole(first);
        Response secondBefore = getRole(second);
        long grants = scalar("SELECT count(*) FROM role_grants WHERE environment_id = '" + dev + "'");
        assertEquals(8, grants);

        Response refused = delete(dev, "\"1\"");

        assertProblem(refused, 412, PATH + "/" + dev);
        Response environment = get(PATH + "/" + dev);
        assertEquals(200, environment.status());
        assertEquals("\"2\"", environment.etag());
        assertEquals(grants, scalar("SELECT count(*) FROM role_grants WHERE environment_id = '" + dev + "'"));
        assertEquals(firstBefore.body(), getRole(first).body());
        assertEquals(secondBefore.body(), getRole(second).body());
        assertEquals(List.of("\"1\"", "\"1\""), List.of(getRole(first).etag(), getRole(second).etag()));
    }
}
