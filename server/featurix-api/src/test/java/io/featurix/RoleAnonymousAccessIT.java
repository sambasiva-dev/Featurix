package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * Role endpoints, and the environment delete that cascades role grants, answer without credentials. Authentication
 * is not implemented yet, so this pins the current open access; it will fail, deliberately, once authentication is
 * added. No request here sends an {@code Authorization} header.
 */
class RoleAnonymousAccessIT extends AbstractRoleIT {

    @Test
    void listWithoutCredentialsReturns200() {
        Response list = listRoles();

        assertEquals(200, list.status());
        assertEquals("[]", list.body().toString());
    }

    @Test
    void createWithoutCredentialsReturns201() {
        Response created = createRole("Auditor", "Reads everything");

        assertEquals(201, created.status());
        assertEquals("Auditor", created.text("name"));
    }

    @Test
    void roleWithoutManageFlagCanDeleteAnUnusedEnvironmentAnonymously() {
        Map<String, String> environments = fourEnvironments();
        Response reader = createRole("Reader", "Only default views");
        assertEquals(16, reader.body().path("grants").size());

        Response deleted = delete(environments.get("Dev"));

        assertEquals(204, deleted.status());
        Response after = getRole(reader.id());
        assertEquals(200, after.status());
        assertEquals(12, after.body().path("grants").size());
        assertEquals(0, scalar("SELECT count(*) FROM role_grants WHERE environment_id = '"
                + environments.get("Dev") + "'"));
    }
}
