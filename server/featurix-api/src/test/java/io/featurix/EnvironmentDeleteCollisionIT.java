package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

import io.r2dbc.spi.Connection;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

/**
 * An environment delete that collides with a workflow save never returns 5xx and never leaves a step pointing at a
 * missing environment. The two orderings are forced with held transactions; the unforced and deadlock rounds rely on
 * the invariants alone.
 */
class EnvironmentDeleteCollisionIT extends AbstractWorkflowIT {

    private static final Duration LOCK_WAIT_TIMEOUT = Duration.ofSeconds(10);
    private static final int UNFORCED_ROUNDS = 20;
    private static final int DEADLOCK_ROUNDS = 10;

    @Test
    void deleteCollidingWithSaveEndsIn201And409Or204And400() {
        deleteFirstEndsIn204AndA400Save();
        saveFirstEndsIn201AndA409Delete();
        unforcedRacesEndInOnePairOfOutcomes();
        deadlockGuardNeverReturnsAServerError();
    }

    /** The delete commits first; the save then locks the environment, finds it missing, and is refused with 400. */
    private void deleteFirstEndsIn204AndA400Save() {
        String unused = createEnvironment("Unused");
        String other = createEnvironment("Other");
        Connection holder = beginHeldTransaction();
        try {
            deleteRowInHolder(holder, unused);
            CompletableFuture<Response> save = CompletableFuture.supplyAsync(() ->
                    createWorkflow(workflowBody("Delete first", "Route", unused, other)));
            awaitLockWaiters(1);

            commit(holder);
            Response refused = save.join();

            assertEquals(400, refused.status());
            assertEquals("environmentIds[0]", refused.body().path("errors").get(0).path("field").asString());
            assertEquals("UNKNOWN_ENVIRONMENT", refused.body().path("errors").get(0).path("code").asString());
            assertEquals(404, get(PATH + "/" + unused).status());
            assertEquals("[]", listWorkflows().body().toString());
        } finally {
            close(holder);
        }
        clearAll();
    }

    /** The save locks both environments and waits on the name; the delete waits on the save's lock; the save wins. */
    private void saveFirstEndsIn201AndA409Delete() {
        String first = createEnvironment("Collide one");
        String second = createEnvironment("Collide two");
        Connection holder = beginHeldTransaction();
        try {
            insertWorkflowNameInHolder(holder, "Collide path");
            CompletableFuture<Response> save = CompletableFuture.supplyAsync(() ->
                    createWorkflow(workflowBody("Collide path", "Route", first, second)));
            awaitLockWaiters(1);
            CompletableFuture<Response> delete = CompletableFuture.supplyAsync(() -> delete(first));
            awaitLockWaiters(2);

            rollback(holder);
            Response saved = save.join();
            Response deleted = delete.join();

            assertEquals(201, saved.status());
            assertProblem(deleted, 409, PATH + "/" + first);
            assertEquals("The environment is used by these workflows: Collide path.", deleted.text("detail"));
            assertEquals(200, get(PATH + "/" + first).status());
        } finally {
            close(holder);
        }
        clearAll();
    }

    /** Unforced: a save and a delete race with no hold. Only the two orderings above may result. */
    private void unforcedRacesEndInOnePairOfOutcomes() {
        for (int round = 0; round < UNFORCED_ROUNDS; round++) {
            String target = createEnvironment("Race target");
            String keep = createEnvironment("Race keep");
            CountDownLatch start = new CountDownLatch(1);
            CompletableFuture<Response> save = CompletableFuture.supplyAsync(() -> {
                await(start);
                return createWorkflow(workflowBody("Race path", "Route", target, keep));
            });
            CompletableFuture<Response> delete = CompletableFuture.supplyAsync(() -> {
                await(start);
                return delete(target);
            });
            start.countDown();

            Response saved = save.join();
            Response deleted = delete.join();

            boolean saveFirst = saved.status() == 201 && deleted.status() == 409;
            boolean deleteFirst = saved.status() == 400 && deleted.status() == 204;
            assertTrue(saveFirst || deleteFirst,
                    "round " + round + " gave save " + saved.status() + " and delete " + deleted.status());
            assertNoDanglingSteps();
            clearAll();
        }
    }

    /** Repeated concurrent update, delete and rename of the same environments: no 5xx, no dangling step. */
    private void deadlockGuardNeverReturnsAServerError() {
        for (int round = 0; round < DEADLOCK_ROUNDS; round++) {
            String one = createEnvironment("Guard one");
            String two = createEnvironment("Guard two");
            String three = createEnvironment("Guard three");
            String id = createWorkflow(workflowBody("Guard path", "Route", one, two)).id();
            CountDownLatch start = new CountDownLatch(1);
            List<CompletableFuture<Integer>> requests = new ArrayList<>();
            requests.add(CompletableFuture.supplyAsync(() -> {
                await(start);
                return putWorkflow(id, workflowBody("Guard path", "Route", one, three)).status();
            }));
            requests.add(CompletableFuture.supplyAsync(() -> {
                await(start);
                return putWorkflow(id, workflowBody("Guard path", "Route", three, two)).status();
            }));
            requests.add(CompletableFuture.supplyAsync(() -> {
                await(start);
                return delete(two).status();
            }));
            String renamed = "{\"name\":\"Guard renamed " + round + "\"}";
            requests.add(CompletableFuture.supplyAsync(() -> {
                await(start);
                return putEnvironment("/" + one, renamed).status();
            }));
            start.countDown();
            for (CompletableFuture<Integer> request : requests) {
                int status = request.join();
                assertFalse(status >= 500, "round " + round + " returned " + status);
            }
            assertNoDanglingSteps();
            clearAll();
        }
    }

    /** Every step of every workflow names an environment that still exists. */
    private void assertNoDanglingSteps() {
        for (var workflow : listWorkflows().body()) {
            for (var step : workflow.get("steps")) {
                String environmentId = step.path("environmentId").asString();
                assertEquals(200, get(PATH + "/" + environmentId).status(),
                        "step references a missing environment " + environmentId);
            }
        }
    }

    private void deleteRowInHolder(Connection holder, String environmentId) {
        Mono.from(holder.createStatement("DELETE FROM environments WHERE id = $1")
                .bind(0, UUID.fromString(environmentId))
                .execute())
                .flatMap(result -> Mono.from(result.getRowsUpdated()))
                .block();
    }

    private void insertWorkflowNameInHolder(Connection holder, String name) {
        Mono.from(holder.createStatement("INSERT INTO workflows (id, name, description, version, created_at, "
                        + "updated_at) VALUES ($1, $2, 'Holder', 1, now(), now())")
                .bind(0, UUID.randomUUID())
                .bind(1, name)
                .execute())
                .flatMap(result -> Mono.from(result.getRowsUpdated()))
                .block();
    }

    private static void commit(Connection holder) {
        Mono.from(holder.commitTransaction()).block();
    }

    private static void rollback(Connection holder) {
        Mono.from(holder.rollbackTransaction()).block();
    }

    private static void close(Connection holder) {
        Mono.from(holder.close()).block();
    }

    /**
     * Polls until the given number of sessions wait on a lock, failing after a bounded time. Lock waits are the only
     * observable proof that a request reached the point it must be held at.
     */
    private void awaitLockWaiters(int expected) {
        Instant deadline = Instant.now().plus(LOCK_WAIT_TIMEOUT);
        while (scalar("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' "
                + "AND pid <> pg_backend_pid()") < expected) {
            assertTrue(Instant.now().isBefore(deadline), "expected " + expected + " sessions waiting on a lock");
            Thread.onSpinWait();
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
