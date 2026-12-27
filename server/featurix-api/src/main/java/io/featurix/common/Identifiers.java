package io.featurix.common;

import java.util.UUID;

import com.fasterxml.uuid.Generators;
import com.fasterxml.uuid.NoArgGenerator;

/**
 * Creates resource identifiers. Identifiers are time-ordered UUIDv7 values, increasing within one process.
 */
public final class Identifiers {

    private static final NoArgGenerator GENERATOR = Generators.timeBasedEpochGenerator();

    private Identifiers() {
    }

    /**
     * Returns a new resource identifier.
     *
     * @return time-ordered UUID
     */
    public static UUID newId() {
        return GENERATOR.generate();
    }
}
