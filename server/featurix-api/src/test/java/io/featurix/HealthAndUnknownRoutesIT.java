package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

/** I-42 to I-44: the one open route, and routes the application does not serve. */
class HealthAndUnknownRoutesIT extends AbstractSecurityIT {

    @Test
    @DisplayName("I-42 health answers exactly {\"status\":\"UP\"} without a token and with an invalid one")
    void i42HealthWithoutToken() {
        Reply open = getAs(null, "/actuator/health");

        assertEquals(200, open.status());
        assertEquals("{\"status\":\"UP\"}", open.text());

        Reply invalidToken = send(HttpMethod.GET, "/actuator/health", "Bearer not-a-jwt", null);
        assertEquals(200, invalidToken.status());
        assertEquals("{\"status\":\"UP\"}", invalidToken.text());
    }

    @Test
    @DisplayName("I-43 other actuator routes need a token, and nothing else is exposed to a valid one")
    void i43OtherActuatorRoutesWithoutToken() {
        assertUnauthorizedNoToken(getAs(null, "/actuator/info"), "/actuator/info");
        assertUnauthorizedNoToken(getAs(null, "/actuator/env"), "/actuator/env");
        assertUnauthorizedNoToken(postAs(null, "/actuator/health", null), "/actuator/health");

        String token = tokens.noRoles();
        assertEquals(404, getAs(token, "/actuator/info").status());
        assertEquals(404, getAs(token, "/actuator/env").status());
        int post = postAs(token, "/actuator/health", null).status();
        assertTrue(post == 405 || post == 404, "POST /actuator/health answered " + post);
    }

    @Test
    @DisplayName("I-44 the unserved OpenAPI route is 401 without a token and 404 with one")
    void i44UnservedOpenApiRouteRequiresAToken() {
        assertUnauthorizedNoToken(getAs(null, "/v3/api-docs"), "/v3/api-docs");

        assertEquals(404, getAs(tokens.noRoles(), "/v3/api-docs").status());
    }
}
