package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class WorkflowCrudIT extends AbstractWorkflowIT {

    private static final Set<String> BODY_PROPERTIES =
            Set.of("id", "name", "description", "steps", "createdAt", "updatedAt");

    @Test
    void createReturns201WithEtagLocationAndOrderedSteps() {
        String dev = createEnvironment("Dev");
        String production = createEnvironment("Production");

        Response created = createWorkflow(workflowBody("Release path", "Main release route", dev, production));

        assertEquals(201, created.status());
        assertEquals("\"1\"", created.etag());
        assertTrue(created.headers().getLocation().toString().endsWith(WORKFLOWS + "/" + created.id()));
        assertEquals(BODY_PROPERTIES, Set.copyOf(created.body().propertyNames()));
        assertEquals("Release path", created.text("name"));
        assertEquals("Main release route", created.text("description"));
        assertEquals(created.text("createdAt"), created.text("updatedAt"));
        Instant.parse(created.text("createdAt"));
        assertEquals(2, created.body().get("steps").size());
        for (var step : created.body().get("steps")) {
            assertEquals(Set.of("environmentId", "name"), Set.copyOf(step.propertyNames()));
        }
        assertEquals(dev, created.body().get("steps").get(0).path("environmentId").asString());
        assertEquals("Dev", created.body().get("steps").get(0).path("name").asString());
        assertEquals(production, created.body().get("steps").get(1).path("environmentId").asString());
        assertEquals("Production", created.body().get("steps").get(1).path("name").asString());
    }

    @Test
    void submittedSequenceOrderSurvivesReRead() {
        String dev = createEnvironment("Dev");
        String stage = createEnvironment("Stage");
        String production = createEnvironment("Production");

        Response created = createWorkflow(workflowBody("Release path", "Main release route",
                production, dev, stage));
        Response read = getWorkflow(created.id());

        assertEquals(200, read.status());
        assertEquals(List.of("Production", "Dev", "Stage"), stepNames(read));
        assertEquals(List.of(production, dev, stage), stepIds(read));
    }

    @Test
    void oneEnvironmentCanBelongToTwoWorkflows() {
        String dev = createEnvironment("Dev");
        String stage = createEnvironment("Stage");
        String test = createEnvironment("Test");
        assertEquals(201, createWorkflow(workflowBody("Release path", "Main release route", dev, stage)).status());

        Response hotfix = createWorkflow(workflowBody("Hotfix path", "Emergency route", dev, test));

        assertEquals(201, hotfix.status());
        assertEquals("Dev", stepNames(getWorkflow(hotfix.id())).get(0));
        assertEquals(List.of("Dev", "Stage"), stepNames(listWorkflows().body().get(1)));
    }

    @Test
    void tenStepSequenceIsAcceptedInOrder() {
        List<String> ids = new ArrayList<>();
        for (int number = 1; number <= 10; number++) {
            ids.add(createEnvironment("Env" + String.format("%02d", number)));
        }
        List<String> submitted = new ArrayList<>(ids);
        java.util.Collections.reverse(submitted);

        Response created = createWorkflow(workflowBody("Ten steps path", "Long route",
                submitted.toArray(String[]::new)));

        assertEquals(201, created.status());
        Response read = getWorkflow(created.id());
        assertEquals(submitted, stepIds(read));
        assertEquals(10, read.body().get("steps").size());
    }

    @Test
    void elevenStepSequenceIsRejectedAndStoresNothing() {
        String[] ids = new String[11];
        for (int number = 0; number < ids.length; number++) {
            ids[number] = createEnvironment("Env" + String.format("%02d", number + 1));
        }
        Response before = listWorkflows();

        Response rejected = createWorkflow(workflowBody("Eleven steps path", "Too long", ids));

        assertProblem(rejected, 400, WORKFLOWS);
        assertEquals("environmentIds", rejected.body().path("errors").get(0).path("field").asString());
        assertEquals("INVALID_LENGTH", rejected.body().path("errors").get(0).path("code").asString());
        assertEquals("Provide between 2 and 10 environment identifiers.",
                rejected.body().path("errors").get(0).path("message").asString());
        assertEquals(before.body(), listWorkflows().body());
    }

    @Test
    void getUnknownWorkflowReturns404() {
        String dev = createEnvironment("Dev");
        String stage = createEnvironment("Stage");
        assertEquals(201, createWorkflow(workflowBody("Release path", "Main release route", dev, stage)).status());
        String path = WORKFLOWS + "/" + UUID.fromString("99999999-9999-9999-9999-999999999999");

        assertProblem(get(path), 404, path);
    }

    @Test
    void listReturnsWorkflowsOrderedByNameIgnoringCase() {
        String dev = createEnvironment("Dev");
        String stage = createEnvironment("Stage");
        createWorkflow(workflowBody("beta path", "Route", dev, stage));
        createWorkflow(workflowBody("Alpha path", "Route", dev, stage));
        createWorkflow(workflowBody("alpha zulu", "Route", dev, stage));
        createWorkflow(workflowBody("Beta zulu", "Route", dev, stage));

        Response list = listWorkflows();

        assertEquals(200, list.status());
        assertEquals(List.of("Alpha path", "alpha zulu", "beta path", "Beta zulu"), names(list));
        for (var item : list.body()) {
            assertEquals(BODY_PROPERTIES, Set.copyOf(item.propertyNames()));
            assertEquals(List.of("Dev", "Stage"), stepNames(item));
        }
    }

    /**
     * Pins the empty-table case. The seeded "Standard Release" workflow is removed by {@code clearAll}; the fresh-system
     * list is asserted in {@code SeededSystemIT.freshSystemWorkflowListIsOnlyStandardRelease}.
     */
    @Test
    void listOfAnEmptyWorkflowsTableIsAnEmptyArray() {
        Response list = listWorkflows();

        assertEquals(200, list.status());
        assertEquals("[]", list.body().toString());
    }

    @Test
    void getReturnsWorkflowWithCurrentEtag() {
        String dev = createEnvironment("Dev");
        String stage = createEnvironment("Stage");
        String test = createEnvironment("Test");
        String id = createWorkflow(workflowBody("Release path", "Main release route", dev, stage)).id();
        Response updated = putWorkflow(id, workflowBody("Release path", "Main release route", dev, test));
        assertEquals("\"2\"", updated.etag());

        Response read = getWorkflow(id);

        assertEquals(200, read.status());
        assertEquals("\"2\"", read.etag());
        assertEquals(updated.body(), read.body());
    }

    @Test
    void deleteRemovesWorkflowButNoEnvironment() {
        String dev = createEnvironment("Dev");
        String stage = createEnvironment("Stage");
        String id = createWorkflow(workflowBody("Release path", "Main release route", dev, stage)).id();

        Response deleted = deleteWorkflow(id);

        assertEquals(204, deleted.status());
        assertNull(deleted.body());
        assertProblem(getWorkflow(id), 404, WORKFLOWS + "/" + id);
        assertEquals(200, get("/api/v1/environments/" + dev).status());
        assertEquals(200, get("/api/v1/environments/" + stage).status());
        assertEquals(0, scalar("SELECT count(*) FROM workflow_steps"));
    }

    @Test
    void deleteUnknownWorkflowReturns404() {
        String path = WORKFLOWS + "/99999999-9999-9999-9999-999999999999";

        assertProblem(deleteWorkflow("99999999-9999-9999-9999-999999999999"), 404, path);
    }

    @Test
    void boundaryLengthsAndRepeatedSeparatorsAreStoredAsSent() {
        String dev = createEnvironment("Dev");
        String production = createEnvironment("Production");

        for (String name : List.of("Ab-cd", "A" + "b".repeat(33) + "Z", "Dev  --  Prod")) {
            Response created = createWorkflow(workflowBody(name, "Route", dev, production));

            assertEquals(201, created.status());
            assertEquals(name, created.text("name"));
            assertEquals(name, getWorkflow(created.id()).text("name"));
        }
    }

    @Test
    void maximumLengthDescriptionIsStoredExactly() {
        String dev = createEnvironment("Dev");
        String production = createEnvironment("Production");
        String description = "d".repeat(255);

        Response created = createWorkflow(workflowBody("Release path", description, dev, production));

        assertEquals(201, created.status());
        assertEquals(description, created.text("description"));
        assertEquals(description, getWorkflow(created.id()).text("description"));
    }

    @Test
    void supplementaryCharactersCountAsTwo() {
        String dev = createEnvironment("Dev");
        String production = createEnvironment("Production");
        String emoji = "\uD83D\uDE00";
        String accepted = emoji.repeat(127) + "a";
        String rejected = emoji.repeat(128);
        assertEquals(255, accepted.length());
        assertEquals(256, rejected.length());

        Response created = createWorkflow(workflowBody("Emoji path", accepted, dev, production));
        assertEquals(201, created.status());
        assertEquals(accepted, created.text("description"));
        assertEquals(accepted, getWorkflow(created.id()).text("description"));

        Response over = createWorkflow(workflowBody("Emoji path two", rejected, dev, production));
        assertEquals(400, over.status());
        boolean descriptionRejected = false;
        for (var error : over.body().path("errors")) {
            descriptionRejected |= "description".equals(error.path("field").asString());
        }
        assertTrue(descriptionRejected, "expected an error on description");
    }

    @Test
    void rejectedCreateLeavesNoWorkflowBehind() {
        String dev = createEnvironment("Dev");
        String stage = createEnvironment("Stage");
        assertEquals(201, createWorkflow(workflowBody("Release path", "Main release route", dev, stage)).status());
        var before = listWorkflows().body();

        Response rejected = createWorkflow(workflowBody("Hotfix path", "Emergency route", dev,
                UUID.randomUUID().toString(), stage));

        assertProblem(rejected, 400, WORKFLOWS);
        assertEquals("environmentIds[1]", rejected.body().path("errors").get(0).path("field").asString());
        assertEquals("UNKNOWN_ENVIRONMENT", rejected.body().path("errors").get(0).path("code").asString());
        assertEquals(before, listWorkflows().body());
    }

    private static List<String> names(Response list) {
        List<String> names = new ArrayList<>();
        for (var item : list.body()) {
            names.add(item.path("name").asString());
        }
        return names;
    }

    private static List<String> stepNames(Response response) {
        return stepNames(response.body());
    }

    private static List<String> stepNames(tools.jackson.databind.JsonNode workflow) {
        List<String> names = new ArrayList<>();
        for (var step : workflow.get("steps")) {
            names.add(step.path("name").asString());
        }
        return names;
    }

    private static List<String> stepIds(Response response) {
        List<String> ids = new ArrayList<>();
        for (var step : response.body().get("steps")) {
            ids.add(step.path("environmentId").asString());
        }
        return ids;
    }
}
