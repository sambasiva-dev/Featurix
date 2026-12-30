package io.featurix.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** U-03: required settings are validated, optional ones default. */
class SecurityPropertiesTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void createValidator() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        factory.close();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    void missingAudienceIsExactlyOneViolationOnAudience(String audience) {
        assertSingleViolation(new SecurityProperties("https://idp/x", audience, "tenant", null, null, null, null, "oid", null),
                "audience");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    void missingIssuerIsExactlyOneViolationOnIssuer(String issuer) {
        assertSingleViolation(new SecurityProperties(issuer, "featurix-api", "tenant", null, null, null, null, "oid", null),
                "issuer");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    void missingTenantIdIsExactlyOneViolationOnTenantId(String tenantId) {
        assertSingleViolation(new SecurityProperties("https://idp/x", "featurix-api", tenantId, null, null, null, null, "oid", null),
                "tenantId");
    }

    @Test
    void validRecordHasNoViolationsAndDefaultsOptionalSettings() {
        SecurityProperties properties =
                new SecurityProperties("https://idp/x", "featurix-api", "tenant", null, null, null, null, "oid", null);

        assertTrue(validator.validate(properties).isEmpty());
        assertEquals("tid", properties.tenantClaim());
        assertEquals("aud", properties.audienceClaim());
        assertEquals("roles", properties.rolesClaim());
        assertEquals("featurix-admin", properties.bootstrapRole());
        assertNull(properties.jwkSetUri());
    }

    @Test
    void explicitClaimNamesAndJwkSetUriAreKept() {
        SecurityProperties properties = new SecurityProperties("https://idp/x", "featurix-api", "tenant",
                "https://idp/keys", "tenant", "azp-aud", "groups", "preferred_username", "platform-owner");

        assertEquals("tenant", properties.tenantClaim());
        assertEquals("azp-aud", properties.audienceClaim());
        assertEquals("groups", properties.rolesClaim());
        assertEquals("preferred_username", properties.identityClaim());
        assertEquals("platform-owner", properties.bootstrapRole());
        assertEquals("https://idp/keys", properties.jwkSetUri());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    void missingIdentityClaimIsExactlyOneViolationOnIdentityClaim(String identityClaim) {
        assertSingleViolation(new SecurityProperties("https://idp/x", "featurix-api", "tenant", null, null, null,
                null, identityClaim, null), "identityClaim");
    }

    @Test
    void blankBootstrapRoleBecomesTheDefault() {
        SecurityProperties properties = new SecurityProperties("https://idp/x", "featurix-api", "tenant", null, null,
                null, null, "oid", "   ");

        assertEquals("featurix-admin", properties.bootstrapRole());
    }

    @Test
    void identityClaimHasNoFallbackValue() {
        SecurityProperties properties = new SecurityProperties("https://idp/x", "featurix-api", "tenant", null, null,
                null, null, null, null);

        assertNull(properties.identityClaim());
    }

    private static void assertSingleViolation(SecurityProperties properties, String property) {
        Set<ConstraintViolation<SecurityProperties>> violations = validator.validate(properties);

        assertEquals(1, violations.size());
        assertEquals(property, violations.iterator().next().getPropertyPath().toString());
    }
}
