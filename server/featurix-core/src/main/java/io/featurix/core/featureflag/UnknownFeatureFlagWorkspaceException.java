package io.featurix.core.featureflag;

import io.featurix.core.exception.FeaturixDomainException;

import java.util.OptionalInt;

/**
 * Raised when the owning workspace, or a shared workspace, is not an existing workspace. The API reports it as
 * {@code UNKNOWN_WORKSPACE} on the field that named it: {@code workspaceId} for the owner, or
 * {@code sharedWorkspaces[i]} for a shared entry.
 */
public class UnknownFeatureFlagWorkspaceException extends FeaturixDomainException {

    private final String field;
    private final OptionalInt index;

    /**
     * Creates the exception for the owning workspace field.
     *
     * @param field the field that named the unknown workspace, such as {@code workspaceId}
     */
    public UnknownFeatureFlagWorkspaceException(String field) {
        this(field, OptionalInt.empty());
    }

    /**
     * Creates the exception for one entry of a list field.
     *
     * @param field the list field, such as {@code sharedWorkspaces}
     * @param index zero-based position of the unknown entry
     */
    public UnknownFeatureFlagWorkspaceException(String field, int index) {
        this(field, OptionalInt.of(index));
    }

    private UnknownFeatureFlagWorkspaceException(String field, OptionalInt index) {
        super("Workspace named by " + field + (index.isPresent() ? "[" + index.getAsInt() + "]" : "")
                + " does not exist");
        this.field = field;
        this.index = index;
    }

    /**
     * Returns the field that named the unknown workspace.
     *
     * @return field name
     */
    public String field() {
        return field;
    }

    /**
     * Returns the position of the unknown entry, when the field is a list.
     *
     * @return index, or empty for a single-valued field
     */
    public OptionalInt index() {
        return index;
    }
}
