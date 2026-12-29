package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.StreamSupport;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Role endpoints with tokens: an admin writes, a token without {@code featurix-admin} is forbidden. I-70 (read lists
 * the seeded Admin role) lives in {@link SeededTokenAccessIT}.
 */
class RoleTokenAccessIT extends AbstractSecurityIT {

    @Test
    @DisplayName("I-71 roles: admin write succeeds")
    void adminWriteReturns201() {
        Reply created = postAs(tokens.admin(), ROLES, roleBody("Auditor", "Reads everything"));

        assertEquals(201, created.status(), created.text());
        assertEquals("Auditor", created.json().path("name").asString());
        assertTrue(StreamSupport.stream(getAs(tokens.noRoles(), ROLES).json().spliterator(), false)
                .anyMatch(role -> "Auditor".equals(role.path("name").asString())));
    }

    @Test
    @DisplayName("I-72 roles: non-admin write is forbidden and stores nothing")
    void nonAdminWriteReturns403() {
        long before = roleCount();

        Reply denied = postAs(tokens.noRoles(), ROLES, roleBody("Auditor", "Reads everything"));

        assertForbidden(denied, ROLES);
        assertEquals(before, roleCount());
    }
}
