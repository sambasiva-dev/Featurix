package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

import org.junit.jupiter.api.Test;

class WorkflowUniquenessIT extends AbstractWorkflowIT {

    @Test
    void createWithNameDifferingOnlyInCaseReturns409() {
        String dev = createEnvironment("Dev");
        String stage = createEnvironment("Stage");
        assertEquals(201, createWorkflow(workflowBody("Release path", "Main release route", dev, stage)).status());

        Response duplicate = createWorkflow(workflowBody("RELEASE PATH", "Other route", dev, stage));

        assertProblem(duplicate, 409, WORKFLOWS);
        var list = listWorkflows().body();
        assertEquals(1, list.size());
        assertEquals("Release path", list.get(0).path("name").asString());
    }

    @Test
    void renameToAnotherWorkflowsNameReturns409AndKeepsEverything() {
        String dev = createEnvironment("Dev");
        String stage = createEnvironment("Stage");
        String test = createEnvironment("Test");
        String production = createEnvironment("Production");
        createWorkflow(workflowBody("Release path", "Main release route", dev, stage));
        String hotfixId = createWorkflow(workflowBody("Hotfix path", "Emergency route", dev, test)).id();
        Response before = getWorkflow(hotfixId);

        Response rename = putWorkflow(hotfixId,
                workflowBody("release path", "Changed description", test, production));

        assertProblem(rename, 409, WORKFLOWS + "/" + hotfixId);
        Response after = getWorkflow(hotfixId);
        assertEquals(before.body(), after.body());
        assertEquals(before.etag(), after.etag());
    }

    @Test
    void workflowMayChangeTheCaseOfItsOwnName() {
        String dev = createEnvironment("Dev");
        String stage = createEnvironment("Stage");
        String id = createWorkflow(workflowBody("Release path", "Main release route", dev, stage)).id();

        Response updated = putWorkflow(id, workflowBody("Release Path", "Main release route", dev, stage));

        assertEquals(200, updated.status());
        assertEquals("Release Path", updated.text("name"));
        assertEquals("\"2\"", updated.etag());
    }

    @Test
    void concurrentCreatesOfOneNameYieldOne201AndOne409() {
        String dev = createEnvironment("Dev");
        String stage = createEnvironment("Stage");
        for (int round = 0; round < 20; round++) {
            CountDownLatch release = new CountDownLatch(1);
            CompletableFuture<Response> lower = CompletableFuture.supplyAsync(() -> {
                await(release);
                return createWorkflow(workflowBody("Canary path", "Route", dev, stage));
            });
            CompletableFuture<Response> upper = CompletableFuture.supplyAsync(() -> {
                await(release);
                return createWorkflow(workflowBody("canary PATH", "Route", dev, stage));
            });
            release.countDown();

            List<Integer> statuses = new ArrayList<>(List.of(lower.join().status(), upper.join().status()));
            statuses.sort(null);
            assertEquals(List.of(201, 409), statuses, "round " + round);
            assertEquals(1, listWorkflows().body().size(), "round " + round);
            workflowRepository.deleteAll().block();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while waiting to start", exception);
        }
    }
}
