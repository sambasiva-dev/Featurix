package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import io.featurix.AbstractApiIT.Response;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The workspace delete refusal through the host: a workspace that owns or is shared a feature flag is refused with the
 * names, and every refusal leaves the workspace and the flags as they were.
 */
@Tag("integration")
class WorkspaceFeatureFlagDeleteIT extends AbstractFeatureFlagIT {

    @Test
    void deletingAWorkspaceThatOwnsAFlagIsRefusedNamingTheFlag() {
        String payments = workspace("Payments team");
        String flag = createOk(flagBody("PAY-API", payments, "BOOLEAN", BOOLEAN_VALUE)).id();

        Response refused = deleteWorkspace(payments);

        assertProblem(refused, 409, WORKSPACES + "/" + payments);
        assertEquals("Workspace in use", refused.text("title"));
        assertTrue(refused.text("detail").contains("PAY-API (Dev)"), refused.text("detail"));
        assertEquals(200, getWorkspace(payments).status());
        assertEquals("\"1\"", getFlag(flag).etag());
    }

    @Test
    void deletingAWorkspaceThatHasAFlagSharedIntoItIsRefusedNamingTheFlag() {
        String payments = workspace("Payments team");
        String search = workspace("Search team");
        String flag = createOk(flagBody("SHARED-TOGGLE", payments, "BOOLEAN", BOOLEAN_VALUE, shares(search), null))
                .id();

        Response refused = deleteWorkspace(search);

        assertProblem(refused, 409, WORKSPACES + "/" + search);
        assertTrue(refused.text("detail").contains("SHARED-TOGGLE (Dev)"), refused.text("detail"));
        assertEquals(200, getWorkspace(search).status());
        assertEquals(List.of(search), sharedOf(getFlag(flag)));
    }

    @Test
    void deletingAWorkspaceWithNoFlagSucceedsWith204() {
        String empty = workspace("Empty team");

        Response deleted = deleteWorkspace(empty);

        assertEquals(204, deleted.status());
        assertEquals(404, getWorkspace(empty).status());
        assertEquals(1L, scalar("SELECT count(*) FROM workflows WHERE id = '" + defaultWorkflow + "'"));
    }

    @Test
    void deletingGlobalIsRefusedAndGlobalAndItsFlagAreUnchanged() {
        String flag = createOk(flagBody("core-toggle", GLOBAL_ID, "BOOLEAN", BOOLEAN_VALUE)).id();

        Response refused = deleteWorkspace(GLOBAL_ID);

        assertProblem(refused, 409, WORKSPACES + "/" + GLOBAL_ID);
        assertTrue(refused.text("detail").contains("cannot be deleted"), refused.text("detail"));
        assertEquals(200, getWorkspace(GLOBAL_ID).status());
        assertEquals("\"1\"", getFlag(flag).etag());
        assertEquals("CORE-TOGGLE", getFlag(flag).text("name"));
    }

    @Test
    void staleIfMatchIsReportedBeforeTheInUseRefusalAndTheWorkspaceStillExists() {
        String payments = workspace("Payments team");
        createOk(flagBody("PAY-API", payments, "BOOLEAN", BOOLEAN_VALUE));
        // The If-Match on a workspace delete is the workspace's own ETag, so the workspace itself moves to "2".
        Response renamed = putWorkspace(payments, workspaceBody("Payments team", "Renamed description",
                defaultWorkflow));
        assertEquals(200, renamed.status());
        assertEquals("\"2\"", renamed.etag());

        Response stale = deleteWorkspace(payments, "\"1\"");

        assertProblem(stale, 412, WORKSPACES + "/" + payments);
        assertEquals(200, getWorkspace(payments).status());
    }

    @Test
    void removingAShareByPutLetsTheSharedWorkspaceBeDeleted() {
        String payments = workspace("Payments team");
        String search = workspace("Search team");
        String flag = createOk(flagBody("PAY-API", payments, "BOOLEAN", BOOLEAN_VALUE, shares(search), null)).id();
        assertEquals(409, deleteWorkspace(search).status());

        Response unshared = putFlag(flag, flagBody("PAY-API", payments, "BOOLEAN", BOOLEAN_VALUE, "[]", null));
        assertEquals(200, unshared.status());

        assertEquals(204, deleteWorkspace(search).status());
        assertEquals(404, getWorkspace(search).status());
    }
}
