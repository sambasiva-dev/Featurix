package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import io.r2dbc.spi.Connection;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

class WorkflowConcurrencyIT extends AbstractWorkflowIT {

    private static final Duration LOCK_WAIT_TIMEOUT = Duration.ofSeconds(10);

    @Test
    void matchingIfMatchUpdatesAndReturnsNextEtag() {
        String dev = createEnvironment("Dev");
        String stage = createEnvironment("Stage");
        String test = createEnvironment("Test");
        Response created = createWorkflow(workflowBody("Release path", "Main release route", dev, stage));

        Response updated = putWorkflow(created.id(), workflowBody("Release path", "Main release route", dev, test),
                "\"1\"");

        assertEquals(200, updated.status());
        assertEquals("\"2\"", updated.etag());
    }

    @Test
    void staleIfMatchOnUpdateReturns412() {
        String dev = createEnvironment("Dev");
        String stage = createEnvironment("Stage");
        String test = createEnvironment("Test");
        String production = createEnvironment("Production");
        String id = createWorkflow(workflowBody("Release path", "Main release route", dev, stage)).id();
        assertEquals(200, putWorkflow(id, workflowBody("Release path", "Main release route", dev, stage),
                "\"1\"").status());
        String path = WORKFLOWS + "/" + id;

        for (String staleTag : List.of("\"1\"", "abc", "W/\"2\"")) {
            assertProblem(putWorkflow(id, workflowBody("Hotfix path", "Changed", test, production), staleTag),
                    412, path);
        }

        Response read = getWorkflow(id);
        assertEquals("\"2\"", read.etag());
        assertEquals("Release path", read.text("name"));
        assertEquals("Main release route", read.text("description"));
        assertEquals("Dev", read.body().get("steps").get(0).path("name").asString());
        assertEquals("Stage", read.body().get("steps").get(1).path("name").asString());

        // Lost race: two writers hold the same If-Match. Exactly one wins; the loser gets 412 and nothing of its own.
        CompletableFuture<Response> alpha = CompletableFuture.supplyAsync(() ->
                putWorkflow(id, workflowBody("Route Alpha", "Alpha", dev, stage), "\"2\""));
        CompletableFuture<Response> bravo = CompletableFuture.supplyAsync(() ->
                putWorkflow(id, workflowBody("Route Bravo", "Bravo", test, production), "\"2\""));
        Response first = alpha.join();
        Response second = bravo.join();

        List<Integer> statuses = List.of(first.status(), second.status()).stream().sorted().toList();
        assertEquals(List.of(200, 412), statuses);
        Response winner = first.status() == 200 ? first : second;
        Response finalRead = getWorkflow(id);
        assertEquals(winner.text("name"), finalRead.text("name"));
        assertEquals(winner.body().get("steps"), finalRead.body().get("steps"));
        assertEquals("\"3\"", finalRead.etag());
    }

    @Test
    void staleIfMatchOnDeleteReturns412AndKeepsWorkflow() {
        String dev = createEnvironment("Dev");
        String stage = createEnvironment("Stage");
        String test = createEnvironment("Test");
        String id = createWorkflow(workflowBody("Release path", "Main release route", dev, stage)).id();
        assertEquals(200, putWorkflow(id, workflowBody("Release path", "Main release route", dev, test),
                "\"1\"").status());

        assertProblem(deleteWorkflow(id, "\"1\""), 412, WORKFLOWS + "/" + id);

        Response remaining = getWorkflow(id);
        assertEquals(200, remaining.status());
        assertEquals("\"2\"", remaining.etag());
        assertEquals(2, remaining.body().get("steps").size());
    }

    @Test
    void workflowDeletedDuringConditionalUpdateReturns404() {
        String dev = createEnvironment("Dev");
        String stage = createEnvironment("Stage");
        String id = createWorkflow(workflowBody("Release path", "Main release route", dev, stage)).id();
        Connection holder = beginHeldTransaction();
        try {
            Mono.from(holder.createStatement("DELETE FROM workflows WHERE id = $1").bind(0,
                    java.util.UUID.fromString(id)).execute())
                    .flatMap(result -> Mono.from(result.getRowsUpdated()))
                    .block();

            CompletableFuture<Response> update = CompletableFuture.supplyAsync(() ->
                    putWorkflow(id, workflowBody("Route Alpha", "Alpha", dev, stage), "\"1\""));
            awaitLockWaiter("UPDATE%workflows%");

            Mono.from(holder.commitTransaction()).block();

            assertProblem(update.join(), 404, WORKFLOWS + "/" + id);
        } finally {
            Mono.from(holder.close()).block();
        }
        assertEquals(404, getWorkflow(id).status());
        assertEquals(0, scalar("SELECT count(*) FROM workflows"));
        assertEquals(0, scalar("SELECT count(*) FROM workflow_steps"));
    }

    /** Polls until a session waits on a lock for a statement matching the pattern, failing after a bounded time. */
    private void awaitLockWaiter(String statementPattern) {
        Instant deadline = Instant.now().plus(LOCK_WAIT_TIMEOUT);
        while (scalar("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' AND query ILIKE '"
                + statementPattern + "'") == 0) {
            assertTrue(Instant.now().isBefore(deadline), "no session waited on a lock for " + statementPattern);
            Thread.onSpinWait();
        }
    }
}
