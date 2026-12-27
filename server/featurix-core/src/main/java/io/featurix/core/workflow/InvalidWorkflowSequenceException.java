package io.featurix.core.workflow;

import io.featurix.core.exception.FeaturixDomainException;

import java.util.List;

/**
 * Raised when a workflow's environment sequence repeats an environment or names one that does not exist. Every
 * offending entry is reported.
 */
public class InvalidWorkflowSequenceException extends FeaturixDomainException {

    private final List<WorkflowSequenceIssue> issues;

    /**
     * Creates the exception.
     *
     * @param issues one issue per offending entry, in sequence order
     */
    public InvalidWorkflowSequenceException(List<WorkflowSequenceIssue> issues) {
        super("Workflow environment sequence is invalid");
        this.issues = List.copyOf(issues);
    }

    /**
     * Returns the offending entries.
     *
     * @return issues in sequence order
     */
    public List<WorkflowSequenceIssue> issues() {
        return issues;
    }
}
