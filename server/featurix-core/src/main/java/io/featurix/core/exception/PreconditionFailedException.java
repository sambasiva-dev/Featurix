package io.featurix.core.exception;

import java.util.Objects;

/**
 * Raised when an optional {@code If-Match} precondition is malformed or does not match the current version. The
 * resource label names what the precondition concerned, so the client-facing text never names another resource.
 */
public class PreconditionFailedException extends FeaturixDomainException {

    private final String resource;

    /**
     * Creates the exception for one kind of resource.
     *
     * @param resource lower-case label of the resource, such as {@code environment} or {@code workflow}
     */
    public PreconditionFailedException(String resource) {
        super("If-Match precondition failed for " + Objects.requireNonNull(resource, "resource"));
        this.resource = resource;
    }

    /**
     * Returns the label of the resource whose precondition failed.
     *
     * @return lower-case resource label
     */
    public String resource() {
        return resource;
    }
}
