package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.featurix.AbstractApiIT.Response;
import io.r2dbc.spi.ConnectionFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;

/**
 * Checks the seeded roles and their grants as the API reports them on a freshly migrated database.
 *
 * <p>Fresh-seed (F) rule: this class owns its own container and never truncates it. It never edits a seeded row;
 * anything a test creates, it deletes by id in {@code finally}. Adding a test that mutates a seeded role or
 * environment here is a defect: such a test belongs in a {@link SeededMutationIT} subclass, which restores the seed
 * before each test. Environment identifiers and names are read from the API at run time.
 */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SeededRolesIT {

    private static final List<String> VIEWS =
            List.of("View-Environment", "View-Flag", "View-Workflow", "View-Workspace");
    private static final List<String> ALL_RESPONSIBILITIES = List.of("Approve-Propagation", "Edit-Flag",
            "Manage-Flag", "Manage-Workspace", "View-Environment", "View-Flag", "View-Workflow", "View-Workspace");
    private static final List<String> SEVEN_PROPERTIES = List.of("id", "name", "description", "grants",
            "effectiveGrants", "createdAt", "updatedAt");

    private static final PostgreSQLContainer POSTGRES = PostgresSupport.start();

    @Autowired
    private ConnectionFactory connectionFactory;

    private SeededApi api;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        PostgresSupport.register(registry, POSTGRES);
        MockOAuth2Support.register(registry);
    }

    @BeforeEach
    void bindClient(@Value("${local.server.port}") int port) {
        WebTestClient client = WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + port)
                .defaultHeader("Authorization", "Bearer " + MockOAuth2Support.tokens().admin())
                .responseTimeout(Duration.ofSeconds(20))
                .build();
        api = new SeededApi(client, connectionFactory);
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    void freshSystemListsSixRolesInNameOrderEachWithEtagOne() {
        Response list = api.get(SeededApi.ROLES);

        assertEquals(200, list.status());
        assertEquals(6, list.body().size());
        assertEquals(List.of("Admin", "Business-Owner", "Developer", "Manager", "Team-Lead", "Tester"), names(list));
        for (JsonNode listed : list.body()) {
            Response role = api.get(SeededApi.ROLES + "/" + listed.path("id").asString());
            assertEquals("\"1\"", role.etag());
            String description = role.text("description");
            assertFalse(description.isBlank());
            assertTrue(description.length() <= 255);
            assertTrue(role.text("createdAt").endsWith("Z"));
            assertTrue(role.text("updatedAt").endsWith("Z"));
            Instant.parse(role.text("createdAt"));
            Instant.parse(role.text("updatedAt"));
            assertEquals(Set.copyOf(SEVEN_PROPERTIES), Set.copyOf(propertyNames(listed)));
            assertEquals(Set.copyOf(SEVEN_PROPERTIES), Set.copyOf(propertyNames(role.body())));
        }
    }

    @Test
    void developerIsRetrievableByTheIdFromTheList() {
        String id = api.roleId("Developer");

        Response first = api.get(SeededApi.ROLES + "/" + id);
        Response second = api.get(SeededApi.ROLES + "/" + id);

        assertEquals(200, first.status());
        assertEquals("Developer", first.text("name"));
        assertFalse(first.text("description").isBlank());
        assertEquals(id, first.id());
        assertEquals(id, second.id());
    }

    @Test
    void adminHoldsAllEightResponsibilitiesOnAllFourEnvironments() {
        Response admin = api.role("Admin");

        assertEquals(32, admin.body().path("grants").size());
        assertEquals(cross(ALL_RESPONSIBILITIES, List.of("Dev", "Test", "Stage", "Production")),
                SeededApi.grantSet(admin.body().path("grants")));
        assertEquals(32, admin.body().path("effectiveGrants").size());
    }

    @Test
    void developerHasSeventeenGrantsAndEighteenEffectiveGrants() {
        Response developer = api.role("Developer");

        Set<String> expected = new HashSet<>(allViews());
        expected.add("Manage-Flag@Dev");
        assertEquals(17, developer.body().path("grants").size());
        assertEquals(expected, SeededApi.grantSet(developer.body().path("grants")));
        expected.add("Edit-Flag@Dev");
        assertEquals(18, developer.body().path("effectiveGrants").size());
        assertEquals(expected, SeededApi.grantSet(developer.body().path("effectiveGrants")));
    }

    @Test
    void testerHasEighteenGrants() {
        Response tester = api.role("Tester");

        Set<String> expected = new HashSet<>(allViews());
        expected.add("Edit-Flag@Test");
        expected.add("Approve-Propagation@Test");
        assertEquals(18, tester.body().path("grants").size());
        assertEquals(expected, SeededApi.grantSet(tester.body().path("grants")));
    }

    @Test
    void teamLeadHasTwentyGrants() {
        Response teamLead = api.role("Team-Lead");

        Set<String> expected = new HashSet<>(allViews());
        expected.addAll(cross(List.of("Edit-Flag", "Approve-Propagation"), List.of("Test", "Stage")));
        assertEquals(20, teamLead.body().path("grants").size());
        assertEquals(expected, SeededApi.grantSet(teamLead.body().path("grants")));
    }

    @Test
    void managerHasTwentyEightGrantsAndThirtyTwoEffectiveGrants() {
        Response manager = api.role("Manager");

        List<String> all = List.of("Dev", "Test", "Stage", "Production");
        Set<String> expected = new HashSet<>(allViews());
        expected.addAll(cross(List.of("Manage-Flag", "Manage-Workspace", "Approve-Propagation"), all));
        assertEquals(28, manager.body().path("grants").size());
        assertEquals(expected, SeededApi.grantSet(manager.body().path("grants")));
        expected.addAll(cross(List.of("Edit-Flag"), all));
        assertEquals(32, manager.body().path("effectiveGrants").size());
        assertEquals(expected, SeededApi.grantSet(manager.body().path("effectiveGrants")));
    }

    @Test
    void businessOwnerHasTwentyGrants() {
        Response owner = api.role("Business-Owner");

        Set<String> expected = new HashSet<>(allViews());
        expected.addAll(cross(List.of("Edit-Flag", "Approve-Propagation"), List.of("Stage", "Production")));
        assertEquals(20, owner.body().path("grants").size());
        assertEquals(expected, SeededApi.grantSet(owner.body().path("grants")));
    }

    @Test
    void everySeededRoleHoldsTheFourViewsOnAllFourEnvironments() {
        int total = 0;
        for (String name : List.of("Admin", "Business-Owner", "Developer", "Manager", "Team-Lead", "Tester")) {
            Response role = api.role(name);
            Set<String> grants = SeededApi.grantSet(role.body().path("grants"));
            assertTrue(grants.containsAll(allViews()), name);
            total += role.body().path("grants").size();
        }

        assertEquals(32 + 17 + 18 + 20 + 28 + 20, total);
        assertEquals(135, total);
    }

    @Test
    void testerHoldsNoManageNoEditOutsideTestAndNoApproveOutsideTest() {
        Set<String> grants = SeededApi.grantSet(api.role("Tester").body().path("grants"));

        for (String grant : grants) {
            assertFalse(grant.startsWith("Manage-Flag@"), grant);
            assertFalse(grant.startsWith("Manage-Workspace@"), grant);
            assertFalse(grant.startsWith("Edit-Flag@") && !grant.endsWith("@Test"), grant);
            assertFalse(grant.startsWith("Approve-Propagation@") && !grant.endsWith("@Test"), grant);
        }
    }

    @Test
    void rolesAreListedByNameIgnoringCaseWithGrantsAndEffectiveGrants() {
        Response created = api.post(SeededApi.ROLES, "{\"name\":\"auditor\",\"description\":\"Reads everything\"}");
        try {
            assertEquals(201, created.status());

            Response list = api.get(SeededApi.ROLES);

            assertEquals(200, list.status());
            assertEquals(List.of("Admin", "auditor", "Business-Owner", "Developer", "Manager", "Team-Lead", "Tester"),
                    names(list));
            for (JsonNode role : list.body()) {
                assertFalse(role.path("grants").isEmpty());
                assertFalse(role.path("effectiveGrants").isEmpty());
                if ("auditor".equals(role.path("name").asString())) {
                    assertEquals(16, role.path("grants").size());
                    assertEquals(16, role.path("effectiveGrants").size());
                }
            }
        } finally {
            api.delete(SeededApi.ROLES + "/" + created.id());
        }
    }

    @Test
    void rejectedCreateLeavesTheSixSeededRolesListed() {
        Response before = api.get(SeededApi.ROLES);

        Response rejected = api.post(SeededApi.ROLES, "{\"name\":\"ab\",\"description\":\"Too short\"}");

        assertEquals(400, rejected.status());
        Response after = api.get(SeededApi.ROLES);
        assertEquals(6, after.body().size());
        assertEquals(before.body(), after.body());
    }

    @Test
    void creatingAdminInAnyCaseReturns409AndOnlySeededAdminExists() {
        Response before = api.get(SeededApi.ROLES);

        for (String name : List.of("admin", "ADMIN", "aDmIn")) {
            Response refused = api.post(SeededApi.ROLES, "{\"name\":\"" + name + "\",\"description\":\"Clash\"}");

            assertEquals(409, refused.status(), name);
            assertEquals(MediaType.APPLICATION_PROBLEM_JSON, refused.headers().getContentType());
        }

        Response after = api.get(SeededApi.ROLES);
        assertEquals(before.body(), after.body());
        assertEquals(1, names(after).stream().filter("Admin"::equalsIgnoreCase).count());
    }

    @Test
    void deleteOfAdminReturns409AndAdminIsUnchanged() {
        String id = api.roleId("Admin");
        Response before = api.get(SeededApi.ROLES + "/" + id);

        Response refused = api.delete(SeededApi.ROLES + "/" + id);

        assertEquals(409, refused.status());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, refused.headers().getContentType());
        assertTrue(refused.text("detail").contains("Admin cannot be deleted"), refused.text("detail"));
        Response after = api.get(SeededApi.ROLES + "/" + id);
        assertEquals(before.body(), after.body());
        assertEquals("\"1\"", after.etag());
        assertEquals(32, after.body().path("grants").size());
    }

    @Test
    void renamingAdminToAdministratorReturns409AndAdminIsUnchanged() {
        String id = api.roleId("Admin");
        Response before = api.get(SeededApi.ROLES + "/" + id);

        Response refused = api.put(SeededApi.ROLES + "/" + id,
                "{\"name\":\"Administrator\",\"description\":\"Changed\"}");

        assertEquals(409, refused.status());
        assertTrue(refused.text("detail").contains("name of Admin cannot be changed"), refused.text("detail"));
        Response after = api.get(SeededApi.ROLES + "/" + id);
        assertEquals(before.body(), after.body());
        assertEquals("\"1\"", after.etag());
    }

    @Test
    void removingAGrantFromAdminReturns409AndAdminKeepsThirtyTwoGrants() {
        String id = api.roleId("Admin");
        String dev = api.environments().get("Dev");
        Response before = api.get(SeededApi.ROLES + "/" + id);

        Response refused = api.delete(SeededApi.grantPath(id, "Manage-Flag", dev));

        assertEquals(409, refused.status());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, refused.headers().getContentType());
        assertTrue(refused.text("detail").contains("Admin cannot lose grants"), refused.text("detail"));
        Response after = api.get(SeededApi.ROLES + "/" + id);
        assertEquals(32, after.body().path("grants").size());
        assertEquals(before.body().path("grants"), after.body().path("grants"));
        assertEquals("\"1\"", after.etag());
    }

    @Test
    void removingAGrantAdminDoesNotHoldIsStill409() {
        String id = api.roleId("Admin");
        Response sandbox = api.post(SeededApi.ENVIRONMENTS, "{\"name\":\"Sandbox\"}");
        assertEquals(201, sandbox.status());
        try {
            Response refused = api.delete(SeededApi.grantPath(id, "View-Flag", sandbox.id()));

            assertEquals(409, refused.status());
            assertEquals("\"1\"", api.get(SeededApi.ROLES + "/" + id).etag());
        } finally {
            api.delete(SeededApi.ENVIRONMENTS + "/" + sandbox.id());
        }
    }

    @Test
    void addingAHeldGrantToAdminIsA200NoOp() {
        String id = api.roleId("Admin");
        String dev = api.environments().get("Dev");
        Response before = api.get(SeededApi.ROLES + "/" + id);

        Response added = api.putNoBody(SeededApi.grantPath(id, "Manage-Flag", dev));

        assertEquals(200, added.status());
        assertEquals(before.body(), added.body());
        assertEquals("\"1\"", added.etag());
        assertEquals(before.text("updatedAt"), api.get(SeededApi.ROLES + "/" + id).text("updatedAt"));
    }

    @Test
    void deleteOfSeededTestIsRefusedNamingStandardReleaseAndKeepsSeededGrants() {
        String test = api.environments().get("Test");
        Response before = api.get(SeededApi.ROLES);
        long grants = api.scalar("SELECT count(*) FROM role_grants");
        assertEquals(135, grants);

        Response refused = api.delete(SeededApi.ENVIRONMENTS + "/" + test);

        assertEquals(409, refused.status());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, refused.headers().getContentType());
        assertTrue(refused.text("detail").contains("Standard Release"), refused.text("detail"));
        assertEquals(200, api.get(SeededApi.ENVIRONMENTS + "/" + test).status());
        Response after = api.get(SeededApi.ROLES);
        assertEquals(before.body(), after.body());
        for (JsonNode role : after.body()) {
            assertEquals("\"1\"", api.get(SeededApi.ROLES + "/" + role.path("id").asString()).etag());
        }
        assertEquals(18, api.role("Tester").body().path("grants").size());
        assertTrue(SeededApi.grantSet(api.role("Tester").body().path("grants")).contains("Edit-Flag@Test"));
        assertEquals(135, api.scalar("SELECT count(*) FROM role_grants"));
    }

    private static List<String> names(Response list) {
        List<String> names = new ArrayList<>();
        list.body().forEach(role -> names.add(role.path("name").asString()));
        return names;
    }

    private static List<String> propertyNames(JsonNode node) {
        return List.copyOf(node.propertyNames());
    }

    private static Set<String> allViews() {
        return cross(VIEWS, List.of("Dev", "Test", "Stage", "Production"));
    }

    private static Set<String> cross(List<String> responsibilities, List<String> environments) {
        Set<String> pairs = new HashSet<>();
        for (String responsibility : responsibilities) {
            for (String environment : environments) {
                pairs.add(responsibility + "@" + environment);
            }
        }
        return pairs;
    }
}
