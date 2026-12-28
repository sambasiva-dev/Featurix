package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;

import io.featurix.AbstractApiIT.Response;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Sharing order and the share count limit through the host, with the share rows checked in the database. */
@Tag("integration")
class FeatureFlagSharingIT extends AbstractFeatureFlagIT {

    @Test
    void sharedWorkspacesAreReturnedInSubmittedOrder() {
        String payments = workspace("Payments team");
        String search = workspace("Search team");
        String billing = workspace("Billing team");

        Response created = createOk(flagBody("shared-order", payments, "BOOLEAN", BOOLEAN_VALUE,
                shares(search, billing), null));

        assertEquals(List.of(search, billing), sharedOf(created));
        assertEquals(List.of(search, billing), sharedOf(getFlag(created.id())));
    }

    @Test
    void exactlyFiftySharesAreStoredInPositionOrder() {
        String payments = workspace("Payments team");
        List<String> targets = new ArrayList<>();
        for (int index = 0; index < 50; index++) {
            targets.add(workspace(String.format("Team %02d", index)));
        }

        Response created = createOk(flagBody("fifty-shares", payments, "BOOLEAN", BOOLEAN_VALUE,
                shares(targets.toArray(String[]::new)), null));

        assertEquals(targets, sharedOf(created));
        String id = created.id();
        assertEquals(50L, scalar("SELECT count(*) FROM feature_flag_shares WHERE feature_flag_id = '" + id + "'"));
        assertEquals(49L, scalar("SELECT max(position)::bigint FROM feature_flag_shares WHERE feature_flag_id = '"
                + id + "'"));
    }

    @Test
    void fiftyOneSharesAreRefusedAndNothingIsWritten() {
        String payments = workspace("Payments team");
        List<String> targets = new ArrayList<>();
        for (int index = 0; index < 51; index++) {
            targets.add(workspace(String.format("Team %02d", index)));
        }

        Response refused = createFlag(flagBody("fifty-one", payments, "BOOLEAN", BOOLEAN_VALUE,
                shares(targets.toArray(String[]::new)), null));

        assertFieldError(refused, 400, "sharedWorkspaces", "INVALID_LENGTH");
        assertEquals(0L, scalar("SELECT count(*) FROM feature_flags"));
        assertEquals(0L, scalar("SELECT count(*) FROM feature_flag_shares"));
    }
}
