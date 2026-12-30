package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/** The identity claim is a setting: the configured claim identifies the user and the default one is not read. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "featurix.security.identity-claim=preferred_username")
class PreferredUsernameIdentityIT extends AbstractAccessIT {

    @Test
    @DisplayName("UAC-USR-21 the configured claim identifies the user")
    void configuredClaimIdentifiesTheUser() {
        registerUser("alice@example.com");
        String admin = insertAdminRole();
        String user = scalarText("SELECT id::text FROM users WHERE identity = 'alice@example.com'");
        assign(user, admin, environments().get("Dev"));

        Reply created = postAs(tokens.withIdentity("preferred_username", "alice@example.com"), ROLES,
                VALID_ROLE_BODY);

        assertEquals(201, created.status(), created.text());
    }

    @Test
    @DisplayName("UAC-USR-25 the default claim is not read when another is configured")
    void defaultClaimIsNotRead() {
        registerUser("alice@example.com");
        String admin = insertAdminRole();
        String user = scalarText("SELECT id::text FROM users WHERE identity = 'alice@example.com'");
        assign(user, admin, environments().get("Dev"));

        assertForbidden(postAs(tokens.withIdentity("oid", "alice@example.com"), ROLES, VALID_ROLE_BODY), ROLES);
    }

    private String scalarText(String sql) {
        return text(sql);
    }
}
