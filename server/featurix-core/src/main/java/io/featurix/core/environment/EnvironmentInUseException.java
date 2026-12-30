package io.featurix.core.environment;

import io.featurix.core.exception.FeaturixDomainException;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Raised when an environment cannot be deleted because workflows still include it or feature flags still live in it.
 * The names are carried so the refusal can say what to change first: workflow names, and feature flag names each
 * qualified by the workspace that owns the flag, such as {@code PAYMENTS-API (Payments team)}.
 */
public class EnvironmentInUseException extends FeaturixDomainException {

    private final UUID environmentId;
    private final List<String> workflowNames;
    private final List<String> flagNames;

    /**
     * Creates the exception.
     *
     * @param environmentId environment that is still in use
     * @param workflowNames names of the workflows that include it, ordered by name
     */
    public EnvironmentInUseException(UUID environmentId, List<String> workflowNames) {
        this(environmentId, workflowNames, List.of());
    }

    /**
     * Creates the exception for workflows and feature flags together.
     *
     * @param environmentId environment that is still in use
     * @param workflowNames names of the workflows that include it, ordered by name; may be empty
     * @param flagNames qualified names of the feature flags that live in it, ordered by name; may be empty
     */
    public EnvironmentInUseException(UUID environmentId, List<String> workflowNames, List<String> flagNames) {
        super("Environment " + Objects.requireNonNull(environmentId, "environmentId") + " is in use");
        this.environmentId = environmentId;
        this.workflowNames = List.copyOf(workflowNames);
        this.flagNames = List.copyOf(flagNames);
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

    /**
     * Returns the qualified names of the feature flags that live in the environment.
     *
     * @return flag names as {@code NAME (Workspace)}, ordered by name; empty when only workflows block
     */
    public List<String> flagNames() {
        return flagNames;
    }
}
