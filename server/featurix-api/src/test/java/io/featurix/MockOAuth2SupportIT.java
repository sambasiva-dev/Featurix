package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.text.ParseException;
import java.util.List;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** FX-01 and FX-03: the mock publishes the test signing key and issues the mapped client-credentials tokens. */
@Tag("integration")
class MockOAuth2SupportIT {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void mockPublishesTheGeneratedKeyAndDiscoveryIssuerEqualsTheConfiguredIssuer() throws Exception {
        String issuer = MockOAuth2Support.issuer();

        HttpResponse<String> discovery = get(issuer + "/.well-known/openid-configuration");
        assertEquals(200, discovery.statusCode());
        JsonNode metadata = JSON.readTree(discovery.body());
        assertEquals(issuer, metadata.path("issuer").asString());

        HttpResponse<String> jwks = get(metadata.path("jwks_uri").asString());
        assertEquals(200, jwks.statusCode());
        RSAKey published = (RSAKey) JWKSet.parse(jwks.body()).getKeyByKeyId(TestTokens.ISSUER_ID);
        assertNotNull(published, "no key with kid " + TestTokens.ISSUER_ID + " in " + jwks.body());
        assertEquals(TestTokens.publicKey().getModulus().decodeToBigInteger(),
                published.getModulus().decodeToBigInteger());
        assertEquals(BigInteger.valueOf(65537), published.getPublicExponent().decodeToBigInteger());
        assertFalse(jwks.body().contains("\"d\""), "private key member must not be published");
    }

    @Test
    void adminClientTokenCarriesTheMappedClaims() throws ParseException {
        JWTClaimsSet claims = claimsOf(MockOAuth2Support.ADMIN_CLIENT);

        assertEquals(MockOAuth2Support.issuer(), claims.getIssuer());
        assertTrue(claims.getAudience().contains(TestTokens.AUDIENCE));
        assertEquals(TestTokens.TENANT, claims.getStringClaim("tid"));
        assertEquals(List.of(TestTokens.ADMIN_ROLE), claims.getStringListClaim("roles"));
    }

    @Test
    void noRolesClientTokenHasNoRolesClaim() throws ParseException {
        JWTClaimsSet claims = claimsOf(MockOAuth2Support.NOROLES_CLIENT);

        assertEquals(MockOAuth2Support.issuer(), claims.getIssuer());
        assertTrue(claims.getAudience().contains(TestTokens.AUDIENCE));
        assertEquals(TestTokens.TENANT, claims.getStringClaim("tid"));
        assertNull(claims.getClaim("roles"));
    }

    private static JWTClaimsSet claimsOf(String clientId) throws ParseException {
        return SignedJWT.parse(MockOAuth2Support.clientCredentialsToken(clientId)).getJWTClaimsSet();
    }

    private static HttpResponse<String> get(String url) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(url)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }
}
