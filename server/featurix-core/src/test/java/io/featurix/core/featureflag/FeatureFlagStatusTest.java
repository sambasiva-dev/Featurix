package io.featurix.core.featureflag;

import static io.featurix.core.featureflag.FeatureFlagRequests.acceptedBody;
import static io.featurix.core.featureflag.FeatureFlagRequests.assertFieldCode;
import static io.featurix.core.featureflag.FeatureFlagRequests.booleanBody;
import static io.featurix.core.featureflag.FeatureFlagRequests.rejectedBody;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class FeatureFlagStatusTest {

    @Test
    void absentStatusDefaultsToFalse() {
        assertEquals(false, acceptedBody(booleanBody("")).status());
    }

    @Test
    void trueStatusIsKept() {
        assertEquals(true, acceptedBody(booleanBody(",\"status\":true")).status());
    }

    @Test
    void nonBooleanStatusIsRejectedOnStatus() {
        assertFieldCode(rejectedBody(booleanBody(",\"status\":\"yes\"")), "status", FieldViolation.INVALID);
    }

    @Test
    void nullStatusIsRejectedOnStatus() {
        assertFieldCode(rejectedBody(booleanBody(",\"status\":null")), "status", FieldViolation.INVALID);
    }
}
