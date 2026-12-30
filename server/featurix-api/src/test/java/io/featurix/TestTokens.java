package io.featurix;

import java.text.ParseException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;

/**
 * Builds the JWTs that the security tests send. The RSA signing key is generated at run time (nothing is committed);
 * the mock identity provider publishes its public half, and its key id equals the mock's issuer id, so tokens signed
 * here verify against the mock's JWKS.
 *
 * <p>Every shortcut returns the compact serialisation. {@link #spec()} gives a mutable description for variants that
 * no shortcut covers.
 */
public final class TestTokens {

    /** Issuer id configured in the mock; also the {@code kid} of the signing key the mock publishes. */
    public static final String ISSUER_ID = "featurix";
    /** Audience the API accepts in tests. */
    public static final String AUDIENCE = "featurix-api";
    /** Tenant the API accepts in tests. */
    public static final String TENANT = "11111111-1111-1111-1111-111111111111";
    /** Name of the claim the tests configure as the user identity claim. */
    public static final String IDENTITY_CLAIM = "oid";
    /** Authority that allows role writes. */
    public static final String ADMIN_ROLE = "featurix-admin";

    private static final RSAKey SIGNING_KEY = generate(ISSUER_ID);
    private static final RSAKey OTHER_KEY = generate(ISSUER_ID);

    private final String issuer;

    /**
     * Creates a factory whose tokens claim the given issuer.
     *
     * @param issuer value of the {@code iss} claim of valid tokens
     */
    public TestTokens(String issuer) {
        this.issuer = issuer;
    }

    /**
     * Returns the signing key, with its private members, as JSON for the mock's {@code initialKeys} setting.
     *
     * @return JWK JSON string
     */
    public static String signingKeyJson() {
        return SIGNING_KEY.toJSONString();
    }

    /**
     * Returns the public half of the signing key, which the mock publishes.
     *
     * @return public RSA key
     */
    public static RSAKey publicKey() {
        return SIGNING_KEY.toPublicJWK();
    }

    /**
     * Returns a second key, never published, with the same {@code kid} as the signing key.
     *
     * @return public half of the other key
     */
    public static RSAKey otherPublicKey() {
        return OTHER_KEY.toPublicJWK();
    }

    /**
     * Starts a token description with every claim valid and no roles.
     *
     * @return mutable description
     */
    public Spec spec() {
        return new Spec(issuer);
    }

    /** @return a valid token without roles */
    public String valid() {
        return spec().sign();
    }

    /** @return a valid token without a roles claim ({@code NOROLES}) */
    public String noRoles() {
        return valid();
    }

    /** @return a valid token with roles {@code ["featurix-admin"]} ({@code ADMIN}) */
    public String admin() {
        return spec().roles(ADMIN_ROLE).sign();
    }

    /** @return a valid token with roles {@code ["reader"]} ({@code READER}) */
    public String reader() {
        return spec().roles("reader").sign();
    }

    /**
     * Returns a token whose {@code exp} was the given number of seconds ago.
     *
     * @param seconds seconds since expiry
     * @return signed token
     */
    public String expired(long seconds) {
        return spec().expiredSecondsAgo(seconds).sign();
    }

    /**
     * Returns a token whose {@code nbf} is the given number of seconds ahead.
     *
     * @param seconds seconds until the token becomes valid
     * @return signed token
     */
    public String notBefore(long seconds) {
        return spec().notBeforeInSeconds(seconds).sign();
    }

    /** @return a valid token without an {@code aud} claim */
    public String withoutAudience() {
        return spec().withoutClaim("aud").sign();
    }

    /** @return a valid token without a {@code tid} claim */
    public String withoutTenant() {
        return spec().withoutClaim("tid").sign();
    }

    /** @return a token for audience {@code other-api} */
    public String wrongAudience() {
        return spec().claim("aud", "other-api").sign();
    }

    /** @return a token for a tenant other than the configured one */
    public String wrongTenant() {
        return spec().claim("tid", "99999999-9999-9999-9999-999999999999").sign();
    }

    /** @return a correctly signed token whose issuer is {@code https://other-issuer.example} */
    public String wrongIssuer() {
        return spec().issuer("https://other-issuer.example").sign();
    }

    /**
     * Returns a valid token with the given roles in the default {@code roles} claim.
     *
     * @param roles role values
     * @return signed token
     */
    public String withRoles(String... roles) {
        return spec().roles(roles).sign();
    }

    /**
     * Returns a valid token without roles that carries one identity claim, so a registered user can be matched.
     * Every other claim keeps its default value.
     *
     * @param claimName name of the identity claim, such as {@code oid}
     * @param value identity value, passed through unchanged
     * @return signed token
     */
    public String withIdentity(String claimName, String value) {
        return spec().claim(claimName, value).sign();
    }

