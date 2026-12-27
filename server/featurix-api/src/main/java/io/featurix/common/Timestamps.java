package io.featurix.common;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Reads the current time for resource timestamps.
 */
public final class Timestamps {

    private Timestamps() {
    }

    /**
     * Returns the current instant at the database's microsecond precision, so responses match later reads.
     *
     * @param clock clock supplying the time
     * @return current instant truncated to microseconds
     */
    public static Instant nowMicros(Clock clock) {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
