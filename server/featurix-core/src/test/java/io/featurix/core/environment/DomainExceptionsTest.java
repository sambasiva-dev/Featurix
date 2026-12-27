package io.featurix.core.environment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import io.featurix.core.exception.FeaturixDomainException;
import io.featurix.core.exception.PreconditionFailedException;
import org.junit.jupiter.api.Test;

class DomainExceptionsTest {

    private static final UUID MISSING_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

    @Test
    void environmentNotFoundCarriesIdAndMessage() {
        EnvironmentNotFoundException exception = new EnvironmentNotFoundException(MISSING_ID);

        assertInstanceOf(FeaturixDomainException.class, exception);
        assertInstanceOf(RuntimeException.class, exception);
        assertEquals(MISSING_ID, exception.environmentId());
        assertEquals("Environment " + MISSING_ID + " was not found", exception.getMessage());
        assertNull(exception.getCause());
    }

    @Test
    void environmentNotFoundRejectsNullId() {
        assertThrows(NullPointerException.class, () -> new EnvironmentNotFoundException(null));
    }

    @Test
    void duplicateEnvironmentNameCarriesNameAndMessage() {
        DuplicateEnvironmentNameException exception = new DuplicateEnvironmentNameException("Dev");

        assertInstanceOf(FeaturixDomainException.class, exception);
        assertEquals("Dev", exception.name());
        assertEquals("Environment name already exists: Dev", exception.getMessage());
        assertNull(exception.getCause());
    }

    @Test
    void duplicateEnvironmentNameRejectsNullName() {
        assertThrows(NullPointerException.class, () -> new DuplicateEnvironmentNameException(null));
    }

    @Test
    void preconditionFailedIsTypedDomainExceptionNamingItsResource() {
        PreconditionFailedException exception = new PreconditionFailedException("environment");

        assertInstanceOf(FeaturixDomainException.class, exception);
        assertTrue(exception.getMessage().contains("If-Match"));
        assertEquals("environment", exception.resource());
        assertNull(exception.getCause());
    }

    @Test
    void preconditionFailedRejectsNullResource() {
        assertThrows(NullPointerException.class, () -> new PreconditionFailedException(null));
    }
}
