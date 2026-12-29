package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class RoleGrantIT extends AbstractRoleIT {

    @Test
    void addingANewGrantShowsItAndMovesEtagToTwo() {
        Map<String, String> environments = fourEnvironments();
        Response created = createRole("Auditor", "Reads everything");

        Response added = addGrant(created.id(), "Edit-Flag", environments.get("Dev"));

        assertEquals(200, added.status());
        assertEquals("\"2\"", added.etag());
        assertEquals(17, added.body().path("grants").size());
        assertTrue(grantsOf(added.body().path("grants")).contains("Edit-Flag@Dev"));
        assertEquals(17, grantRows(created.id()));
    }

    @Test
    void addUnknownResponsibilityReturns404AndChangesNothing() {
        Map<String, String> environments = fourEnvironments();
        Response created = createRole("Auditor", "Reads everything");
        Response before = getRole(created.id());

        Response rejected = addGrant(created.id(), "Delete-Flag", environments.get("Dev"));

        assertProblem(rejected, 404, grantPath(created.id(), "Delete-Flag", environments.get("Dev")));
        Response after = getRole(created.id());
        assertEquals(before.body().path("grants"), after.body().path("grants"));
        assertEquals(before.etag(), after.etag());
        assertEquals(16, grantRows(created.id()));
    }

    @Test
    void lowerCaseResponsibilityNameReturns404AndChangesNothing() {
        Map<String, String> environments = fourEnvironments();
        Response created = createRole("Auditor", "Reads everything");
        Response before = getRole(created.id());

        for (String name : new String[] {"manage-flag", "MANAGE-FLAG"}) {
            assertProblem(addGrant(created.id(), name, environments.get("Dev")), 404,
                    grantPath(created.id(), name, environments.get("Dev")));
        }

        Response after = getRole(created.id());
        assertEquals(before.body().path("grants"), after.body().path("grants"));
        assertEquals(before.etag(), after.etag());
    }

    @Test
    void addOnUnknownEnvironmentReturns404AndChangesNothing() {
        fourEnvironments();
        Response created = createRole("Auditor", "Reads everything");
        Response before = getRole(created.id());
        String unknown = UUID.randomUUID().toString();

        Response rejected = addGrant(created.id(), "Edit-Flag", unknown);

        assertProblem(rejected, 404, grantPath(created.id(), "Edit-Flag", unknown));
        Response after = getRole(created.id());
        assertEquals(before.body().path("grants"), after.body().path("grants"));
        assertEquals(before.etag(), after.etag());
        assertEquals(0, scalar("SELECT count(*) FROM role_grants WHERE environment_id = '" + unknown + "'"));
    }

    @Test
    void repeatedAddOrRemoveLeavesEtagAndUpdatedAtUnchangedInTheDatabase() {
        Map<String, String> environments = fourEnvironments();
        Response created = createRole("Auditor", "Reads everything");
        String dev = environments.get("Dev");
        assertEquals("\"2\"", addGrant(created.id(), "Edit-Flag", dev).etag());
        String version = text("SELECT version::text FROM roles WHERE id = '" + created.id() + "'");
        String updatedAt = text("SELECT updated_at::text FROM roles WHERE id = '" + created.id() + "'");

        Response repeated = addGrant(created.id(), "Edit-Flag", dev);

        assertEquals(200, repeated.status());
        assertEquals("\"2\"", repeated.etag());
        assertEquals(version, text("SELECT version::text FROM roles WHERE id = '" + created.id() + "'"));
        assertEquals(updatedAt, text("SELECT updated_at::text FROM roles WHERE id = '" + created.id() + "'"));
        assertEquals(17, grantRows(created.id()));

        assertEquals("\"3\"", removeGrant(created.id(), "View-Flag", dev).etag());
        String removedVersion = text("SELECT version::text FROM roles WHERE id = '" + created.id() + "'");
        String removedAt = text("SELECT updated_at::text FROM roles WHERE id = '" + created.id() + "'");

        Response repeatedRemoval = removeGrant(created.id(), "View-Flag", dev);

        assertEquals(200, repeatedRemoval.status());
        assertEquals("\"3\"", repeatedRemoval.etag());
        assertEquals(removedVersion, text("SELECT version::text FROM roles WHERE id = '" + created.id() + "'"));
        assertEquals(removedAt, text("SELECT updated_at::text FROM roles WHERE id = '" + created.id() + "'"));
        assertEquals(16, grantRows(created.id()));
    }

    @Test
    void removingManageFlagKeepsExplicitEditFlag() {
        Map<String, String> environments = fourEnvironments();
        Response created = createRole("Auditor", "Reads everything");
        String dev = environments.get("Dev");
        addGrant(created.id(), "Manage-Flag", dev);
        assertEquals("\"3\"", addGrant(created.id(), "Edit-Flag", dev).etag());

        Response removed = removeGrant(created.id(), "Manage-Flag", dev);

        assertEquals(200, removed.status());
        assertTrue(grantsOf(removed.body().path("grants")).contains("Edit-Flag@Dev"));
        assertFalse(grantsOf(removed.body().path("grants")).contains("Manage-Flag@Dev"));
        assertTrue(grantsOf(removed.body().path("effectiveGrants")).contains("Edit-Flag@Dev"));
        assertTrue(grantsOf(removed.body().path("effectiveGrants")).contains("View-Flag@Dev"));
        assertEquals("\"4\"", removed.etag());
    }

    @Test
    void removeUnknownResponsibilityReturns404AndChangesNothing() {
        Map<String, String> environments = fourEnvironments();
        Response created = createRole("Auditor", "Reads everything");
        Response before = getRole(created.id());

        Response rejected = removeGrant(created.id(), "Delete-Flag", environments.get("Dev"));

        assertProblem(rejected, 404, grantPath(created.id(), "Delete-Flag", environments.get("Dev")));
        Response after = getRole(created.id());
        assertEquals(before.body().path("grants"), after.body().path("grants"));
        assertEquals(before.etag(), after.etag());
    }

    @Test
    void explicitImpliedGrantRemovalMovesEtagEvenWhenEffectiveGrantsDoNotChange() {
        Map<String, String> environments = fourEnvironments();
        Response created = createRole("Auditor", "Reads everything");
        String dev = environments.get("Dev");
        addGrant(created.id(), "Manage-Flag", dev);
        Response before = addGrant(created.id(), "Edit-Flag", dev);
        assertEquals("\"3\"", before.etag());

        Response removed = removeGrant(created.id(), "Edit-Flag", dev);

        assertEquals(200, removed.status());
        assertEquals("\"4\"", removed.etag());
        assertEquals(before.body().path("effectiveGrants"), removed.body().path("effectiveGrants"));
        assertFalse(grantsOf(removed.body().path("grants")).contains("Edit-Flag@Dev"));
    }
}
