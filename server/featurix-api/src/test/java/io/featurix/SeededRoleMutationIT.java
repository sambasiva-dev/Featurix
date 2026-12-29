package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.featurix.AbstractApiIT.Response;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Scenarios that change a seeded role; the seed is restored before each test. */
class SeededRoleMutationIT extends SeededMutationIT {

    private static final List<String> VIEWS =
            List.of("View-Environment", "View-Flag", "View-Workflow", "View-Workspace");

    @Test
    void testerCanBeRenamedAndKeepsItsEighteenGrants() {
        String id = api.roleId("Tester");
        Set<String> before = SeededApi.grantIdSet(api.get(SeededApi.ROLES + "/" + id).body().path("grants"));
        assertEquals(18, before.size());

        Response renamed = api.put(SeededApi.ROLES + "/" + id,
                "{\"name\":\"QA-Engineer\",\"description\":\"Quality assurance\"}");

        assertEquals(200, renamed.status());
        assertEquals("QA-Engineer", renamed.text("name"));
        assertEquals(before, SeededApi.grantIdSet(renamed.body().path("grants")));
        assertEquals("\"2\"", renamed.etag());
    }

    @Test
    void businessOwnerCanBeDeletedLeavingFiveRoles() {
        String id = api.roleId("Business-Owner");

        Response deleted = api.delete(SeededApi.ROLES + "/" + id);

        assertEquals(204, deleted.status());
        assertEquals(null, deleted.body());
        Response list = api.get(SeededApi.ROLES);
        assertEquals(5, list.body().size());
        list.body().forEach(role -> assertFalse("Business-Owner".equals(role.path("name").asString())));
        assertEquals(135 - 20, api.scalar("SELECT count(*) FROM role_grants"));
    }

    @Test
    void addingANewGrantAddsItAndMovesEtagFromOneToTwo() {
        String id = api.roleId("Tester");
        String dev = api.environments().get("Dev");
        Response before = api.get(SeededApi.ROLES + "/" + id);
        assertEquals("\"1\"", before.etag());
        assertEquals(18, before.body().path("grants").size());

        Response added = api.putNoBody(SeededApi.grantPath(id, "Edit-Flag", dev));

        assertEquals(200, added.status());
        assertEquals(19, added.body().path("grants").size());
        Set<String> expected = new HashSet<>(SeededApi.grantSet(before.body().path("grants")));
        expected.add("Edit-Flag@Dev");
        assertEquals(expected, SeededApi.grantSet(added.body().path("grants")));
        assertEquals("\"2\"", added.etag());
        assertFalse(Instant.parse(added.text("updatedAt")).isBefore(Instant.parse(before.text("updatedAt"))));
    }

    @Test
    void addingTheSameGrantTwiceChangesNothingTheSecondTime() {
        String id = api.roleId("Tester");
        String dev = api.environments().get("Dev");

        Response first = api.putNoBody(SeededApi.grantPath(id, "Edit-Flag", dev));
        Response second = api.putNoBody(SeededApi.grantPath(id, "Edit-Flag", dev));

        assertEquals(200, first.status());
        assertEquals(200, second.status());
        assertEquals(1, countOf(second.body().path("grants"), "Edit-Flag@Dev"));
        assertEquals("\"2\"", first.etag());
        assertEquals(first.etag(), second.etag());
        assertEquals(first.text("updatedAt"), second.text("updatedAt"));
        assertEquals(2, api.scalar("SELECT count(*) FROM role_grants WHERE role_id = '" + id
                + "' AND responsibility = 'Edit-Flag'"));
    }

    @Test
    void addingAnImpliedGrantRecordsItExplicitlyAndEffectiveGrantsStayEqual() {
        String id = api.roleId("Developer");
        String dev = api.environments().get("Dev");
        Response before = api.get(SeededApi.ROLES + "/" + id);
        assertEquals(18, before.body().path("effectiveGrants").size());
        assertEquals("\"1\"", before.etag());

        Response added = api.putNoBody(SeededApi.grantPath(id, "Edit-Flag", dev));

        assertEquals(200, added.status());
        assertEquals(18, added.body().path("grants").size());
        assertTrue(SeededApi.grantSet(added.body().path("grants")).contains("Edit-Flag@Dev"));
        assertEquals(before.body().path("effectiveGrants"), added.body().path("effectiveGrants"));
        assertEquals("\"2\"", added.etag());
    }

    @Test
    void removingManageFlagFromDeveloperLeavesSixteenDefaultViews() {
        String id = api.roleId("Developer");
        String dev = api.environments().get("Dev");
        assertEquals("\"1\"", api.get(SeededApi.ROLES + "/" + id).etag());

        Response removed = api.delete(SeededApi.grantPath(id, "Manage-Flag", dev));

        assertEquals(200, removed.status());
        Set<String> views = allViews();
        assertEquals(16, removed.body().path("grants").size());
        assertEquals(views, SeededApi.grantSet(removed.body().path("grants")));
        assertEquals(16, removed.body().path("effectiveGrants").size());
        assertEquals(views, SeededApi.grantSet(removed.body().path("effectiveGrants")));
        assertEquals("\"2\"", removed.etag());
    }

    @Test
    void removingAViewGrantFromTesterIsAllowed() {
        String id = api.roleId("Tester");
        String production = api.environments().get("Production");

        Response removed = api.delete(SeededApi.grantPath(id, "View-Workflow", production));

        assertEquals(200, removed.status());
        assertEquals(17, removed.body().path("grants").size());
        Set<String> grants = SeededApi.grantSet(removed.body().path("grants"));
        assertFalse(grants.contains("View-Workflow@Production"));
        assertTrue(grants.containsAll(List.of("View-Environment@Production", "View-Flag@Production",
                "View-Workspace@Production")));
    }

    @Test
    void removingTheSameGrantTwiceChangesNothingTheSecondTime() {
        String id = api.roleId("Developer");
        String dev = api.environments().get("Dev");

        Response first = api.delete(SeededApi.grantPath(id, "Manage-Flag", dev));
        Response second = api.delete(SeededApi.grantPath(id, "Manage-Flag", dev));

        assertEquals(200, first.status());
        assertEquals(200, second.status());
        assertEquals("\"2\"", first.etag());
        assertEquals("\"2\"", second.etag());
        assertEquals(first.text("updatedAt"), second.text("updatedAt"));
        assertEquals(allViews(), SeededApi.grantSet(first.body().path("grants")));
        assertEquals(allViews(), SeededApi.grantSet(second.body().path("grants")));
    }

    private static long countOf(JsonNode grants, String pair) {
        List<String> all = new ArrayList<>();
        grants.forEach(grant -> all.add(grant.path("responsibility").asString() + "@"
                + grant.path("environment").path("name").asString()));
        return all.stream().filter(pair::equals).count();
    }

    private static Set<String> allViews() {
        Set<String> views = new HashSet<>();
        for (String view : VIEWS) {
            for (String environment : List.of("Dev", "Test", "Stage", "Production")) {
                views.add(view + "@" + environment);
            }
        }
        return views;
    }
}
