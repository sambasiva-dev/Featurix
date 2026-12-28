package io.featurix.core.featureflag;

import io.featurix.core.exception.FeaturixDomainException;

/**
 * Raised when one entry of {@code sharedWorkspaces} breaks a sharing rule. Only the first broken entry is carried; the
 * API reports it on the field {@code sharedWorkspaces[index]}.
 */
public class FeatureFlagSharingException extends FeaturixDomainException {

    /** The sharing rules an entry can break. */
    public enum Code {
        /** The entry names the owning workspace. */
        SHARED_WITH_OWNER,
        /** The entry repeats an earlier workspace in the same list. */
        DUPLICATE,
        /** The entry names the Global workspace. */
        GLOBAL_NOT_SHAREABLE
    }

    private final int index;
    private final Code code;

    /**
     * Creates the exception.
     *
     * @param index zero-based position of the broken entry in {@code sharedWorkspaces}
     * @param code the rule the entry breaks
     */
    public FeatureFlagSharingException(int index, Code code) {
        super("Shared workspace at index " + index + " breaks a sharing rule: " + code);
        if (index < 0) {
            throw new IllegalArgumentException("index must not be negative");
        }
        this.index = index;
        this.code = code;
    }

    /**
     * Returns the zero-based position of the broken entry.
     *
     * @return index in {@code sharedWorkspaces}
     */
    public int index() {
        return index;
    }

    /**
     * Returns the rule the entry breaks.
     *
     * @return sharing rule code
     */
    public Code code() {
        return code;
    }
}
