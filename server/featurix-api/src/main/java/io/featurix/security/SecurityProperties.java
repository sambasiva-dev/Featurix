package io.featurix.security;

import jakarta.validation.constraints.NotBlank;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Settings of the JWT resource server, bound from {@code featurix.security.*}. The issuer, audience and tenant id have
 * no default: a missing value stops start-up, so a forgotten deployment variable cannot fall back to a development
 * value. There is deliberately no switch that turns authentication off.
 *
 * @param issuer exact value the {@code iss} claim must equal; also the OIDC discovery base when no
 *         {@code jwkSetUri} is set
 * @param audience single value the audience claim must contain
 * @param tenantId single value the tenant claim must equal, as text
 * @param jwkSetUri optional location of the signing keys; when {@code null} they are found by discovery at the issuer
 * @param tenantClaim name of the tenant claim, {@code tid} when not set
 * @param audienceClaim name of the audience claim, {@code aud} when not set
 * @param rolesClaim name of the claim that lists the caller's roles, {@code roles} when not set
 * @param identityClaim name of the claim whose value identifies a registered user; no default, because identity
 *         providers differ and a wrong default would silently match nobody (or the wrong person)
 * @param bootstrapRole value of the roles claim that makes a token an administrator without a stored user,
 *         {@code featurix-admin} when not set
 */
@Validated
@ConfigurationProperties("featurix.security")
public record SecurityProperties(
        @NotBlank String issuer,
        @NotBlank String audience,
        @NotBlank String tenantId,
        @Nullable String jwkSetUri,
        String tenantClaim,
        String audienceClaim,
        String rolesClaim,
        @NotBlank String identityClaim,
        String bootstrapRole) {

    /** Default name of the tenant claim. */
    public static final String DEFAULT_TENANT_CLAIM = "tid";
    /** Default name of the audience claim. */
    public static final String DEFAULT_AUDIENCE_CLAIM = "aud";
    /** Default name of the roles claim. */
    public static final String DEFAULT_ROLES_CLAIM = "roles";

    /** Default value of the roles claim that bootstraps an administrator. */
    public static final String DEFAULT_BOOTSTRAP_ROLE = "featurix-admin";

    /** Applies the claim-name defaults to values that are absent or blank. */
    public SecurityProperties {
        tenantClaim = orDefault(tenantClaim, DEFAULT_TENANT_CLAIM);
        audienceClaim = orDefault(audienceClaim, DEFAULT_AUDIENCE_CLAIM);
        rolesClaim = orDefault(rolesClaim, DEFAULT_ROLES_CLAIM);
        bootstrapRole = orDefault(bootstrapRole, DEFAULT_BOOTSTRAP_ROLE);
        jwkSetUri = jwkSetUri == null || jwkSetUri.isBlank() ? null : jwkSetUri;
    }

    private static String orDefault(@Nullable String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
