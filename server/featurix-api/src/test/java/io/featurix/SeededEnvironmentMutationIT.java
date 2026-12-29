package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;

import io.featurix.AbstractApiIT.Response;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Scenarios that change a seeded environment or delete one; the seed is restored before each test. */
class SeededEnvironmentMutationIT extends SeededMutationIT {

    @Test
    void renamingSeededDevKeepsDeveloperGrantsOnTheSameEnvironmentId() {
        String dev = api.environments().get("Dev");
        String developer = api.roleId("Developer");
        Set<String> before = SeededApi.grantIdSet(api.get(SeededApi.ROLES + "/" + developer).body().path("grants"));

        Response renamed = api.put(SeededApi.ENVIRONMENTS + "/" + dev, "{\"name\":\"Development\"}");
        assertEquals(200, renamed.status());
        Response after = api.get(SeededApi.ROLES + "/" + developer);

        assertEquals(17, after.body().path("grants").size());
        assertEquals(before, SeededApi.grantIdSet(after.body().path("grants")));
        JsonNode manage = after.body().path("grants").valueStream()
                .filter(grant -> "Manage-Flag".equals(grant.path("responsibility").asString()))
                .findFirst().orElseThrow();
        assertEquals(dev, manage.path("environment").path("id").asString());
        assertEquals("Development", manage.path("environment").path("name").asString());
        assertFalse(SeededApi.grantSet(after.body().path("grants")).stream().anyMatch(g -> g.endsWith("@Dev")));
        assertFalse(SeededApi.grantSet(after.body().path("effectiveGrants")).stream()
                .anyMatch(g -> g.endsWith("@Dev")));
    }

    @Test
    void newEnvironmentNamedDevHoldsNoGrantsAndDeveloperStaysOnDevelopment() {
        String dev = api.environments().get("Dev");
        api.put(SeededApi.ENVIRONMENTS + "/" + dev, "{\"name\":\"Development\"}");

        Response created = api.post(SeededApi.ENVIRONMENTS, "{\"name\":\"Dev\"}");

        assertEquals(201, created.status());
        assertTrue(SeededApi.grantSet(api.role("Developer").body().path("grants")).contains("Manage-Flag@Development"));
        for (JsonNode listed : api.get(SeededApi.ROLES).body()) {
            Response role = api.get(SeededApi.ROLES + "/" + listed.path("id").asString());
            for (JsonNode grant : role.body().path("grants")) {
                assertFalse(created.id().equals(grant.path("environment").path("id").asString()));
            }
        }
        assertEquals(0, api.scalar("SELECT count(*) FROM role_grants WHERE environment_id = '" + created.id() + "'"));
    }

    @Test
    void deletingSandboxRemovesTestersViewFlagGrantAndKeepsItsEighteen() {
        String tester = api.roleId("Tester");
        Set<String> seeded = SeededApi.grantIdSet(api.get(SeededApi.ROLES + "/" + tester).body().path("grants"));
        String sandbox = sandboxGrantedToTester(tester);

        Response deleted = api.delete(SeededApi.ENVIRONMENTS + "/" + sandbox);
        Response after = api.get(SeededApi.ROLES + "/" + tester);

        assertEquals(204, deleted.status());
        assertEquals(null, deleted.body());
        assertEquals(18, after.body().path("grants").size());
        assertEquals(seeded, SeededApi.grantIdSet(after.body().path("grants")));
        assertFalse(SeededApi.grantSet(after.body().path("grants")).stream().anyMatch(g -> g.endsWith("@Sandbox")));
        assertEquals(0, api.scalar("SELECT count(*) FROM role_grants WHERE environment_id = '" + sandbox + "'"));
        assertEquals(404, api.get(SeededApi.ENVIRONMENTS + "/" + sandbox).status());
    }

