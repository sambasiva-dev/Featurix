package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/** I-45 and I-46: the roles claim name is a setting; the default {@code roles} claim stops counting when it changes. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "featurix.security.roles-claim=groups")
class CustomRolesClaimIT extends AbstractSecurityIT {

    @Test
    @DisplayName("I-45 custom roles claim name is honored")
    void i45CustomRolesClaimNameIsHonored() {
        Reply created = postAs(tokens.withRolesClaim("groups", "featurix-admin"), ROLES, VALID_ROLE_BODY);

        assertEquals(201, created.status(), created.text());
    }

    @Test
    @DisplayName("I-46 default roles claim is ignored when another is configured")
    void i46DefaultRolesClaimIsIgnoredWhenAnotherIsConfigured() {
        long before = roleCount();

        Reply denied = postAs(tokens.admin(), ROLES, VALID_ROLE_BODY);

        assertForbidden(denied, ROLES);
        assertEquals(before, roleCount());
    }
}
