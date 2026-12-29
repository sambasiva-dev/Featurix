package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

import io.r2dbc.spi.Connection;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

/**
 * Role changes that collide with an environment delete, or with a role delete, never return 5xx and never leave a
 * grant pointing at a missing environment or role. The two orderings of the add-versus-delete race are forced with
 * held transactions and lock waits observed in {@code pg_stat_activity} (no sleeps); the unforced rounds rely on the
 * invariants alone and are probabilistic: they can miss an interleaving but cannot report a false failure.
 */
class RoleEnvironmentCollisionIT extends AbstractRoleIT {

    private static final int UNFORCED_ROUNDS = 20;

    @Test
    void grantAddCollidingWithEnvironmentDeleteEndsIn204And200Or404() {
        deleteFirstEndsIn404Add();
        addFirstEndsIn200AddThen204Delete();
        unforcedRacesEndInOnePairOfOutcomes();
    }

    /** The delete is held uncommitted; the add waits on the environment lock, then finds it gone: 404. */
    private void deleteFirstEndsIn404Add() {
        String collideA = createEnvironment("Collide A");
        String role = createRole("Auditor", "Reads everything").id();
        Connection holder = beginHeldTransaction();
        try {
            execute(holder, "DELETE FROM environments WHERE id = '" + collideA + "'");
            CompletableFuture<Response> add = CompletableFuture.supplyAsync(() ->
                    addGrant(role, "Edit-Flag", collideA));
            awaitLockWaiters(1);

            commit(holder);
            Response refused = add.join();

            assertProblem(refused, 404, grantPath(role, "Edit-Flag", collideA));
            assertEquals(404, get(PATH + "/" + collideA).status());
            assertEquals(0, scalar("SELECT count(*) FROM role_grants WHERE environment_id = '" + collideA + "'"));
            assertNoDanglingGrants();
        } finally {
            close(holder);
        }
        clearAll();
    }

    /** The add holds a compatible lock first; the delete waits for it, then cascades the committed grant away. */
    private void addFirstEndsIn200AddThen204Delete() {
        String collideB = createEnvironment("Collide B");
        String role = createRole("Auditor", "Reads everything").id();
        Connection holder = beginHeldTransaction();
        try {
            execute(holder, "SELECT 1 FROM environments WHERE id = '" + collideB + "' FOR KEY SHARE");
            Response added = addGrant(role, "Edit-Flag", collideB);
            assertEquals(200, added.status());
            assertTrue(grantsOf(added.body().path("grants")).contains("Edit-Flag@Collide B"));

            CompletableFuture<Response> delete = CompletableFuture.supplyAsync(() -> delete(collideB));
            awaitLockWaiters(1);
            rollback(holder);
            Response deleted = delete.join();

            assertEquals(204, deleted.status());
            assertEquals(0, scalar("SELECT count(*) FROM role_grants WHERE environment_id = '" + collideB + "'"));
            assertNoDanglingGrants();
        } finally {
            close(holder);
        }
        clearAll();
    }

    private void unforcedRacesEndInOnePairOfOutcomes() {
        for (int round = 0; round < UNFORCED_ROUNDS; round++) {
            String target = createEnvironment("Race target");
            String role = createRole("Racer", "Round " + round).id();
            CountDownLatch start = new CountDownLatch(1);
            CompletableFuture<Response> add = CompletableFuture.supplyAsync(() -> {
                await(start);
                return addGrant(role, "Edit-Flag", target);
            });
            CompletableFuture<Response> delete = CompletableFuture.supplyAsync(() -> {
                await(start);
                return delete(target);
            });
            start.countDown();

            Response added = add.join();
            Response deleted = delete.join();

            assertEquals(204, deleted.status(), "round " + round + " delete");
            assertTrue(added.status() == 200 || added.status() == 404,
                    "round " + round + " add gave " + added.status());
            assertEquals(0, scalar("SELECT count(*) FROM role_grants WHERE environment_id = '" + target + "'"));
            assertNoDanglingGrants();
            clearAll();
        }
    }