    /**
     * Returns a valid token carrying the roles under a custom claim name and no {@code roles} claim.
     *
     * @param claimName name of the roles claim
     * @param roles role values
     * @return signed token
     */
    public String withRolesClaim(String claimName, String... roles) {
        return spec().claim(claimName, List.of(roles)).sign();
    }

    /** @return a valid token signed by a key the mock does not publish, carrying the published {@code kid} */
    public String signedByOtherKey() {
        return spec().signedWith(OTHER_KEY).sign();
    }

    /** @return a valid token signed by a key the mock does not publish, carrying an unknown {@code kid} */
    public String signedByUnknownKid() {
        return spec().signedWith(OTHER_KEY).keyId("unknown-" + System.nanoTime()).sign();
    }

    /** @return a valid token with {@code alg: none} and an empty signature segment */
    public String unsigned() {
        return new PlainJWT(spec().claimsSet()).serialize();
    }

    /**
     * Changes the payload of a signed token and keeps its signature segment, so verification fails.
     *
     * @param token signed token
     * @return token with an altered payload
     */
    public static String tampered(String token) {
        try {
            SignedJWT parsed = SignedJWT.parse(token);
            JWTClaimsSet altered = new JWTClaimsSet.Builder(parsed.getJWTClaimsSet()).subject("tampered").build();
            String[] parts = token.split("\\.");
            return parts[0] + "." + altered.toPayload().toBase64URL() + "." + parts[2];
        } catch (ParseException e) {
            throw new IllegalArgumentException("not a signed JWT", e);
        }
    }

    private static RSAKey generate(String keyId) {
        try {
            return new RSAKeyGenerator(2048).keyID(keyId).generate();
        } catch (JOSEException e) {
            throw new IllegalStateException("cannot generate test signing key", e);
        }
    }

    /** Mutable description of one token; {@link #sign()} serialises it. */
    public static final class Spec {

        private final Map<String, Object> claims = new LinkedHashMap<>();
        private RSAKey key = SIGNING_KEY;
        private String keyId = SIGNING_KEY.getKeyID();

        private Spec(String issuer) {
            Instant now = Instant.now();
            claims.put("iss", issuer);
            claims.put("sub", "test-subject");
            claims.put("aud", AUDIENCE);
            claims.put("tid", TENANT);
            claims.put("iat", now.getEpochSecond());
            claims.put("exp", now.plusSeconds(3600).getEpochSecond());
        }

        /**
         * Sets or replaces a claim.
         *
         * @param name claim name
         * @param value claim value
         * @return this description
         */
        public Spec claim(String name, Object value) {
            claims.put(name, value);
            return this;
        }

        /**
         * Removes a claim.
         *
         * @param name claim name
         * @return this description
         */
        public Spec withoutClaim(String name) {
            claims.remove(name);
            return this;
        }

        /**
         * Sets the issuer.
         *
         * @param issuer value of {@code iss}
         * @return this description
         */
        public Spec issuer(String issuer) {
            return claim("iss", issuer);
        }

        /**
         * Sets the default {@code roles} claim.
         *
         * @param roles role values
         * @return this description
         */
        public Spec roles(String... roles) {
            return claim("roles", new ArrayList<>(List.of(roles)));
        }

        /**
         * Sets {@code exp} to the past.
         *
         * @param seconds seconds since expiry
         * @return this description
         */
        public Spec expiredSecondsAgo(long seconds) {
            long expiry = Instant.now().minusSeconds(seconds).getEpochSecond();
            // Spring refuses to build a Jwt whose exp is not after iat, so the token is issued before it expires.
            return claim("iat", expiry - 3600).claim("exp", expiry);
        }

        /**
         * Sets {@code nbf} to the future.
         *
         * @param seconds seconds until validity
         * @return this description
         */
        public Spec notBeforeInSeconds(long seconds) {
            return claim("nbf", Instant.now().plusSeconds(seconds).getEpochSecond());
        }

        /**
         * Chooses the signing key.
         *
         * @param signingKey private RSA key
         * @return this description
         */
        public Spec signedWith(RSAKey signingKey) {
            this.key = signingKey;
            return this;
        }

        /**
         * Sets the {@code kid} header.
         *
         * @param id key id
         * @return this description
         */
        public Spec keyId(String id) {
            this.keyId = id;
            return this;
        }

        JWTClaimsSet claimsSet() {
            return new JWTClaimsSet.Builder(toClaims()).build();
        }

        private JWTClaimsSet toClaims() {
            try {
                return JWTClaimsSet.parse(claims);
            } catch (ParseException e) {
                throw new IllegalStateException("invalid test claims", e);
            }
        }

        /**
         * Signs the description with RS256.
         *
         * @return compact serialisation
         */
        public String sign() {
            try {
                SignedJWT jwt = new SignedJWT(
                        new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(keyId).build(), toClaims());
                jwt.sign(new RSASSASigner(key));
                return jwt.serialize();
            } catch (JOSEException e) {
                throw new IllegalStateException("cannot sign test token", e);
            }
        }
    }
}
