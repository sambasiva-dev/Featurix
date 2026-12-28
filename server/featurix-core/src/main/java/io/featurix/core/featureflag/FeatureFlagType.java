package io.featurix.core.featureflag;

import org.jspecify.annotations.Nullable;

import java.util.Optional;

/**
 * The kinds of feature flag value. Each kind has its own value shape, checked by {@link FeatureFlagValue}.
 */
public enum FeatureFlagType {

    /** A plain on or off value. */
    BOOLEAN("BOOLEAN"),

    /** Enabled for listed roles. */
    ROLE_BASED("ROLE-BASED"),

    /** Enabled for listed users. */
    USER_BASED("USER-BASED"),

    /** Enabled for listed JWT claim name and value pairs. */
    JWT_CLAIM("JWT-CLAIM"),

    /** Enabled for a request header name and value pair. */
    HTTP_HEADER("HTTP-HEADER"),

    /** Enabled by a JSON expression over the request body. */
    REQUEST_BODY("REQUEST-BODY"),

    /** Enabled on a Unix cron schedule in UTC. */
    SCHEDULED("SCHEDULED");

    private final String wireName;

    FeatureFlagType(String wireName) {
        this.wireName = wireName;
    }

    /**
     * Returns the name used in requests and responses.
     *
     * @return wire name, such as {@code ROLE-BASED}
     */
    public String wireName() {
        return wireName;
    }

    /**
     * Finds the type for a wire name. Matching is exact: {@code boolean} is not {@code BOOLEAN}.
     *
     * @param name wire name, may be {@code null}
     * @return the matching type, or empty when no type has that name
     */
    public static Optional<FeatureFlagType> fromWireName(@Nullable String name) {
        for (FeatureFlagType type : values()) {
            if (type.wireName.equals(name)) {
                return Optional.of(type);
            }
        }
        return Optional.empty();
    }
}
