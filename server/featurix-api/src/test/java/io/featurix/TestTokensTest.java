package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;

/** FX-02: TestTokens builds exactly the variants the negative cases claim to be. */
class TestTokensTest {

    private static final String ISSUER = "http://localhost:1234/featurix";

    private final TestTokens tokens = new TestTokens(ISSUER);

    @Test
    void validVerifiesWithThePublicKeyAndCarriesTheConfiguredClaims() throws Exception {
        SignedJWT jwt = SignedJWT.parse(tokens.valid());

        assertTrue(verifies(jwt));
        assertEquals(JWSAlgorithm.RS256, jwt.getHeader().getAlgorithm());
        assertEquals("featurix", jwt.getHeader().getKeyID());
        assertEquals(ISSUER, jwt.getJWTClaimsSet().getIssuer());
        assertEquals(List.of("featurix-api"), jwt.getJWTClaimsSet().getAudience());
        assertEquals(TestTokens.TENANT, jwt.getJWTClaimsSet().getStringClaim("tid"));
        assertNull(jwt.getJWTClaimsSet().getClaim("roles"));
    }

    @Test
    void adminAndReaderCarryTheirRoles() throws Exception {
        assertEquals(List.of("featurix-admin"), SignedJWT.parse(tokens.admin()).getJWTClaimsSet()
                .getStringListClaim("roles"));
        assertEquals(List.of("reader"), SignedJWT.parse(tokens.reader()).getJWTClaimsSet()
                .getStringListClaim("roles"));
        assertEquals(List.of("featurix-admin"), SignedJWT.parse(tokens.withRolesClaim("groups", "featurix-admin"))
                .getJWTClaimsSet().getStringListClaim("groups"));
    }

    @Test
    void withIdentityPutsExactlyThatClaimInTheSignedTokenAndLeavesTheOthersUnchanged() throws Exception {
        SignedJWT plain = SignedJWT.parse(tokens.valid());
        SignedJWT identified = SignedJWT.parse(tokens.withIdentity("oid", "u-1"));

        assertTrue(verifies(identified));
        assertEquals("u-1", identified.getJWTClaimsSet().getStringClaim("oid"));
        assertNull(plain.getJWTClaimsSet().getClaim("oid"));
        assertEquals(ISSUER, identified.getJWTClaimsSet().getIssuer());
        assertEquals(List.of("featurix-api"), identified.getJWTClaimsSet().getAudience());
        assertEquals(TestTokens.TENANT, identified.getJWTClaimsSet().getStringClaim("tid"));
        assertEquals("test-subject", identified.getJWTClaimsSet().getSubject());
        assertNull(identified.getJWTClaimsSet().getClaim("roles"));
    }

    @Test
    void withIdentityKeepsAnyClaimNameAndThePaddingOfTheValue() throws Exception {
        SignedJWT jwt = SignedJWT.parse(tokens.withIdentity("preferred_username", "  Padded.Name  "));

        assertEquals("  Padded.Name  ", jwt.getJWTClaimsSet().getStringClaim("preferred_username"));
        assertNull(jwt.getJWTClaimsSet().getClaim("oid"));
    }

    @Test
    void expiredIsOneHundredTwentySecondsInThePast() throws Exception {
        long exp = SignedJWT.parse(tokens.expired(120)).getJWTClaimsSet().getExpirationTime().toInstant()
                .getEpochSecond();

        assertEquals(Instant.now().minusSeconds(120).getEpochSecond(), exp, 2);
    }

    @Test
    void notBeforeIsOneHundredTwentySecondsAhead() throws Exception {
        long nbf = SignedJWT.parse(tokens.notBefore(120)).getJWTClaimsSet().getNotBeforeTime().toInstant()
                .getEpochSecond();

        assertEquals(Instant.now().plusSeconds(120).getEpochSecond(), nbf, 2);
    }

    @Test
    void tamperedChangesThePayloadKeepsTheSignatureAndFailsVerification() throws Exception {
        String valid = tokens.valid();
        String tampered = TestTokens.tampered(valid);
        String[] original = valid.split("\\.");
        String[] altered = tampered.split("\\.");

        assertNotEquals(original[1], altered[1]);
        assertEquals(original[2], altered[2]);
        assertTrue(verifies(SignedJWT.parse(valid)));
        assertFalse(verifies(SignedJWT.parse(tampered)));
    }

    @Test
    void unsignedHasAlgNoneAndAnEmptySignatureSegment() throws Exception {
        String unsigned = tokens.unsigned();

        assertEquals(3, unsigned.split("\\.", -1).length);
        assertEquals("", unsigned.split("\\.", -1)[2]);
        assertEquals("none", PlainJWT.parse(unsigned).getHeader().getAlgorithm().getName());
    }

    @Test
    void signedByOtherKeyFailsVerificationWithTheTestKeyButKeepsTheKid() throws Exception {
        SignedJWT jwt = SignedJWT.parse(tokens.signedByOtherKey());

        assertFalse(verifies(jwt));
        assertEquals("featurix", jwt.getHeader().getKeyID());
        assertNotEquals("featurix", SignedJWT.parse(tokens.signedByUnknownKid()).getHeader().getKeyID());
    }

    @Test
    void withoutAudienceAndWithoutTenantDropOnlyThatClaim() throws Exception {
        var noAudience = SignedJWT.parse(tokens.withoutAudience()).getJWTClaimsSet();
        var noTenant = SignedJWT.parse(tokens.withoutTenant()).getJWTClaimsSet();

        assertNull(noAudience.getClaim("aud"));
        assertEquals(TestTokens.TENANT, noAudience.getStringClaim("tid"));
        assertNull(noTenant.getClaim("tid"));
        assertEquals(List.of("featurix-api"), noTenant.getAudience());
    }

    @Test
    void wrongAudienceTenantAndIssuerDifferFromTheConfiguredValues() throws Exception {
        assertEquals(List.of("other-api"), SignedJWT.parse(tokens.wrongAudience()).getJWTClaimsSet().getAudience());
        assertNotEquals(TestTokens.TENANT,
                SignedJWT.parse(tokens.wrongTenant()).getJWTClaimsSet().getStringClaim("tid"));
        assertEquals("https://other-issuer.example",
                SignedJWT.parse(tokens.wrongIssuer()).getJWTClaimsSet().getIssuer());
    }

    private static boolean verifies(SignedJWT jwt) throws JOSEException {
        return jwt.verify(new RSASSAVerifier(TestTokens.publicKey()));
    }
}
