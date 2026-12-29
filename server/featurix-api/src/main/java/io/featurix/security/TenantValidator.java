package io.featurix.security;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Accepts a token only if its tenant claim is a string equal to the configured tenant id. The comparison is exact:
 * no case folding, no type coercion. A missing claim fails.
 */
public final class TenantValidator implements OAuth2TokenValidator<Jwt> {

    private static final OAuth2Error ERROR = new OAuth2Error(FailureReasonMapper.TENANT_MISMATCH_CODE,
            "The token belongs to another tenant.", null);

    private final String tenantId;
    private final String claimName;

    /**
     * Creates the validator.
     *
     * @param tenantId value the claim must equal
     * @param claimName name of the tenant claim
     */
    public TenantValidator(String tenantId, String claimName) {
        this.tenantId = tenantId;
        this.claimName = claimName;
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {
        Object claim = jwt.getClaim(claimName);
        boolean matches = claim instanceof String text && tenantId.equals(text);
        return matches ? OAuth2TokenValidatorResult.success() : OAuth2TokenValidatorResult.failure(ERROR);
    }
}
