package io.featurix.core.environment;

import io.featurix.core.exception.FeaturixDomainException;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Raised when an environment cannot be deleted because one or more workflows still include it. The workflow names
 * are carried so the refusal can say which workflows to change first.
 */
public class EnvironmentInUseException extends FeaturixDomainException {

    private final UUID environmentId;
    private final List<String> workflowNames;

    /**
     * Creates the exception.
     *
     * @param environmentId environment that is still in use
     * @param workflowNames names of the workflows that include it, ordered by name
     */
    public EnvironmentInUseException(UUID environmentId, List<String> workflowNames) {
        super("Environment " + Objects.requireNonNull(environmentId, "environmentId") + " is used by workflows");
        this.environmentId = environmentId;
        this.workflowNames = List.copyOf(workflowNames);
    }

    /**
     * Returns the environment that is still in use.
     *
     * @return environment identifier
     */
    public UUID environmentId() {
        return environmentId;
    }

    /**
     * Returns the names of the workflows that include the environment.
     *
     * @return workflow names ordered by name
     */
    public List<String> workflowNames() {
        return workflowNames;
    }
}
