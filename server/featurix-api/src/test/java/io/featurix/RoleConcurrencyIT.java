package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

import org.junit.jupiter.api.Test;

/**
 * Optimistic concurrency of the role API: {@code If-Match} on update, delete and both grant routes, the guarantee that
 * an environment rename writes no role row, and update-versus-grant races.
 */
class RoleConcurrencyIT extends AbstractRoleIT {

    private static final int RACE_ROUNDS = 20;

    @Test
    void matchingIfMatchUpdatesAndReturnsEtagTwo() {
        Response created = createRole("Auditor", "Reads everything");

        Response updated = putRole(created.id(), roleBody("Reviewer", "Reviews flags"), "\"1\"");

        assertEquals(200, updated.status());
        assertEquals("\"2\"", updated.etag());
        assertEquals("Reviewer", updated.text("name"));
    }

    @Test
    void staleIfMatchOnUpdateReturns412AndChangesNothing() {
        Response created = createRole("Auditor", "Reads everything");
        putRole(created.id(), roleBody("Auditor", "Second description"));
        Response before = getRole(created.id());
        assertEquals("\"2\"", before.etag());

        Response rejected = putRole(created.id(), roleBody("Changed", "Changed description"), "\"1\"");

        assertProblem(rejected, 412, ROLES + "/" + created.id());
        Response after = getRole(created.id());
        assertEquals("Auditor", after.text("name"));
        assertEquals("Second description", after.text("description"));
        assertEquals(before.body().path("grants"), after.body().path("grants"));
        assertEquals("\"2\"", after.etag());
    }

    @Test
    void staleIfMatchOnDeleteReturns412AndKeepsRole() {
        Response created = createRole("Auditor", "Reads everything");
        putRole(created.id(), roleBody("Auditor", "Second description"));

        Response rejected = deleteRole(created.id(), "\"1\"");

        assertProblem(rejected, 412, ROLES + "/" + created.id());
        Response after = getRole(created.id());
        assertEquals(200, after.status());
        assertEquals("\"2\"", after.etag());
    }

    @Test
    void staleIfMatchOnGrantAddReturns412AndChangesNothing() {
        Map<String, String> environments = fourEnvironments();
        Response created = createRole("Auditor", "Reads everything");
        putRole(created.id(), roleBody("Auditor", "Second description"));
        Response before = getRole(created.id());
        long rows = grantRows(created.id());

        Response rejected = addGrant(created.id(), "Edit-Flag", environments.get("Dev"), "\"1\"");

        assertProblem(rejected, 412, grantPath(created.id(), "Edit-Flag", environments.get("Dev")));
        Response after = getRole(created.id());
        assertEquals(before.body().path("grants"), after.body().path("grants"));
        assertEquals("\"2\"", after.etag());
        assertEquals(rows, grantRows(created.id()));
    }

    @Test
    void staleIfMatchOnGrantRemoveReturns412AndChangesNothing() {
        Map<String, String> environments = fourEnvironments();
        Response created = createRole("Auditor", "Reads everything");
        putRole(created.id(), roleBody("Auditor", "Second description"));
        Response before = getRole(created.id());
        assertTrue(grantsOf(before.body().path("grants")).contains("View-Flag@Dev"));

        Response rejected = removeGrant(created.id(), "View-Flag", environments.get("Dev"), "\"1\"");

        assertProblem(rejected, 412, grantPath(created.id(), "View-Flag", environments.get("Dev")));
        Response after = getRole(created.id());
        assertEquals(before.body().path("grants"), after.body().path("grants"));
        assertTrue(grantsOf(after.body().path("grants")).contains("View-Flag@Dev"));
        assertEquals("\"2\"", after.etag());
    }

    @Test
    void environmentRenameKeepsRoleEtagAndUpdatedAt() {
        Map<String, String> environments = fourEnvironments();
        Response created = createRole("Auditor", "Reads everything");
        Response before = getRole(created.id());
        String devId = environments.get("Dev");

        Response renamed = put(devId, "{\"name\":\"Development\"}");
        assertEquals(200, renamed.status());
        Response after = getRole(created.id());

        assertEquals("\"1\"", after.etag());
        assertEquals(before.text("updatedAt"), after.text("updatedAt"));
        assertEquals("1", text("SELECT version::text FROM roles WHERE id = '" + created.id() + "'"));
        long devGrants = after.body().path("grants").valueStream()
                .filter(grant -> devId.equals(grant.path("environment").path("id").asString()))
                .peek(grant -> assertEquals("Development", grant.path("environment").path("name").asString()))
                .count();
        assertEquals(4, devGrants);
        assertFalse(grantsOf(after.body().path("grants")).stream().anyMatch(grant -> grant.endsWith("@Dev")));
    }

    @Test
    void ifMatchOnGrantAddAndRemoveComparesAgainstTheLockedRow() {
        Map<String, String> environments = fourEnvironments();
        Response created = createRole("Auditor", "Reads everything");
        String dev = environments.get("Dev");

        Response added = addGrant(created.id(), "Edit-Flag", dev, "\"1\"");

        assertEquals(200, added.status());
        assertEquals("\"2\"", added.etag());

        Response staleRemoval = removeGrant(created.id(), "Edit-Flag", dev, "\"1\"");

        assertProblem(staleRemoval, 412, grantPath(created.id(), "Edit-Flag", dev));
        assertTrue(grantsOf(getRole(created.id()).body().path("grants")).contains("Edit-Flag@Dev"));
        assertEquals("\"2\"", getRole(created.id()).etag());
    }

    /** Probabilistic: an interleaving can be missed, a lost grant cannot be reported falsely. */
    @Test
    void concurrentRoleUpdateAndGrantAddNeverLoseTheGrant() {
        Map<String, String> environments = fourEnvironments();
        String dev = environments.get("Dev");
        for (int round = 0; round < RACE_ROUNDS; round++) {
            Response created = createRole("Racer", "Round " + round);
            CountDownLatch start = new CountDownLatch(1);
            int current = round;
            CompletableFuture<Response> update = CompletableFuture.supplyAsync(() -> {
                await(start);
                return putRole(created.id(), roleBody("Racer", "Updated " + current));
            });
            CompletableFuture<Response> add = CompletableFuture.supplyAsync(() -> {
                await(start);
                return addGrant(created.id(), "Edit-Flag", dev);
            });
            start.countDown();

            Response updated = update.join();
            Response added = add.join();

            assertEquals(200, updated.status(), "round " + round + " update");
            assertEquals(200, added.status(), "round " + round + " add");
            Response after = getRole(created.id());
            assertTrue(grantsOf(after.body().path("grants")).contains("Edit-Flag@Dev"), "round " + round);
            assertEquals("Updated " + round, after.text("description"), "round " + round);
            assertEquals("\"3\"", after.etag(), "round " + round);
            clearRoles();
        }
    }

    private void clearRoles() {
        execute("TRUNCATE TABLE roles CASCADE");
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while waiting for the start signal", e);
        }
    }
}
