package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

/** Authentication, then authorization, then validation and lookup, on every guarded kind of resource. */
class AccessCheckOrderIT extends AbstractAccessIT {

    private static void assertNoFieldErrors(Reply reply) {
        assertFalse(reply.json().has("errors"), reply.text());
    }

    @Test
    @DisplayName("UAC-AUT-24 a missing token beats validation and not-found everywhere [WST-AUT-34]")
    void missingTokenBeatsEverything() {
        String unknownUser = USERS + "/" + randomId();
        String unknownFlag = "/api/v1/features/" + randomId();

        assertUnauthorizedNoToken(postAs(null, ROLES, INVALID_BODY), ROLES);
        assertUnauthorizedNoToken(postAs(null, "/api/v1/features", INVALID_BODY), "/api/v1/features");
        assertUnauthorizedNoToken(postAs(null, "/api/v1/environments", INVALID_BODY), "/api/v1/environments");
        assertUnauthorizedNoToken(postAs(null, WORKFLOWS, INVALID_BODY), WORKFLOWS);
        assertUnauthorizedNoToken(getAs(null, unknownUser), unknownUser);
        assertUnauthorizedNoToken(putAs(null, unknownFlag, INVALID_BODY), unknownFlag);
    }

    @Test
    @DisplayName("UAC-AUT-25 to 27 a caller without the grant gets 403 before validation and before not-found [WST-AUT-35] [WST-AUT-36] [WST-AUT-37]")
    void forbiddenBeatsValidationAndNotFound() {
        String token = nouser();
        String unknownRole = ROLES + "/" + randomId();
        String unknownUser = USERS + "/" + randomId();
        String unknownFlag = "/api/v1/features/" + randomId();
        String unknownEnvironment = "/api/v1/environments/" + randomId();
        String unknownWorkflow = WORKFLOWS + "/" + randomId();

        for (Reply reply : new Reply[] {postAs(token, ROLES, INVALID_BODY), postAs(token, "/api/v1/features", INVALID_BODY),
                postAs(token, "/api/v1/environments", INVALID_BODY), postAs(token, WORKFLOWS, INVALID_BODY),
                postAs(token, USERS, INVALID_BODY)}) {
            assertEquals(403, reply.status(), reply.text());
            assertNoFieldErrors(reply);
        }
        assertForbidden(deleteAs(token, unknownRole), unknownRole);
        assertForbidden(deleteAs(token, unknownEnvironment), unknownEnvironment);
        assertForbidden(deleteAs(token, unknownWorkflow), unknownWorkflow);
        assertForbidden(getAs(token, unknownUser), unknownUser);
        assertForbidden(putAs(token, unknownFlag, INVALID_BODY), unknownFlag);
    }

    @Test
    @DisplayName("UAC-AUT-28 and 29 an administrator reaches validation and lookup [WST-AUT-40] [WST-AUT-41]")
    void administratorReachesValidationAndLookup() {
        String unknownRole = ROLES + "/" + randomId();
        String unknownUser = USERS + "/" + randomId();
        String unknownFlag = "/api/v1/features/" + randomId();

        assertEquals(400, postAs(bootstrap(), ROLES, INVALID_BODY).status());
        assertEquals(400, postAs(bootstrap(), "/api/v1/features", INVALID_BODY).status());
        assertEquals(400, postAs(bootstrap(), "/api/v1/environments", INVALID_BODY).status());
        assertEquals(400, postAs(bootstrap(), USERS, INVALID_BODY).status());
        assertEquals(404, deleteAs(bootstrap(), unknownRole).status());
        assertEquals(404, getAs(bootstrap(), unknownUser).status());
        assertEquals(404, putAs(bootstrap(), unknownFlag, validFlagBody()).status());
        assertEquals(404, send(HttpMethod.DELETE, "/api/v1/environments/" + randomId(), bearer(bootstrap()), null)
                .status());
    }

    private String validFlagBody() {
        return "{\"name\":\"payments-api\",\"description\":\"Toggle\",\"workspaceId\":\"" + randomId()
                + "\",\"environmentId\":\"" + randomId() + "\",\"type\":\"BOOLEAN\",\"value\":{\"enabled\":true}}";
    }
}
