package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.featurix.AbstractApiIT.Response;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** An environment that feature flags live in cannot be deleted, and the refusal names the flags. */
@Tag("integration")
class EnvironmentFlagInUseIT extends AbstractFeatureFlagIT {

    @Test
    @DisplayName("UAC-ENV-07 and 08 the refusal names each flag with its owning workspace and changes nothing")
    void theRefusalNamesTheFlags() {
        String scratch = createEnvironment("Scratch");
        String payments = workspace("Payments team");
        String search = workspace("Search team");
        createOk(flagBodyIn("payments-api", DESCRIPTION, payments, scratch, "BOOLEAN", BOOLEAN_VALUE, null, null));
        createOk(flagBodyIn("payments-api", DESCRIPTION, search, scratch, "BOOLEAN", BOOLEAN_VALUE, null, null));
        long flags = scalar("SELECT count(*) FROM feature_flags");

        Response refused = delete(scratch);

        assertProblem(refused, 409, "/api/v1/environments/" + scratch);
        String detail = refused.text("detail");
        assertTrue(detail.contains("PAYMENTS-API (Payments team)"), detail);
        assertTrue(detail.contains("PAYMENTS-API (Search team)"), detail);
        assertEquals(200, get("/api/v1/environments/" + scratch).status());
        assertEquals(flags, scalar("SELECT count(*) FROM feature_flags"));
    }

    @Test
    @DisplayName("UAC-ENV-09 an environment with no flag and no workflow is deleted")
    void anUnusedEnvironmentIsDeleted() {
        String scratch = createEnvironment("Scratch");

        assertEquals(204, delete(scratch).status());
    }

    @Test
    @DisplayName("UAC-ENV-10 a refusal names workflows and flags together")
    void workflowsAndFlagsTogether() {
        String payments = workspace("Payments team");
        createOk(flagBody("payments-api", payments, "BOOLEAN", BOOLEAN_VALUE));

        Response refused = delete(devId);

        assertEquals(409, refused.status());
        String detail = refused.text("detail");
        assertTrue(detail.contains("workflows"), detail);
        assertTrue(detail.contains("PAYMENTS-API (Payments team)"), detail);
    }
}
