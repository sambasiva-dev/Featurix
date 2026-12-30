package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/** The bootstrap role value is a setting: the configured value works and the default value no longer does. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "featurix.security.bootstrap-role=platform-owner")
class CustomBootstrapRoleIT extends AbstractAccessIT {

    @Test
    @DisplayName("UAC-AUT-10 the configured bootstrap role administers")
    void configuredValueAdministers() {
        assertEquals(201, postAs(tokens.withRoles("platform-owner"), ROLES, VALID_ROLE_BODY).status());
    }

    @Test
    @DisplayName("UAC-AUT-11 the default value is not bootstrap when another is configured")
    void defaultValueIsNotBootstrap() {
        long before = roleCount();

        assertForbidden(postAs(tokens.admin(), ROLES, VALID_ROLE_BODY), ROLES);
        assertEquals(before, roleCount());
    }
}
