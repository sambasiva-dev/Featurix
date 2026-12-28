package io.featurix.core.featureflag;

import io.featurix.core.exception.FeaturixDomainException;

import java.util.Objects;
import java.util.UUID;

/**
 * Raised when a create or update would give a workspace a second feature flag with a stored name it already sees,
 * either as the owner or through a share. The detail names both the stored flag name and the workspace identifier,
 * and nothing is changed.
 */
public class FeatureFlagNameClashException extends FeaturixDomainException {

    private final String name;
    private final UUID workspaceId;

    /**
     * Creates the exception.
     *
     * @param name the stored, uppercase flag name that clashes
     * @param workspaceId the workspace whose view would hold the name twice
     */
    public FeatureFlagNameClashException(String name, UUID workspaceId) {
        super("Feature flag name " + Objects.requireNonNull(name, "name")
                + " is already visible in workspace " + Objects.requireNonNull(workspaceId, "workspaceId"));
        this.name = name;
        this.workspaceId = workspaceId;
    }

    /**
     * Returns the stored name that clashes.
     *
     * @return stored feature flag name
     */
    public String name() {
        return name;
    }

    /**
     * Returns the workspace whose view would hold the name twice.
     *
     * @return workspace identifier
     */
    public UUID workspaceId() {
        return workspaceId;
    }
}