    @Test
    void noGrantPointsAtAMissingEnvironmentAfterCollisions() {
        for (int round = 0; round < UNFORCED_ROUNDS; round++) {
            String keep = createEnvironment("Keep");
            String middle = createEnvironment("Middle");
            String doomed = createEnvironment("Doomed");
            String existing = createRole("Existing", "Round " + round).id();
            CountDownLatch start = new CountDownLatch(1);
            List<CompletableFuture<Response>> requests = new ArrayList<>();
            requests.add(CompletableFuture.supplyAsync(() -> {
                await(start);
                return createRole("Created", "Round");
            }));
            requests.add(CompletableFuture.supplyAsync(() -> {
                await(start);
                return addGrant(existing, "Edit-Flag", doomed);
            }));
            requests.add(CompletableFuture.supplyAsync(() -> {
                await(start);
                return addGrant(existing, "Edit-Flag", middle);
            }));
            requests.add(CompletableFuture.supplyAsync(() -> {
                await(start);
                return delete(doomed);
            }));
            start.countDown();

            for (CompletableFuture<Response> request : requests) {
                assertFalse(request.join().status() >= 500, "round " + round + " returned a server error");
            }
            assertEquals(404, get(PATH + "/" + doomed).status());
            assertEquals(200, get(PATH + "/" + keep).status());
            assertNoDanglingGrants();
            clearAll();
        }
    }

    /** Forced: the add holds the role lock first and the delete queues behind it; then unforced rounds. */
    @Test
    void grantAddRacingRoleDeleteEndsIn200Then204Or404() {
        String dev = createEnvironment("Dev");
        String role = createRole("Auditor", "Reads everything").id();
        Connection holder = beginHeldTransaction();
        try {
            execute(holder, "SELECT 1 FROM roles WHERE id = '" + role + "' FOR NO KEY UPDATE");
            CompletableFuture<Response> add = CompletableFuture.supplyAsync(() -> addGrant(role, "Edit-Flag", dev));
            awaitLockWaiters(1);
            CompletableFuture<Response> delete = CompletableFuture.supplyAsync(() -> deleteRole(role));
            awaitLockWaiters(2);

            rollback(holder);
            Response added = add.join();
            Response deleted = delete.join();

            assertEquals(200, added.status());
            assertTrue(grantsOf(added.body().path("grants")).contains("Edit-Flag@Dev"));
            assertEquals(204, deleted.status());
            assertEquals(404, getRole(role).status());
            assertEquals(0, grantRows(role));
        } finally {
            close(holder);
        }
        clearAll();

        for (int round = 0; round < UNFORCED_ROUNDS; round++) {
            String env = createEnvironment("Dev");
            String racer = createRole("Racer", "Round " + round).id();
            CountDownLatch start = new CountDownLatch(1);
            CompletableFuture<Response> racingAdd = CompletableFuture.supplyAsync(() -> {
                await(start);
                return addGrant(racer, "Edit-Flag", env);
            });
            CompletableFuture<Response> racingDelete = CompletableFuture.supplyAsync(() -> {
                await(start);
                return deleteRole(racer);
            });
            start.countDown();

            Response added = racingAdd.join();
            Response deleted = racingDelete.join();

            assertEquals(204, deleted.status(), "round " + round + " delete");
            assertTrue(added.status() == 200 || added.status() == 404,
                    "round " + round + " add gave " + added.status());
            assertEquals(0, scalar("SELECT count(*) FROM role_grants WHERE role_id = '" + racer + "'"));
            clearAll();
        }
    }

    @Test
    void createRoleRacingEnvironmentDeleteLeavesNoGrantOnTheDeletedEnvironment() {
        for (int round = 0; round < UNFORCED_ROUNDS; round++) {
            createEnvironment("Keep");
            String target = createEnvironment("Target");
            CountDownLatch start = new CountDownLatch(1);
            CompletableFuture<Response> create = CompletableFuture.supplyAsync(() -> {
                await(start);
                return createRole("Racer", "Round");
            });
            CompletableFuture<Response> delete = CompletableFuture.supplyAsync(() -> {
                await(start);
                return delete(target);
            });
            start.countDown();

            Response created = create.join();
            Response deleted = delete.join();

            assertEquals(201, created.status(), "round " + round + " create");
            assertEquals(204, deleted.status(), "round " + round + " delete");
            assertEquals(0, scalar("SELECT count(*) FROM role_grants WHERE environment_id = '" + target + "'"));
            assertNoDanglingGrants();
            clearAll();
        }
    }

    private static void execute(Connection holder, String sql) {
        Mono.from(holder.createStatement(sql).execute())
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

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while waiting to start", exception);
        }
    }
}
