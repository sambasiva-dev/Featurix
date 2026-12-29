package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

/** I-34 to I-38: the shape of the 401 and 403 problem responses. */
class ProblemResponseIT extends AbstractSecurityIT {

    @Test
    @DisplayName("I-34 401 response shape for a missing token")
    void i34UnauthorizedShapeForAMissingToken() {
        Reply reply = getAs(null, "/api/v1/workspaces");

        assertUnauthorizedNoToken(reply, "/api/v1/workspaces");
    }

    @Test
    @DisplayName("I-35 every rejection cause returns the same status, type and detail")
    void i35EveryRejectionCauseReturnsTheSameProblem() {
        Map<String, Supplier<String>> causes = new LinkedHashMap<>();
        causes.put("expired", () -> tokens.expired(120));
        causes.put("not yet valid", () -> tokens.notBefore(120));
        causes.put("wrong audience", tokens::wrongAudience);
        causes.put("wrong tenant", tokens::wrongTenant);
        causes.put("wrong issuer", tokens::wrongIssuer);
        causes.put("tampered", () -> TestTokens.tampered(tokens.noRoles()));
        assertEquals(6, causes.size());

        Set<String> types = new java.util.HashSet<>();
        Set<String> details = new java.util.HashSet<>();
        for (Map.Entry<String, Supplier<String>> cause : causes.entrySet()) {
            Reply reply = getAs(cause.getValue().get(), PATH);

            assertUnauthorizedInvalidToken(reply, PATH);
            types.add(reply.json().path("type").asString());
            details.add(reply.json().path("detail").asString());
        }
        assertEquals(1, types.size(), types.toString());
        assertEquals(1, details.size(), details.toString());
    }

    @Test
    @DisplayName("I-36 the response does not echo the token")
    void i36ResponseDoesNotEchoTheToken() {
        Reply reply = send(HttpMethod.GET, PATH, "Bearer abc.def.ghi", null);

        assertUnauthorized(reply, PATH);
        assertFalse(reply.text().contains("abc.def.ghi"));
        reply.headers().forEach((name, values) -> values.forEach(
                value -> assertFalse(value.contains("abc.def.ghi"), "header " + name + " echoes the token")));
    }

    @Test
    @DisplayName("I-37 403 response shape")
    void i37ForbiddenShape() {
        Response role = adminRole("Protected");
        String path = ROLES + "/" + role.id();

        assertForbidden(deleteAs(tokens.reader(), path), path);
    }

    @Test
    @DisplayName("I-38 403 carries no bearer challenge")
    void i38ForbiddenCarriesNoChallenge() {
        Reply reply = postAs(tokens.reader(), ROLES, VALID_ROLE_BODY);

        assertEquals(403, reply.status());
        assertFalse(reply.headers().containsHeader("WWW-Authenticate"));
    }
}
