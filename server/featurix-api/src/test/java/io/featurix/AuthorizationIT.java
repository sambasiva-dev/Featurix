package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.text.ParseException;
import java.util.List;
import java.util.Map;
import java.util.stream.StreamSupport;

import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * I-21 to I-27 and I-29 to I-32: who may call what. Only role writes need {@code featurix-admin}; every other route
 * needs only a valid token. The harness empties the tables around each test, so the seeded {@code Admin} role is
 * covered by {@link SeededTokenAccessIT} (I-28, I-33); here a stored role is created through the API.
 */
class AuthorizationIT extends AbstractSecurityIT {

    private static boolean listsName(Reply list, String name) {
        return StreamSupport.stream(list.json().spliterator(), false)
                .anyMatch(role -> name.equals(role.path("name").asString()));
    }

    @Test
    @DisplayName("I-21 token without roles reads and writes other resources")
    void i21TokenWithoutRolesReadsAndWritesOtherResources() {
        Reply created = postAs(tokens.noRoles(), PATH, "{\"name\":\"Sandbox\"}");

        assertEquals(201, created.status(), created.text());
        assertTrue(created.json().path("id").asString().length() > 0);
        assertEquals(200, getAs(tokens.noRoles(), "/api/v1/features").status());
    }

    @Test
    @DisplayName("I-22 token without roles deletes an unused environment")
    void i22TokenWithoutRolesDeletesAnUnusedEnvironment() {
        String id = adminEnvironment("Scratch");

        Reply deleted = deleteAs(tokens.noRoles(), PATH + "/" + id);

        assertEquals(204, deleted.status());
        assertEquals(404, get(PATH + "/" + id).status());
    }

    @Test
    @DisplayName("I-23 a stored role named Admin does not grant access")
    void i23StoredRolesDoNotAffectAccess() {
        adminRole("Admin");
        assertTrue(listsName(getAs(tokens.noRoles(), ROLES), "Admin"));
        long before = roleCount();

        Reply denied = postAs(tokens.noRoles(), ROLES, VALID_ROLE_BODY);

        assertForbidden(denied, ROLES);
        assertEquals(before, roleCount());
    }

    @Test
    @DisplayName("I-24 admin creates a role")
    void i24AdminCreatesARole() {
        Reply created = postAs(tokens.admin(), ROLES, VALID_ROLE_BODY);

        assertEquals(201, created.status(), created.text());
        assertTrue(listsName(getAs(tokens.admin(), ROLES), "Auditor"));
    }

    @Test
    @DisplayName("I-25 non-admin role write is forbidden")
    void i25NonAdminRoleWriteIsForbidden() {
        long before = roleCount();

        Reply denied = postAs(tokens.reader(), ROLES, VALID_ROLE_BODY);

        assertForbidden(denied, ROLES);
        assertEquals(before, roleCount());
        assertTrue(!listsName(getAs(tokens.admin(), ROLES), "Auditor"));
    }

    @Test
    @DisplayName("I-26 non-admin grant change is forbidden and leaves the role unchanged")
    void i26NonAdminGrantChangeIsForbidden() {
        Map<String, String> environments = fourEnvironments();
        Response role = adminRole("Granted");
        JsonNode grant = role.body().path("grants").get(0);
        String responsibility = grant.path("responsibility").asString();
        String existing = grant.path("environment").path("id").asString();
        String missing = randomId();
        JsonNode grantsBefore = role.body().path("grants");
        String etagBefore = getRole(role.id()).etag();
        assertEquals(4, environments.size());

        for (String environmentId : List.of(existing, missing)) {
            String path = grantPath(role.id(), responsibility, environmentId);
            assertForbidden(putAs(tokens.reader(), path, null), path);
            assertForbidden(deleteAs(tokens.reader(), path), path);
        }

        Response after = getRole(role.id());
        assertEquals(grantsBefore, after.body().path("grants"));
        assertEquals(etagBefore, after.etag());
    }

    @Test
    @DisplayName("I-27 non-admin role update and delete are forbidden")
    void i27NonAdminRoleUpdateAndDeleteAreForbidden() {
        Response role = adminRole("Keeper");
        String etag = getRole(role.id()).etag();
        String path = ROLES + "/" + role.id();

        assertForbidden(putAs(tokens.reader(), path, roleBody("Renamed", "Changed"), etag), path);
        assertForbidden(deleteAs(tokens.reader(), path, etag), path);

        Response after = getRole(role.id());
        assertEquals(200, after.status());
        assertEquals("Keeper", after.text("name"));
        assertEquals(etag, after.etag());
    }

    @Test
    @DisplayName("I-29 role name must match exactly")
    void i29RoleNameMustMatchExactly() {
        long before = roleCount();

        assertForbidden(postAs(tokens.withRoles("ROLE_featurix-admin"), ROLES, roleBody("One", "d")), ROLES);
        assertForbidden(postAs(tokens.withRoles("Featurix-Admin"), ROLES, roleBody("Two", "d")), ROLES);
        Reply control = postAs(tokens.withRoles("featurix-admin"), ROLES, roleBody("Three", "d"));

        assertEquals(201, control.status(), control.text());
        assertEquals(before + 1, roleCount());
    }

    @Test
    @DisplayName("I-30 client-credentials token with the app role writes roles")
    void i30ClientCredentialsTokenWithAppRoleWritesRoles() throws ParseException {
        String issued = MockOAuth2Support.clientCredentialsToken(MockOAuth2Support.ADMIN_CLIENT);

        Reply created = postAs(issued, ROLES, VALID_ROLE_BODY);

        assertEquals(201, created.status(), created.text());
        JWTClaimsSet fromMock = SignedJWT.parse(issued).getJWTClaimsSet();
        JWTClaimsSet local = SignedJWT.parse(tokens.admin()).getJWTClaimsSet();
        assertEquals(local.getIssuer(), fromMock.getIssuer());
        assertEquals(local.getAudience(), fromMock.getAudience());
        assertEquals(local.getStringClaim("tid"), fromMock.getStringClaim("tid"));
    }

    @Test
    @DisplayName("I-31 client-credentials token without the app role is limited to reading")
    void i31ClientCredentialsTokenWithoutAppRoleIsLimited() {
        String issued = MockOAuth2Support.clientCredentialsToken(MockOAuth2Support.NOROLES_CLIENT);
        long before = roleCount();

        assertForbidden(postAs(issued, ROLES, VALID_ROLE_BODY), ROLES);
        assertEquals(200, getAs(issued, ROLES).status());
        assertEquals(before, roleCount());
    }

    @Test
    @DisplayName("I-32 a token role named Admin is not enough")
    void i32TokenRoleNamedAdminIsNotEnough() {
        long before = roleCount();

        assertForbidden(postAs(tokens.withRoles("Admin"), ROLES, VALID_ROLE_BODY), ROLES);
        assertEquals(before, roleCount());
    }
}
