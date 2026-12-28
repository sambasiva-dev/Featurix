package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.featurix.AbstractApiIT.Response;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Type change and value normalisation through the host. */
@Tag("integration")
class FeatureFlagValueIT extends AbstractFeatureFlagIT {

    private static final String HEADER_VALUE = "{\"name\":\"X-Region\",\"value\":\"eu\"}";

    @Test
    void typeChangeWithMatchingValueIsStoredAndTheOldValueIsRefused() {
        String owner = workspace("Payments team");
        String headerFlag = createOk(flagBody("header-switch", owner, "BOOLEAN", BOOLEAN_VALUE)).id();

        Response changed = putFlag(headerFlag, flagBody("header-switch", owner, "HTTP-HEADER", HEADER_VALUE));

        assertEquals(200, changed.status());
        assertEquals("HTTP-HEADER", changed.text("type"));
        assertEquals(json(HEADER_VALUE), changed.body().path("value"));
        assertEquals("HTTP-HEADER", text("SELECT type FROM feature_flags WHERE id = '" + headerFlag + "'"));

        String scheduled = createOk(flagBody("scheduled-switch", owner, "BOOLEAN", BOOLEAN_VALUE)).id();

        Response refused = putFlag(scheduled, flagBody("scheduled-switch", owner, "SCHEDULED", BOOLEAN_VALUE));

        assertFieldError(refused, 400, "value", null);
        Response unchanged = getFlag(scheduled);
        assertEquals("BOOLEAN", unchanged.text("type"));
        assertEquals("\"1\"", unchanged.etag());
    }

    @Test
    void eachAcceptedValueShapeIsStoredAsItsNormalisedTree() {
        String owner = workspace("Payments team");
        String[][] cases = {
            {"bool-flag", "BOOLEAN", "{\"enabled\":false}", "{\"enabled\":false}"},
            {"role-flag", "ROLE-BASED", "{\"roles\":[\"ADMIN\",\"BETA_TESTER\",\"ADMIN\"]}",
                "{\"roles\":[\"ADMIN\",\"BETA_TESTER\"]}"},
            {"jwt-flag", "JWT-CLAIM", "{\"claims\":[{\"name\":\"tier\",\"value\":\"gold\"}]}",
                "{\"claims\":[{\"name\":\"tier\",\"value\":\"gold\"}]}"},
            {"header-flag", "HTTP-HEADER", HEADER_VALUE, HEADER_VALUE},
            {"body-flag", "REQUEST-BODY", "{\"expression\":\"$.plan == 'pro'\"}",
                "{\"expression\":\"$.plan == 'pro'\"}"},
            {"raw-flag", "REQUEST-BODY", "{\"expression\":\"(((\"}", "{\"expression\":\"(((\"}"},
            {"cron-flag", "SCHEDULED", "{\"cron\":\"0 9 * * 1-5\"}", "{\"cron\":\"0 9 * * 1-5\"}"},
            {"range-flag", "SCHEDULED", "{\"cron\":\"0 9-17/2 * * *\"}", "{\"cron\":\"0 9-17/2 * * *\"}"},
        };

        for (String[] testCase : cases) {
            Response created = createFlag(flagBody(testCase[0], owner, testCase[1], testCase[2]));
            assertEquals(201, created.status(), () -> testCase[0] + " was not created: " + created.body());
            assertEquals(json(testCase[3]), created.body().path("value"), testCase[0]);

            Response fetched = getFlag(created.id());
            assertEquals(200, fetched.status());
            assertEquals(json(testCase[3]), fetched.body().path("value"), testCase[0]);
        }
    }
}
