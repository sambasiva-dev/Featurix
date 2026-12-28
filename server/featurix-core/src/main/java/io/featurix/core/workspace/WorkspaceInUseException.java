package io.featurix.core.workspace;

import io.featurix.core.exception.FeaturixDomainException;

import java.util.List;
import java.util.Objects;

/**
 * Raised when a workspace cannot be deleted because one or more feature flags still use it, as the owner or as a
 * shared-in workspace. The flag names are carried so the refusal can say which flags to change first. The exception
 * carries strings only: the identifier as text and the stored flag names.
 */
public class WorkspaceInUseException extends FeaturixDomainException {

    private final String workspaceId;
    private final List<String> flagNames;


    /**
     * Creates the exception.
     *
     * @param workspaceId identifier of the workspace that is still in use, as text
     * @param flagNames stored names of every feature flag that owns or is shared into the workspace, in the order
     *     they should be reported
     */
    public WorkspaceInUseException(String workspaceId, List<String> flagNames) {
        super("Workspace " + Objects.requireNonNull(workspaceId, "workspaceId")
                + " is used by feature flags: " + String.join(", ", Objects.requireNonNull(flagNames, "flagNames")));
        this.workspaceId = workspaceId;
        this.flagNames = List.copyOf(flagNames);
    }

    /**
     * Returns the identifier of the workspace that is still in use.
     *
     * @return workspace identifier as text
     */
    public String workspaceId() {
        return workspaceId;
    }

    /**
     * Returns the stored names of the feature flags that use the workspace.
     *
     * @return flag names in the order they were reported
     */
    public List<String> flagNames() {
        return flagNames;
    }
}
