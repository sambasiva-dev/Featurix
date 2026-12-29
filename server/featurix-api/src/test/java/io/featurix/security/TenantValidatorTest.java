package io.featurix.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtValidationException;

/** U-05: the tenant validator compares the configured claim as exact text. */
class TenantValidatorTest {

    private static final String TENANT = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";

    private final TenantValidator validator = new TenantValidator(TENANT, "tid");

    @Test
    void acceptsTheConfiguredTenant() {
        assertTrue(validator.validate(jwt("tid", TENANT)).getErrors().isEmpty());
    }

    @Test
    void rejectsDifferentBlankMissingNumericAndCaseOnlyDifferentValuesWithTheTenantReason() {
        for (Jwt jwt : List.of(jwt("tid", "11111111-1111-1111-1111-111111111111"), jwt("tid", " "),
                jwt("sub2", "x"), jwt("tid", 42), jwt("tid", TENANT.toUpperCase()))) {
            OAuth2TokenValidatorResult result = validator.validate(jwt);

            assertTrue(result.hasErrors());
            assertEquals(FailureReason.TENANT_MISMATCH,
                    FailureReasonMapper.reasonFor(new JwtValidationException("x", result.getErrors())));
        }
    }

    @Test
    void onlyTheConfiguredClaimNameCounts() {
        TenantValidator custom = new TenantValidator(TENANT, "tenant");

        assertTrue(custom.validate(jwt("tenant", TENANT)).getErrors().isEmpty());
        assertTrue(custom.validate(jwt("tid", TENANT)).hasErrors());
    }

    private static Jwt jwt(String claim, Object value) {
        return Jwt.withTokenValue("t").header("alg", "RS256").claim("sub", "s").claim(claim, value)
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
    }
}
