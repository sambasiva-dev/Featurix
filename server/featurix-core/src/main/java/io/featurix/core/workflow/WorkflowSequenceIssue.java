package io.featurix.core.workflow;

/**
 * One problem with an entry of a workflow's environment sequence.
 *
 * @param index zero-based position of the offending entry
 * @param code what is wrong with it
 */
public record WorkflowSequenceIssue(int index, Code code) {

    /** Kinds of sequence problem. */
    public enum Code {
        /** The environment was already listed earlier in the sequence. */
        DUPLICATE,
        /** No environment with this identifier exists. */
        UNKNOWN_ENVIRONMENT
    }
}
