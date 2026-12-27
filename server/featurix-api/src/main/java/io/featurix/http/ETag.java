package io.featurix.http;

/**
 * Formats the {@code ETag} header value for a resource version, the counterpart of {@link IfMatchHeader}.
 */
public final class ETag {

    private ETag() {
    }

    /**
     * Formats a version as a quoted decimal entity tag, such as {@code "3"}.
     *
     * @param version resource version
     * @return quoted entity tag
     */
    public static String of(long version) {
        return "\"" + version + "\"";
    }
}
