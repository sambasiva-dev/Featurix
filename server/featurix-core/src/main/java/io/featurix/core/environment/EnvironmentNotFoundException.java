package io.featurix.core.environment;

import io.featurix.core.exception.FeaturixDomainException;

import java.util.Objects;
import java.util.UUID;

/**
 * Raised when an environment identified by id does not exist.
 */
public class EnvironmentNotFoundException extends FeaturixDomainException {

    private final UUID environmentId;

    /**
     * Creates the exception for the missing environment identifier.
     *
     * @param environmentId identifier that was not found
     */
    public EnvironmentNotFoundException(UUID environmentId) {
        super("Environment " + Objects.requireNonNull(environmentId, "environmentId") + " was not found");
        this.environmentId = environmentId;
    }

    /**
     * Returns the identifier that was not found.
     *
     * @return missing environment identifier
     */
    public UUID environmentId() {
        return environmentId;
    }
}
