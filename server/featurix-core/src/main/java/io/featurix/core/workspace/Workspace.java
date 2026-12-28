package io.featurix.core.workspace;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Framework-free representation of a workspace: a named group of feature toggles with a default workflow. The record
 * exists only when it meets {@link WorkspaceRules}: a valid name and a valid description. Whether the name is reserved
 * or the workspace is Global is decided by the service, because the same record shape holds Global too.
 *
 * @param id unique workspace identifier
 * @param name display name, unique ignoring case
 * @param description required description
 * @param defaultWorkflow the default workflow, with its current name
 * @param createdAt creation timestamp
 * @param updatedAt last modification timestamp
 * @param version optimistic concurrency version backing the ETag
 */
public record Workspace(
        UUID id,
        String name,
        String description,
        DefaultWorkflow defaultWorkflow,
        Instant createdAt,
        Instant updatedAt,
        long version) {

    /**
     * Checks the invariants.
     *
     * @throws IllegalArgumentException when a value breaks a workspace rule
     * @throws NullPointerException when a required value is missing
     */
    public Workspace {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(defaultWorkflow, "defaultWorkflow");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
        if (!WorkspaceRules.isValidName(name)) {
            throw new IllegalArgumentException("Workspace name breaks the naming rules");
        }
        if (!WorkspaceRules.isValidDescription(description)) {
            throw new IllegalArgumentException("Workspace description breaks the description rules");
        }
    }
}
