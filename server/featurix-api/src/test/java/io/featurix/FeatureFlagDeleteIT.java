package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.featurix.AbstractApiIT.Response;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Feature flag deletion is not offered: the endpoint answers 405 and the stored flag does not change. */
@Tag("integration")
class FeatureFlagDeleteIT extends AbstractFeatureFlagIT {

    @Test
    void deleteAnExistingFlagReturnsMethodNotAllowedAndLeavesTheRowUnchanged() {
        String owner = workspace("Payments team");
        String id = createOk(flagBody("payments-api", owner, "BOOLEAN", BOOLEAN_VALUE)).id();
        Response before = getFlag(id);

        Response deleted = deleteFlag(id);

        assertEquals(405, deleted.status());
        assertEquals(before.body(), getFlag(id).body());
        assertEquals("\"1\"", getFlag(id).etag());
        assertEquals(1L, scalar("SELECT count(*) FROM feature_flags WHERE id = '" + id + "'"));
    }
}
