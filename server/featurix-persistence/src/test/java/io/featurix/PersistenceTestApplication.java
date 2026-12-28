package io.featurix;

import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;

/**
 * Minimal Spring Boot configuration for persistence integration tests.
 *
 * <p>It lives in the root package {@code io.featurix} on purpose: Spring Boot's auto-configuration package, which
 * decides where R2DBC repositories and entities are discovered, is the package of this class. In
 * {@code io.featurix.environment} the workflow and workspace repositories would not be found.
 */
@SpringBootConfiguration
@EnableAutoConfiguration
public class PersistenceTestApplication {
}
