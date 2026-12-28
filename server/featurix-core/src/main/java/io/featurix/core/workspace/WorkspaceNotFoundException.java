package io.featurix.core.workspace;

import io.featurix.core.exception.FeaturixDomainException;

import java.util.Objects;
import java.util.UUID;

/**
 * Raised when a workspace identified by id does not exist.
 */
public class WorkspaceNotFoundException extends FeaturixDomainException {

    private final UUID workspaceId;

    /**
     * Creates the exception for the missing workspace identifier.
     *
     * @param workspaceId identifier that was not found
     */
    public WorkspaceNotFoundException(UUID workspaceId) {
        super("Workspace " + Objects.requireNonNull(workspaceId, "workspaceId") + " was not found");
        this.workspaceId = workspaceId;
    }

    /**
     * Returns the identifier that was not found.
     *
     * @return missing workspace identifier
     */
    public UUID workspaceId() {
        return workspaceId;
    }
}
