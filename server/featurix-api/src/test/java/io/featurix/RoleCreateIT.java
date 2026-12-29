package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class RoleCreateIT extends AbstractRoleIT {

    private static final List<String> VIEWS = List.of("View-Environment", "View-Flag", "View-Workflow",
            "View-Workspace");

    @Test
    void createReturns201WithEtagOneLocationAndSixteenDefaultGrants() {
        fourEnvironments();

        Response created = createRole("Auditor", "Reads everything");

        assertEquals(201, created.status());
        assertEquals("\"1\"", created.etag());
        assertTrue(created.headers().getLocation().getPath().endsWith(ROLES + "/" + created.id()));
        assertEquals(getRole(created.id()).body(), created.body());
        assertEquals(created.text("createdAt"), created.text("updatedAt"));
        assertEquals("Auditor", created.text("name"));
        assertEquals("Reads everything", created.text("description"));
        List<String> expected = VIEWS.stream()
                .flatMap(view -> List.of("Dev", "Production", "Stage", "Test").stream().map(env -> view + "@" + env))
                .toList();
        assertEquals(expected, grantListOf(created.body().path("grants")));
        assertEquals(16, grantRows(created.id()));
    }

    @Test
    void newRolesEffectiveGrantsEqualItsSixteenDefaultGrants() {
        fourEnvironments();

        Response created = createRole("Auditor", "Reads everything");

        assertEquals(16, created.body().path("effectiveGrants").size());
        assertEquals(grantListOf(created.body().path("grants")), grantListOf(created.body().path("effectiveGrants")));
    }

    @Test
    void nameLengthsThreeAndThirtyFiveAreStoredAsSent() {
        String longest = "Ab1-".repeat(8) + "Cde";
        assertEquals(35, longest.length());

        for (String name : List.of("abc", longest)) {
            Response created = createRole(name, "Boundary");

            assertEquals(201, created.status());
            assertEquals(name, created.text("name"));
            assertEquals(name, getRole(created.id()).text("name"));
            assertEquals(name, text("SELECT name FROM roles WHERE id = '" + created.id() + "'"));
        }
    }

    @Test
    void hyphensAndDigitsInNameAreAccepted() {
        Response created = createRole("QA-Lead-2", "Quality");

        assertEquals(201, created.status());
        assertEquals("QA-Lead-2", created.text("name"));
    }

    @Test
    void mixedCaseNameIsStoredExactlyAsSubmitted() {
        Response created = createRole("qa-LEAD", "Quality");

        assertEquals(201, created.status());
        assertEquals("qa-LEAD", created.text("name"));
        assertEquals("qa-LEAD", text("SELECT name FROM roles"));
    }

    @Test
    void descriptionOfTwoHundredFiftyFiveCharactersIsStoredAsSent() {
        String description = "d".repeat(255);

        Response created = createRole("Auditor", description);

        assertEquals(201, created.status());
        assertEquals(description, created.text("description"));
        assertEquals(description, getRole(created.id()).text("description"));
    }

    @Test
    void roleCreatedWithoutEnvironmentsHasNoGrants() {
        Response created = createRole("Auditor", "Reads everything");

        assertEquals(201, created.status());
        assertEquals(0, created.body().path("grants").size());
        assertEquals("\"1\"", created.etag());
    }
}
