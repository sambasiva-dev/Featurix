package io.featurix.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import com.nimbusds.jose.proc.BadJOSEException;
import com.nimbusds.jose.proc.BadJWSException;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;

/** U-07: the reason mapper stays inside the closed reason set and never repeats exception text. */
class FailureReasonMapperTest {

    private static final Set<String> CLOSED_SET = Set.of("missing token", "invalid signature", "expired",
            "not yet valid", "issuer mismatch", "audience mismatch", "tenant mismatch", "invalid token",
            "not an administrator", "user not registered", "missing grant");

    @Test
    void noTokenIsMissingToken() {
        assertReason("missing token", new AuthenticationCredentialsNotFoundException("no authentication"));
    }

    @Test
    void signatureFailureFromNimbusIsInvalidSignature() {
        BadJwtException failure = new BadJwtException("Signed JWT rejected: Invalid signature",
                new BadJWSException("Signed JWT rejected: Invalid signature"));

        assertReason("invalid signature", new InvalidBearerTokenException(failure.getMessage(), failure));
    }

    @Test
    void unknownKeyIdIsTheFallbackInvalidToken() {
        BadJwtException failure = new BadJwtException("no matching key",
                new BadJOSEException("Signed JWT rejected: Another algorithm expected, or no matching key(s) found"));

        assertReason("invalid token", new InvalidBearerTokenException(failure.getMessage(), failure));
    }

    @Test
    void expiredTokenFromSpringsTimestampValidatorIsExpired() {
        Jwt jwt = jwt(Instant.now().minus(Duration.ofMinutes(5)), null, "https://idp.example/featurix");

        assertReason("expired", rejected(new JwtTimestampValidator(Duration.ofSeconds(60)), jwt));
    }

    @Test
    void notBeforeInTheFutureIsNotYetValid() {
        Jwt jwt = jwt(Instant.now().plus(Duration.ofHours(1)), Instant.now().plus(Duration.ofMinutes(5)),
                "https://idp.example/featurix");

        assertReason("not yet valid", rejected(new JwtTimestampValidator(Duration.ofSeconds(60)), jwt));
    }

    @Test
    void wrongIssuerFromSpringsIssuerValidatorIsIssuerMismatch() {
        Jwt jwt = jwt(Instant.now().plus(Duration.ofHours(1)), null, "https://other.example");

        assertReason("issuer mismatch", rejected(new JwtIssuerValidator("https://idp.example/featurix"), jwt));
    }

    @Test
    void audienceAndTenantErrorCodesMapToTheirReasons() {
        assertReason("audience mismatch", validation(new OAuth2Error(FailureReasonMapper.AUDIENCE_MISMATCH_CODE)));
        assertReason("tenant mismatch", validation(new OAuth2Error(FailureReasonMapper.TENANT_MISMATCH_CODE)));
    }

    @Test
    void severalErrorsGiveTheMostSpecificInTheFixedOrder() {
        assertReason("expired", validation(new OAuth2Error(FailureReasonMapper.TENANT_MISMATCH_CODE),
                new OAuth2Error("invalid_token", "Jwt expired at 2026-01-01T00:00:00Z", null)));
    }

    @Test
    void malformedTokenIsInvalidToken() {
        assertReason("invalid token", new InvalidBearerTokenException("Malformed token",
                new BadJwtException("Malformed token")));
    }

    @Test
    void unrecognisedFailureIsInvalidTokenAndDoesNotRepeatItsText() {
        String secret = "iss=https://secret.example exp=2026-01-01T00:00:00Z";
        AuthenticationException failure = new AuthenticationServiceException(secret);

        String reason = FailureReasonMapper.reasonFor(failure).text();

        assertEquals("invalid token", reason);
        assertFalse(reason.contains("secret.example"));
    }

    @Test
    void accessDeniedWithNoStoredReasonIsNotAnAdministrator() {
        assertReason("not an administrator", new AccessDeniedException("Access Denied"));
    }

    @Test
    void everyMappedValueBelongsToTheClosedSet() {
        for (Throwable failure : List.of(new AuthenticationCredentialsNotFoundException("a"),
                new AccessDeniedException("b"), new IllegalStateException("c"),
                new InvalidBearerTokenException("d"), validation(new OAuth2Error("x")))) {
            assertTrue(CLOSED_SET.contains(FailureReasonMapper.reasonFor(failure).text()));
        }
        assertEquals(CLOSED_SET.size(), FailureReason.values().length);
    }

    private static void assertReason(String expected, Throwable failure) {
        assertEquals(expected, FailureReasonMapper.reasonFor(failure).text());
    }

    private static JwtValidationException validation(OAuth2Error... errors) {
        return new JwtValidationException("rejected", List.of(errors));
    }

    private static Throwable rejected(OAuth2TokenValidator<Jwt> validator, Jwt jwt) {
        OAuth2TokenValidatorResult result = validator.validate(jwt);
        assertFalse(result.getErrors().isEmpty(), "validator was expected to reject the token");
        return new InvalidBearerTokenException("rejected", new JwtValidationException("rejected", result.getErrors()));
    }

    private static Jwt jwt(Instant expiresAt, Instant notBefore, String issuer) {
        Jwt.Builder builder = Jwt.withTokenValue("token").header("alg", "RS256").issuer(issuer)
                .issuedAt(Instant.now().minus(Duration.ofHours(2))).expiresAt(expiresAt);
        if (notBefore != null) {
            builder.notBefore(notBefore);
        }
        return builder.build();
    }
}
