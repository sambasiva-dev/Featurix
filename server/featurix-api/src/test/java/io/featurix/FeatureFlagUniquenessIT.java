package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import io.featurix.AbstractApiIT.Response;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The visible-name rule through the host: a workspace sees each stored name at most once, counting flags it owns and
 * flags shared into it. Each refused write is checked to change nothing.
 */
@Tag("integration")
class FeatureFlagUniquenessIT extends AbstractFeatureFlagIT {

    private static final String PAYMENTS_API = "PAYMENTS-API";

    @Test
    void sameNameInTheSameWorkspaceIsRefusedAndOnlyTheOriginalExists() {
        String payments = workspace("Payments team");
        String original = createOk(flagBody("PAYMENTS-API", payments, "BOOLEAN", BOOLEAN_VALUE)).id();

        Response clash = createFlag(flagBody("payments-api", payments, "BOOLEAN", BOOLEAN_VALUE));

        assertProblem(clash, 409, "/api/v1/features");
        assertEquals(1L, scalar("SELECT count(*) FROM feature_flags WHERE workspace_id = '" + payments + "'"));
        assertEquals(original, getFlag(original).id());
    }

    @Test
    void sameNameOwnedInTheSameWorkspaceIsRefusedAndTheListShowsOnlyTheOriginal() {
        String payments = workspace("Payments team");
        createOk(flagBody("PAYMENTS-API", payments, "BOOLEAN", BOOLEAN_VALUE));

        Response clash = createFlag(flagBody("payments-api", payments, "BOOLEAN", BOOLEAN_VALUE));

        assertProblem(clash, 409, "/api/v1/features");
        assertEquals(List.of(PAYMENTS_API), namesOf(listFlags("Payments team")));
    }

    @Test
    void createIntoAWorkspaceThatIsSharedTheNameIsRefusedAndSearchSeesOnlyTheShare() {
        String payments = workspace("Payments team");
        String search = workspace("Search team");
        createOk(flagBody("PAYMENTS-API", payments, "BOOLEAN", BOOLEAN_VALUE, shares(search), null));

        Response clash = createFlag(flagBody("payments-api", search, "BOOLEAN", BOOLEAN_VALUE));

        assertProblem(clash, 409, "/api/v1/features");
        assertEquals(List.of(PAYMENTS_API), namesOf(listFlags("Search team")));
        assertEquals(0L, scalar("SELECT count(*) FROM feature_flags WHERE workspace_id = '" + search + "'"));
    }

    @Test
    void shareIntoATargetThatOwnsTheNameIsRefusedAndTheFlagIsUnchanged() {
        String payments = workspace("Payments team");
        String billing = workspace("Billing team");
        createOk(flagBody("rate-limit", payments, "BOOLEAN", BOOLEAN_VALUE));
        String billingFlag = createOk(flagBody("rate-limit", billing, "BOOLEAN", BOOLEAN_VALUE)).id();

        Response share = putFlag(billingFlag, flagBody("rate-limit", billing, "BOOLEAN", BOOLEAN_VALUE,
                shares(payments), null));

        assertProblem(share, 409, "/api/v1/features/" + billingFlag);
        Response unchanged = getFlag(billingFlag);
        assertEquals(List.of(), sharedOf(unchanged));
        assertEquals("\"1\"", unchanged.etag());
    }

    @Test
    void shareIntoATargetThatIsAlreadySharedTheNameIsRefusedAndTheFlagIsUnchanged() {
        String payments = workspace("Payments team");
        String search = workspace("Search team");
        String billing = workspace("Billing team");
        createOk(flagBody("rate-limit", payments, "BOOLEAN", BOOLEAN_VALUE, shares(search), null));
        String billingFlag = createOk(flagBody("rate-limit", billing, "BOOLEAN", BOOLEAN_VALUE)).id();

        Response share = putFlag(billingFlag, flagBody("rate-limit", billing, "BOOLEAN", BOOLEAN_VALUE,
                shares(search), null));

        assertProblem(share, 409, "/api/v1/features/" + billingFlag);
        Response unchanged = getFlag(billingFlag);
        assertEquals(List.of(), sharedOf(unchanged));
        assertEquals("\"1\"", unchanged.etag());
    }

    @Test
    void shareOfAFlagIntoAWorkspaceThatOwnsTheSameNameIsRefusedOnTheOwnerSide() {
        String payments = workspace("Payments team");
        String search = workspace("Search team");
        String paymentsFlag = createOk(flagBody(PAYMENTS_API, payments, "BOOLEAN", BOOLEAN_VALUE)).id();
        createOk(flagBody(PAYMENTS_API, search, "BOOLEAN", BOOLEAN_VALUE));

        Response share = putFlag(paymentsFlag, flagBody(PAYMENTS_API, payments, "BOOLEAN", BOOLEAN_VALUE,
                shares(search), null));

        assertProblem(share, 409, "/api/v1/features/" + paymentsFlag);
        Response unchanged = getFlag(paymentsFlag);
        assertEquals(List.of(), sharedOf(unchanged));
        assertEquals("\"1\"", unchanged.etag());
    }

