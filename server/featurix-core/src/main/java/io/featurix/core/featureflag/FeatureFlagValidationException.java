package io.featurix.core.featureflag;

import io.featurix.core.exception.FeaturixDomainException;

import java.util.List;

/**
 * Raised when a feature flag request breaks one or more field rules. Every offending field is reported, in the order
 * the rules found them, so the API can return them as field errors. Nothing is stored when this is raised.
 */
public class FeatureFlagValidationException extends FeaturixDomainException {

    private final List<FieldViolation> violations;

    /**
     * Creates the exception.
     *
     * @param violations one entry per broken rule; must not be empty
     */
    public FeatureFlagValidationException(List<FieldViolation> violations) {
        super("Feature flag breaks the validation rules");
        if (violations.isEmpty()) {
            throw new IllegalArgumentException("violations must not be empty");
        }
        this.violations = List.copyOf(violations);
    }

    /**
     * Returns the broken rules.
     *
     * @return field violations in discovery order
     */
    public List<FieldViolation> violations() {
        return violations;
    }
}
