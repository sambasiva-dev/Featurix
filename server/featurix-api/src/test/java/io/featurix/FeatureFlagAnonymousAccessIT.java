package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.featurix.AbstractApiIT.Response;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Proves that the feature flag endpoints answer without credentials. This is the accepted risk of the change: the API
 * has no authentication yet. These tests are meant to change when authentication lands.
 */
@Tag("integration")
class FeatureFlagAnonymousAccessIT extends AbstractFeatureFlagIT {

    @Test
    void listWithoutAuthorizationReturnsOk() {
        Response list = listFlags(null);

        assertEquals(200, list.status());
        assertTrue(list.body().isArray());
    }

    @Test
    void createWithoutAuthorizationReturnsCreated() {
        String owner = workspace("Payments team");

        Response created = createFlag(flagBody("payments-api", owner, "BOOLEAN", BOOLEAN_VALUE));

        assertEquals(201, created.status());
        assertEquals("PAYMENTS-API", created.text("name"));
    }
}