    @Test
    void deletingSandboxKeepsTesterAndDeveloperWithEighteenAndSeventeenGrants() {
        String tester = api.roleId("Tester");
        String developer = api.roleId("Developer");
        Response testerBefore = api.get(SeededApi.ROLES + "/" + tester);
        Response developerBefore = api.get(SeededApi.ROLES + "/" + developer);
        String sandbox = api.post(SeededApi.ENVIRONMENTS, "{\"name\":\"Sandbox\"}").id();
        assertEquals(200, api.putNoBody(SeededApi.grantPath(tester, "View-Flag", sandbox)).status());
        assertEquals(200, api.putNoBody(SeededApi.grantPath(developer, "View-Flag", sandbox)).status());

        Response deleted = api.delete(SeededApi.ENVIRONMENTS + "/" + sandbox);

        assertEquals(204, deleted.status());
        Response testerAfter = api.get(SeededApi.ROLES + "/" + tester);
        Response developerAfter = api.get(SeededApi.ROLES + "/" + developer);
        assertEquals(testerBefore.text("name"), testerAfter.text("name"));
        assertEquals(testerBefore.text("description"), testerAfter.text("description"));
        assertEquals(developerBefore.text("description"), developerAfter.text("description"));
        assertEquals(18, testerAfter.body().path("grants").size());
        assertEquals(17, developerAfter.body().path("grants").size());
        assertEquals(SeededApi.grantIdSet(testerBefore.body().path("grants")),
                SeededApi.grantIdSet(testerAfter.body().path("grants")));
        assertEquals(SeededApi.grantIdSet(developerBefore.body().path("grants")),
                SeededApi.grantIdSet(developerAfter.body().path("grants")));
        Response list = api.get(SeededApi.ROLES);
        assertEquals(6, list.body().size());
        for (JsonNode role : list.body()) {
            Response full = api.get(SeededApi.ROLES + "/" + role.path("id").asString());
            assertFalse(SeededApi.grantIdSet(full.body().path("grants")).stream().anyMatch(g -> g.endsWith(sandbox)));
            assertFalse(SeededApi.grantIdSet(full.body().path("effectiveGrants")).stream()
                    .anyMatch(g -> g.endsWith(sandbox)));
        }
        assertEquals(135, api.scalar("SELECT count(*) FROM role_grants"));
    }

    @Test
    void cascadeLeavesTestersEtagTwoAndUpdatedAtUnchanged() {
        String tester = api.roleId("Tester");
        String sandbox = sandboxGrantedToTester(tester);
        Response before = api.get(SeededApi.ROLES + "/" + tester);
        assertEquals("\"2\"", before.etag());
        String versionBefore = api.text("SELECT version::text FROM roles WHERE id = '" + tester + "'");
        String updatedBefore = api.text("SELECT updated_at::text FROM roles WHERE id = '" + tester + "'");

        Response deleted = api.delete(SeededApi.ENVIRONMENTS + "/" + sandbox);
        Response after = api.get(SeededApi.ROLES + "/" + tester);

        assertEquals(204, deleted.status());
        assertEquals("\"2\"", after.etag());
        assertEquals(before.text("updatedAt"), after.text("updatedAt"));
        assertEquals("2", versionBefore);
        assertEquals(versionBefore, api.text("SELECT version::text FROM roles WHERE id = '" + tester + "'"));
        assertEquals(updatedBefore, api.text("SELECT updated_at::text FROM roles WHERE id = '" + tester + "'"));
    }

    /** Creates {@code Sandbox} (used by no workflow) and grants Tester {@code View-Flag} on it. */
    private String sandboxGrantedToTester(String tester) {
        String sandbox = api.post(SeededApi.ENVIRONMENTS, "{\"name\":\"Sandbox\"}").id();
        Response granted = api.putNoBody(SeededApi.grantPath(tester, "View-Flag", sandbox));
        assertEquals(200, granted.status());
        assertEquals(19, granted.body().path("grants").size());
        assertEquals("\"2\"", granted.etag());
        return sandbox;
    }
}
