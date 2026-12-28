package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import io.featurix.AbstractApiIT.Response;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The list endpoint through the host: owned and shared flags, the name filter, the Global default and the empty case. */
@Tag("integration")
class FeatureFlagListIT extends AbstractFeatureFlagIT {

    @Test
    void filterReturnsOwnedAndSharedFlagsInNameOrderAndNotOthers() {
        String payments = workspace("Payments team");
        String search = workspace("Search team");
        createOk(flagBody("PAY-API", payments, "BOOLEAN", BOOLEAN_VALUE));
        createOk(flagBody("shared-toggle", search, "BOOLEAN", BOOLEAN_VALUE, shares(payments), null));
        createOk(flagBody("search-only", search, "BOOLEAN", BOOLEAN_VALUE));

        Response list = listFlags("Payments team");

        assertEquals(200, list.status());
        assertEquals(List.of("PAY-API", "SHARED-TOGGLE"), namesOf(list));
    }

    @Test
    void filterMatchesTheWorkspaceNameIgnoringCase() {
        String payments = workspace("Payments team");
        String search = workspace("Search team");
        createOk(flagBody("pay-api", payments, "BOOLEAN", BOOLEAN_VALUE));
        createOk(flagBody("shared-toggle", search, "BOOLEAN", BOOLEAN_VALUE, shares(payments), null));

        Response exact = listFlags("Payments team");
        Response upper = listFlags("PAYMENTS TEAM");

        assertEquals(200, upper.status());
        assertEquals(exact.body(), upper.body());
    }

    @Test
    void withoutFilterOnlyGlobalOwnedFlagsAreListed() {
        String payments = workspace("Payments team");
        createOk(flagBody("core-toggle", GLOBAL_ID, "BOOLEAN", BOOLEAN_VALUE));
        createOk(flagBody("pay-api", payments, "BOOLEAN", BOOLEAN_VALUE));

        Response list = listFlags(null);

        assertEquals(200, list.status());
        assertEquals(List.of("CORE-TOGGLE"), namesOf(list));
    }

    @Test
    void freshSystemListsAnEmptyArray() {
        Response list = listFlags(null);

        assertEquals(200, list.status());
        assertEquals(0, list.body().size());
        assertEquals(json("[]"), list.body());
    }
}
