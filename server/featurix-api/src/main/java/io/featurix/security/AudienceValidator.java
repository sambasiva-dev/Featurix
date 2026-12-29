package io.featurix.security;

import java.util.Collection;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Accepts a token only if its audience claim, a string or an array of strings, contains the configured audience. A
 * missing or empty claim fails.
 */
public final class AudienceValidator implements OAuth2TokenValidator<Jwt> {

    private static final OAuth2Error ERROR = new OAuth2Error(FailureReasonMapper.AUDIENCE_MISMATCH_CODE,
            "The token is not meant for this audience.", null);

    private final String audience;
    private final String claimName;

    /**
     * Creates the validator.
     *
     * @param audience value that must be present in the claim
     * @param claimName name of the audience claim
     */
    public AudienceValidator(String audience, String claimName) {
        this.audience = audience;
        this.claimName = claimName;
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {
        Object claim = jwt.getClaim(claimName);
        boolean matches = switch (claim) {
            case String single -> audience.equals(single);
            case Collection<?> values -> values.stream().anyMatch(audience::equals);
            case null, default -> false;
        };
        return matches ? OAuth2TokenValidatorResult.success() : OAuth2TokenValidatorResult.failure(ERROR);
    }
}
