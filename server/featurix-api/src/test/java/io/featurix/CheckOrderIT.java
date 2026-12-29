package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** I-39 to I-41: authentication, then authorization, then validation and lookup. */
class CheckOrderIT extends AbstractSecurityIT {

    private static void assertNoFieldErrors(Reply reply) {
        assertFalse(reply.json().has("errors"), reply.text());
    }

    @Test
    @DisplayName("I-39 a missing token beats validation and not-found")
    void i39MissingTokenBeatsValidationAndNotFound() {
        Reply invalid = postAs(null, ROLES, INVALID_BODY);
        String unknown = PATH + "/" + randomId();
        Reply notFound = getAs(null, unknown);

        assertUnauthorizedNoToken(invalid, ROLES);
        assertUnauthorizedNoToken(notFound, unknown);
        assertNoFieldErrors(invalid);
        assertNoFieldErrors(notFound);
    }

    @Test
    @DisplayName("I-40 a missing admin role beats validation and not-found")
    void i40MissingAdminRoleBeatsValidationAndNotFound() {
        Reply invalid = postAs(tokens.reader(), ROLES, INVALID_BODY);
        String unknown = ROLES + "/" + randomId();
        Reply notFound = deleteAs(tokens.reader(), unknown);

        assertForbidden(invalid, ROLES);
        assertForbidden(notFound, unknown);
        assertNoFieldErrors(invalid);
        assertNoFieldErrors(notFound);
    }

    @Test
    @DisplayName("I-41 an admin reaches validation and not-found")
    void i41AdminReachesValidationAndNotFound() {
        Reply invalid = postAs(tokens.admin(), ROLES, INVALID_BODY);
        String unknown = ROLES + "/" + randomId();
        Reply notFound = deleteAs(tokens.admin(), unknown);

        assertEquals(400, invalid.status(), invalid.text());
        assertTrue(invalid.json().path("errors").size() > 0, invalid.text());
        assertEquals(404, notFound.status(), notFound.text());
        assertEquals(unknown, notFound.json().path("instance").asString());
    }
}
