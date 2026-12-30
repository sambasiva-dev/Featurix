package io.featurix.core.user;

import java.util.Objects;
import java.util.UUID;

import io.featurix.core.exception.FeaturixDomainException;

/**
 * Raised when a user identified by id does not exist.
 */
public class UserNotFoundException extends FeaturixDomainException {

    private final UUID userId;

    /**
     * Creates the exception for the missing user identifier.
     *
     * @param userId identifier that was not found
     */
    public UserNotFoundException(UUID userId) {
        super("User " + Objects.requireNonNull(userId, "userId") + " was not found");
        this.userId = userId;
    }

    /**
     * Returns the identifier that was not found.
     *
     * @return missing user identifier
     */
    public UUID userId() {
        return userId;
    }
}
