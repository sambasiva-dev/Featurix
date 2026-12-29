package io.featurix.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtValidationException;

/** U-04: the audience validator accepts a string or array containing the value and rejects the rest. */
class AudienceValidatorTest {

    private final AudienceValidator validator = new AudienceValidator("featurix-api", "aud");

    @Test
    void acceptsStringArrayAndArrayContainingTheAudience() {
        assertTrue(validator.validate(jwt("aud", "featurix-api")).getErrors().isEmpty());
        assertTrue(validator.validate(jwt("aud", List.of("featurix-api"))).getErrors().isEmpty());
        assertTrue(validator.validate(jwt("aud", List.of("other-api", "featurix-api"))).getErrors().isEmpty());
    }

    @Test
    void rejectsOtherEmptyAndMissingAudiencesWithTheAudienceReason() {
        for (Jwt jwt : List.of(jwt("aud", "other-api"), jwt("aud", List.<String>of()), jwt("sub", "x"),
                jwt("aud", 7))) {
            OAuth2TokenValidatorResult result = validator.validate(jwt);

            assertTrue(result.hasErrors());
            assertEquals(FailureReason.AUDIENCE_MISMATCH,
                    FailureReasonMapper.reasonFor(new JwtValidationException("x", result.getErrors())));
        }
    }

    @Test
    void honorsAConfiguredClaimName() {
        AudienceValidator custom = new AudienceValidator("featurix-api", "azp-aud");

        assertTrue(custom.validate(jwt("azp-aud", "featurix-api")).getErrors().isEmpty());
        assertFalse(custom.validate(jwt("aud", "featurix-api")).getErrors().isEmpty());
    }

    private static Jwt jwt(String claim, Object value) {
        return Jwt.withTokenValue("t").header("alg", "RS256").claim("sub", "s").claim(claim, value)
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
    }
}
