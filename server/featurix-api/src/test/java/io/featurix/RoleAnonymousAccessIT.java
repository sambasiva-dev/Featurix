package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Role endpoints, and the environment delete that cascades role grants, answer 401 without a token. Each test calls
 * with no {@code Authorization} header at all; the fixtures use the harness's admin client.
 */
class RoleAnonymousAccessIT extends AbstractSecurityIT {

    @Test
    @DisplayName("I-73 roles: read without a token is rejected")
    void listWithoutCredentialsReturns401() {
        assertUnauthorizedNoToken(getAs(null, ROLES), ROLES);
    }

    @Test
    @DisplayName("I-74 roles: write without a token is rejected and stores nothing")
    void createWithoutCredentialsReturns401() {
        long before = roleCount();

        Reply created = postAs(null, ROLES, roleBody("Auditor", "Reads everything"));

        assertUnauthorizedNoToken(created, ROLES);
        assertEquals(before, roleCount());
        assertEquals(0, scalar("SELECT count(*) FROM roles WHERE name = 'Auditor'"));
    }

    @Test
    @DisplayName("I-76 roles: deleting an environment without a token is rejected")
    void deleteEnvironmentWithoutCredentialsReturns401() {
        String id = createEnvironment("Scratch");

        Reply deleted = deleteAs(null, PATH + "/" + id);

        assertUnauthorizedNoToken(deleted, PATH + "/" + id);
        assertEquals(200, get(PATH + "/" + id).status());
    }

    @Test
    @DisplayName("I-75 roles: a stored role does not make a non-admin token an administrator")
    void roleWithoutManageFlagCannotDeleteAnEnvironmentWithANonAdminToken() {
        Map<String, String> environments = fourEnvironments();
        Response reader = createRole("Reader", "Only default views");
        assertEquals(16, reader.body().path("grants").size());

        Reply deleted = deleteAs(tokens.reader(), PATH + "/" + environments.get("Dev"));

        assertForbidden(deleted, PATH + "/" + environments.get("Dev"));
        assertEquals(200, get(PATH + "/" + environments.get("Dev")).status());
        assertEquals(16, getRole(reader.id()).body().path("grants").size());
    }
}
