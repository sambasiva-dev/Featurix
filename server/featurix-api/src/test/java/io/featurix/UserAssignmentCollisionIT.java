package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.function.Supplier;

import io.r2dbc.spi.Connection;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

/**
 * An assignment add that collides with the delete of its role, environment or user. The assertions cover allowed
 * outcomes only: the delete always wins, the add ends 200 or 404, nothing is 5xx and no assignment is left behind.
 * They do not prove the absence of deadlocks; the lock order is reasoned in the design, not measured here. The
 * deterministic cases hold a {@code FOR KEY SHARE} lock from JDBC so the delete queues behind it.
 */
@Tag("integration")
class UserAssignmentCollisionIT extends AbstractUserIT {

    private static final int ROUNDS = 20;

    @Test
    @DisplayName("UAC-USR-48 assignment add versus role delete [WST-USR-10]")
    void addVersusRoleDelete() {
        String dev = createEnvironment("Dev");
        String user = registerUser("u-1").id();
        String role = createRole("Racer", "Doomed").id();

        heldCollision("roles", role, () -> deleteRole(role), () -> assign(user, role, dev));

        assertEquals(0L, scalar("SELECT count(*) FROM user_role_assignments WHERE role_id = '" + role + "'"));
        assertEquals(404, getRole(role).status());
    }

    @Test
    @DisplayName("UAC-D-15 assignment add versus environment delete")
    void addVersusEnvironmentDelete() {
        String target = createEnvironment("Target");
        String user = registerUser("u-1").id();
        String role = createRole("Racer", "Keeps").id();

        heldCollision("environments", target, () -> delete(target), () -> assign(user, role, target));

        assertEquals(0L, scalar("SELECT count(*) FROM user_role_assignments WHERE environment_id = '" + target
                + "'"));
    }

    @Test
    @DisplayName("UAC-D-15 assignment add versus user delete")
    void addVersusUserDelete() {
        String dev = createEnvironment("Dev");
        String user = registerUser("u-1").id();
        String role = createRole("Racer", "Keeps").id();

        heldCollision("users", user, () -> deleteUser(user), () -> assign(user, role, dev));

        assertEquals(0L, scalar("SELECT count(*) FROM user_role_assignments WHERE user_id = '" + user + "'"));
        assertEquals(404, getUser(user).status());
    }

    @Test
    @DisplayName("UAC-USR-50 racing rounds end in allowed outcomes [WST-USR-12]")
    void racingRounds() {
        for (int round = 0; round < ROUNDS; round++) {
            String dev = createEnvironment("Dev");
            String user = registerUser("u-" + round).id();
            String role = createRole("Racer", "Round " + round).id();
            CountDownLatch start = new CountDownLatch(1);
            CompletableFuture<Response> add = CompletableFuture.supplyAsync(() -> {
                await(start);
                return assign(user, role, dev);
            });
            CompletableFuture<Response> remove = CompletableFuture.supplyAsync(() -> {
                await(start);
                return deleteRole(role);
            });
            start.countDown();

            Response added = add.join();
            Response deleted = remove.join();

            assertEquals(204, deleted.status(), "round " + round + " delete");
            assertTrue(added.status() == 200 || added.status() == 404, "round " + round + " add " + added.status());
            assertEquals(0L, scalar("SELECT count(*) FROM user_role_assignments WHERE role_id = '" + role + "'"));
            clearAll();
        }
    }

    /**
     * Holds a shared key lock on the parent row, queues the delete behind it, fires the add, then releases. The
     * delete must end 204 and the add 200 or 404.
     */
    private void heldCollision(String table, String id, Supplier<Response> delete, Supplier<Response> add) {
        Connection holder = beginHeldTransaction();
        try {
            Mono.from(holder.createStatement("SELECT 1 FROM " + table + " WHERE id = '" + id + "' FOR KEY SHARE")
                    .execute()).flatMap(result -> Mono.from(result.getRowsUpdated())).block();
            CompletableFuture<Response> deleting = CompletableFuture.supplyAsync(delete);
            awaitLockWaiters(1);
            CompletableFuture<Response> adding = CompletableFuture.supplyAsync(add);

            Mono.from(holder.commitTransaction()).block();
            Response deleted = deleting.join();
            Response added = adding.join();

            assertEquals(204, deleted.status());
            assertTrue(added.status() == 200 || added.status() == 404, "add gave " + added.status());
        } finally {
            Mono.from(holder.close()).block();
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
