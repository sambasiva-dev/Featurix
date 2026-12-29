package io.featurix.core.role;

import java.util.Objects;
import java.util.UUID;

/**
 * One responsibility held on one environment. The environment is referred to by identifier; its name is the current
 * name at read time and takes no part in identity beyond ordering.
 *
 * @param responsibility the responsibility granted
 * @param environmentId identifier of the environment
 * @param environmentName current name of the environment
 */
public record RoleGrant(Responsibility responsibility, UUID environmentId, String environmentName) {

    /**
     * Checks that every value is present.
     *
     * @throws NullPointerException when a value is missing
     */
    public RoleGrant {
        Objects.requireNonNull(responsibility, "responsibility");
        Objects.requireNonNull(environmentId, "environmentId");
        Objects.requireNonNull(environmentName, "environmentName");
    }
}
