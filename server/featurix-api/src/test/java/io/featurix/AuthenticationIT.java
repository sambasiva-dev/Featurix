package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import tools.jackson.databind.JsonNode;

/** I-02 to I-05 and I-07 to I-20: what the filter chain accepts and rejects as a bearer token. */
class AuthenticationIT extends AbstractSecurityIT {

    private void assertAccepted(String token) {
        Reply reply = getAs(token, PATH);
        assertEquals(200, reply.status(), () -> reply.text());
    }

    private void assertRejected(String token) {
        assertUnauthorizedInvalidToken(getAs(token, PATH), PATH);
    }

    @Test
    @DisplayName("I-02 valid token is accepted and reaches the controller")
    void i02ValidTokenIsAccepted() {
        String id = insert("QA", null, 1L).id().toString();

        Reply reply = getAs(tokens.noRoles(), PATH);

        assertEquals(200, reply.status());
        JsonNode list = reply.json();
        assertTrue(list.isArray());
        assertEquals(id, list.get(0).path("id").asString());
    }

    @Test
    @DisplayName("I-03 missing token is rejected with a bare Bearer challenge")
    void i03MissingTokenIsRejected() {
        assertUnauthorizedNoToken(getAs(null, PATH), PATH);
    }

    @Test
    @DisplayName("I-04 malformed token is rejected with error invalid_token")
    void i04MalformedTokenIsRejected() {
        assertUnauthorizedInvalidToken(send(HttpMethod.GET, PATH, "Bearer not-a-jwt", null), PATH);
    }

    @Test
    @DisplayName("I-05 non-bearer scheme is rejected and not echoed")
    void i05NonBearerSchemeIsRejected() {
        Reply reply = send(HttpMethod.GET, PATH, "Basic dXNlcjpwYXNz", null);

        assertUnauthorized(reply, PATH);
        assertFalse(reply.text().contains("dXNlcjpwYXNz"));
        assertFalse(reply.text().contains("user:pass"));
    }

    @Test
    @DisplayName("I-07 token signed by the configured issuer is accepted; a one-byte change is rejected")
    void i07TokenSignedByIssuerIsAccepted() {
        String token = tokens.noRoles();

        assertAccepted(token);
        assertRejected(TestTokens.tampered(token));
    }

    @Test
    @DisplayName("I-08 bad signature is rejected: tampered, other key with the same kid, unknown kid")
    void i08BadSignatureIsRejected() {
        assertRejected(TestTokens.tampered(tokens.noRoles()));
        assertRejected(tokens.signedByOtherKey());
        assertRejected(tokens.signedByUnknownKid());
    }

    @Test
    @DisplayName("I-09 wrong issuer is rejected, including the configured issuer with a trailing slash")
    void i09WrongIssuerIsRejected() {
        assertRejected(tokens.wrongIssuer());
        assertRejected(tokens.spec().issuer(MockOAuth2Support.issuer() + "/").sign());
    }

    @Test
    @DisplayName("I-10 unsigned tokens are rejected: alg none, empty third segment, signed token edited to alg none")
    void i10UnsignedTokenIsRejected() {
        String unsigned = tokens.unsigned();
        assertTrue(unsigned.endsWith("."), "fixture: unsigned token has an empty signature segment");
        assertRejected(unsigned);

        String[] parts = tokens.noRoles().split("\\.");
        String noneHeader = com.nimbusds.jose.util.Base64URL.encode(
                "{\"alg\":\"none\",\"kid\":\"" + TestTokens.ISSUER_ID + "\"}").toString();
        assertRejected(noneHeader + "." + parts[1] + "." + parts[2]);
        assertRejected(noneHeader + "." + parts[1] + ".");
    }

    @Test
    @DisplayName("I-11 token expired 30 seconds ago is accepted")
    void i11ExpiredThirtySecondsAgoIsAccepted() {
        assertAccepted(tokens.expired(30));
    }

    @Test
    @DisplayName("I-12 token expired 120 seconds ago is rejected")
    void i12ExpiredOneTwentySecondsAgoIsRejected() {
        assertRejected(tokens.expired(120));
    }

    @Test
    @DisplayName("I-13 token valid from 30 seconds in the future is accepted")
    void i13NotBeforeThirtySecondsAheadIsAccepted() {
        assertAccepted(tokens.notBefore(30));
    }

    @Test
    @DisplayName("I-14 token not valid for another 120 seconds is rejected")
    void i14NotBeforeOneTwentySecondsAheadIsRejected() {
        assertRejected(tokens.notBefore(120));
    }

    @Test
    @DisplayName("I-15 matching audience is accepted as a string and inside an array")
    void i15MatchingAudienceIsAccepted() {
        assertAccepted(tokens.spec().claim("aud", TestTokens.AUDIENCE).sign());
        assertAccepted(tokens.spec().claim("aud", List.of("other-api", TestTokens.AUDIENCE)).sign());
    }

    @Test
    @DisplayName("I-16 wrong audience is rejected")
    void i16WrongAudienceIsRejected() {
        assertRejected(tokens.wrongAudience());
    }

    @Test
    @DisplayName("I-17 missing audience is rejected")
    void i17MissingAudienceIsRejected() {
        assertRejected(tokens.withoutAudience());
    }

    @Test
    @DisplayName("I-18 matching tenant is accepted")
    void i18MatchingTenantIsAccepted() {
        assertAccepted(tokens.spec().claim("tid", TestTokens.TENANT).sign());
    }

    @Test
    @DisplayName("I-19 wrong tenant is rejected")
    void i19WrongTenantIsRejected() {
        assertRejected(tokens.wrongTenant());
    }

    @Test
    @DisplayName("I-20 missing tenant claim is rejected")
    void i20MissingTenantIsRejected() {
        assertRejected(tokens.withoutTenant());
    }
}
