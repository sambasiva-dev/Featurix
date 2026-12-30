package io.featurix.security;

import java.util.Collection;
import java.util.List;

import com.nimbusds.jose.proc.BadJWSException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.jwt.JwtValidationException;

/**
 * Maps a security failure to one {@link FailureReason}. The mapping looks at exception types and OAuth2 error codes
 * only, and never copies exception text into its result, because Nimbus and Spring messages can quote claim values.
 */
public final class FailureReasonMapper {

    /** Error code of the audience validator's failures. */
    static final String AUDIENCE_MISMATCH_CODE = "audience_mismatch";
    /** Error code of the tenant validator's failures. */
    static final String TENANT_MISMATCH_CODE = "tenant_mismatch";

    /** Description prefix of Spring's timestamp validator for an expired token. */
    private static final String EXPIRED_PREFIX = "Jwt expired at";
    /** Description prefix of Spring's timestamp validator for a token that is not yet valid. */
    private static final String NOT_YET_VALID_PREFIX = "Jwt used before";
    /** Description of Spring's issuer validator failure. */
    private static final String ISSUER_DESCRIPTION = "The iss claim is not valid";

    private static final int MAX_DEPTH = 8;

    private FailureReasonMapper() {
    }

    /**
     * Chooses the reason for a failure raised by the authentication or authorization step.
     *
     * @param failure exception raised by the chain
     * @return the matching reason; {@link FailureReason#INVALID_TOKEN} when nothing more specific is known
     */
    public static FailureReason reasonFor(Throwable failure) {
        Throwable current = failure;
        for (int depth = 0; current != null && depth < MAX_DEPTH; depth++) {
            FailureReason reason = reasonOf(current);
            if (reason != null) {
                return reason;
            }
            current = current.getCause() == current ? null : current.getCause();
        }
        return FailureReason.INVALID_TOKEN;
    }

    private static FailureReason reasonOf(Throwable failure) {
        if (failure instanceof AccessDeniedException) {
            return FailureReason.NOT_AN_ADMINISTRATOR;
        }
        if (failure instanceof AuthenticationCredentialsNotFoundException) {
            return FailureReason.MISSING_TOKEN;
        }
        if (failure instanceof JwtValidationException validation) {
            return reasonOfErrors(validation.getErrors());
        }
        if (failure instanceof BadJWSException) {
            return FailureReason.INVALID_SIGNATURE;
        }
        return null;
    }

    private static FailureReason reasonOfErrors(Collection<OAuth2Error> errors) {
        List<FailureReason> found = errors.stream().map(FailureReasonMapper::reasonOfError).toList();
        for (FailureReason preferred : List.of(FailureReason.EXPIRED, FailureReason.NOT_YET_VALID,
                FailureReason.ISSUER_MISMATCH, FailureReason.AUDIENCE_MISMATCH, FailureReason.TENANT_MISMATCH)) {
            if (found.contains(preferred)) {
                return preferred;
            }
        }
        return FailureReason.INVALID_TOKEN;
    }

    private static FailureReason reasonOfError(OAuth2Error error) {
        String code = error.getErrorCode();
        String description = error.getDescription() == null ? "" : error.getDescription();
        if (AUDIENCE_MISMATCH_CODE.equals(code)) {
            return FailureReason.AUDIENCE_MISMATCH;
        }
        if (TENANT_MISMATCH_CODE.equals(code)) {
            return FailureReason.TENANT_MISMATCH;
        }
        if (description.startsWith(EXPIRED_PREFIX)) {
            return FailureReason.EXPIRED;
        }
        if (description.startsWith(NOT_YET_VALID_PREFIX)) {
            return FailureReason.NOT_YET_VALID;
        }
        if (description.equals(ISSUER_DESCRIPTION)) {
            return FailureReason.ISSUER_MISMATCH;
        }
        return FailureReason.INVALID_TOKEN;
    }
}