    @Test
    void ownerChangeIntoAWorkspaceSharedTheNameIsRefusedAndTheOwnerIsUnchanged() {
        String payments = workspace("Payments team");
        String search = workspace("Search team");
        String billing = workspace("Billing team");
        createOk(flagBody("core-switch", payments, "BOOLEAN", BOOLEAN_VALUE, shares(search), null));
        String billingFlag = createOk(flagBody("core-switch", billing, "BOOLEAN", BOOLEAN_VALUE)).id();

        Response move = putFlag(billingFlag, flagBody("core-switch", search, "BOOLEAN", BOOLEAN_VALUE));

        assertProblem(move, 409, "/api/v1/features/" + billingFlag);
        Response unchanged = getFlag(billingFlag);
        assertEquals(billing, unchanged.text("workspaceId"));
        assertEquals("\"1\"", unchanged.etag());
    }

    @Test
    void renameToANameHeldBySharedTargetIsRefusedAndTheNameIsUnchanged() {
        String payments = workspace("Payments team");
        String search = workspace("Search team");
        String billing = workspace("Billing team");
        createOk(flagBody(PAYMENTS_API, payments, "BOOLEAN", BOOLEAN_VALUE, shares(billing), null));
        String orders = createOk(flagBody("ORDERS", search, "BOOLEAN", BOOLEAN_VALUE, shares(billing), null)).id();

        Response rename = putFlag(orders, flagBody("payments-api", search, "BOOLEAN", BOOLEAN_VALUE,
                shares(billing), null));

        assertProblem(rename, 409, "/api/v1/features/" + orders);
        Response unchanged = getFlag(orders);
        assertEquals("ORDERS", unchanged.text("name"));
        assertEquals("\"1\"", unchanged.etag());
    }

    @Test
    void repeatedShareInAnUpdateIsRefusedWith400AndNothingChanges() {
        String payments = workspace("Payments team");
        String search = workspace("Search team");
        String flag = createOk(flagBody("rate-limit", payments, "BOOLEAN", BOOLEAN_VALUE, shares(search), null)).id();

        Response repeated = putFlag(flag, flagBody("rate-limit", payments, "BOOLEAN", BOOLEAN_VALUE,
                shares(search, search), null));

        assertFieldError(repeated, 400, "sharedWorkspaces[1]", "DUPLICATE");
        Response unchanged = getFlag(flag);
        assertEquals(List.of(search), sharedOf(unchanged));
        assertEquals("\"1\"", unchanged.etag());
    }

    @Test
    void keptShareUnchangedInAnUpdateReturnsOkAndEtagTwo() {
        String payments = workspace("Payments team");
        String search = workspace("Search team");
        String flag = createOk(flagBody("rate-limit", payments, "BOOLEAN", BOOLEAN_VALUE, shares(search), null)).id();

        Response updated = putFlag(flag, flagBody("rate-limit", payments, "BOOLEAN", BOOLEAN_VALUE, shares(search),
                null), "\"1\"");

        assertEquals(200, updated.status());
        assertEquals("\"2\"", updated.etag());
        assertEquals(List.of(search), sharedOf(updated));
    }

    @Test
    void sameNameInAnotherWorkspaceIsAcceptedEvenWhenTheFirstIsSharedElsewhere() {
        String payments = workspace("Payments team");
        String search = workspace("Search team");
        String billing = workspace("Billing team");
        createOk(flagBody(PAYMENTS_API, payments, "BOOLEAN", BOOLEAN_VALUE, shares(search), null));

        Response created = createOk(flagBody("payments-api", billing, "BOOLEAN", BOOLEAN_VALUE));

        assertEquals(PAYMENTS_API, created.text("name"));
        assertEquals(List.of(PAYMENTS_API), namesOf(listFlags("Billing team")));
    }

    @Test
    void ownerChangeRefusingAKeptShareToTheNewOwnerKeepsOwnerSharesAndEtag() {
        String payments = workspace("Payments team");
        String search = workspace("Search team");
        String flag = createOk(flagBody("pay-api", payments, "BOOLEAN", BOOLEAN_VALUE, shares(search), null)).id();

        Response move = putFlag(flag, flagBody("pay-api", search, "BOOLEAN", BOOLEAN_VALUE, shares(search), null));

        assertFieldError(move, 400, "sharedWorkspaces[0]", "SHARED_WITH_OWNER");
        Response unchanged = getFlag(flag);
        assertEquals(payments, unchanged.text("workspaceId"));
        assertEquals(List.of(search), sharedOf(unchanged));
        assertEquals("\"1\"", unchanged.etag());
    }
}
