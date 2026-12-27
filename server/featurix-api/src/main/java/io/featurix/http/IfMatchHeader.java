package io.featurix.http;

import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * Parses the optional {@code If-Match} header used for optimistic concurrency. Only an exact quoted decimal version
 * such as {@code "3"} is accepted; anything else is malformed and raises the caller's exception.
 */
public final class IfMatchHeader {

    private static final Pattern IF_MATCH_PATTERN = Pattern.compile("^\"([0-9]+)\"$");

    private IfMatchHeader() {
    }

    /**
     * Parses the header into the expected version.
     *
     * @param ifMatch raw header value, or {@code null} when the header is absent
     * @param malformed supplies the exception thrown for a malformed value
     * @return expected version, or {@code null} when the header is absent
     * @throws RuntimeException the supplied exception when the value is malformed
     */
    @Nullable
    public static Long parseVersion(@Nullable String ifMatch, Supplier<? extends RuntimeException> malformed) {
        if (ifMatch == null) {
            return null;
        }
        Matcher matcher = IF_MATCH_PATTERN.matcher(ifMatch);
        if (!matcher.matches()) {
            throw malformed.get();
        }
        try {
            return Long.parseLong(matcher.group(1));
        } catch (NumberFormatException exception) {
            throw malformed.get();
        }
    }
}
