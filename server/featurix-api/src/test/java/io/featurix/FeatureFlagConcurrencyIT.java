package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import io.featurix.AbstractApiIT.Response;
import io.r2dbc.spi.Connection;
import io.r2dbc.spi.Statement;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

/**
 * Races through the real host, the database and its pool.
 *
 * <p>Each race holds one contended row lock inside an open transaction owned by the test. The competing writers run on
 * their own threads. The test waits, with a bounded poll of {@code pg_stat_activity} and no fixed sleep, until the
 * expected writers are blocked on that lock; then it commits the holder, joins the writers, and asserts the allowed
 * outcome set and the invariants. It never asserts which writer wins.
 */
@Tag("integration")
class FeatureFlagConcurrencyIT extends AbstractFeatureFlagIT {

    private static final List<List<Integer>> CREATE_OR_SHARE = List.of(List.of(201, 409), List.of(409, 200));

    @Test
    void twoCreatesOfOneNameInOneWorkspaceLetExactlyOneThrough() {
        String owner = workspace("Payments team");
        Connection holder = beginHeldTransaction();
        try {
            holdWorkspace(holder, owner);
            CompletableFuture<Response> lower = async(() ->
                    createFlag(flagBody("canary-flag", owner, "BOOLEAN", BOOLEAN_VALUE)));
            CompletableFuture<Response> upper = async(() ->
                    createFlag(flagBody("CANARY-FLAG", owner, "BOOLEAN", BOOLEAN_VALUE)));
            awaitLockWaiters(2);
            commit(holder);

            assertOneOf(List.of(List.of(201, 409), List.of(409, 201)), lower.join().status(), upper.join().status());
            assertEquals(1L, scalar("SELECT count(*) FROM feature_flags WHERE workspace_id = '" + owner + "'"));
        } finally {
            close(holder);
        }
        assertInvariants();
    }

    @Test
    void createOfAnOwnedNameAndShareOfSameNameIntoOneWorkspaceSerialise() {
        String target = workspace("Payments team");
        String source = workspace("Search team");
        String existing = createOk(flagBody("clash-name", source, "BOOLEAN", BOOLEAN_VALUE)).id();
        Connection holder = beginHeldTransaction();
        try {
            holdWorkspace(holder, target);
            CompletableFuture<Response> create = async(() ->
                    createFlag(flagBody("clash-name", target, "BOOLEAN", BOOLEAN_VALUE)));
            CompletableFuture<Response> share = async(() ->
                    putFlag(existing, flagBody("clash-name", source, "BOOLEAN", BOOLEAN_VALUE, shares(target), null)));
            awaitLockWaiters(2);
            commit(holder);

            assertOneOf(CREATE_OR_SHARE, create.join().status(), share.join().status());
        } finally {
            close(holder);
        }
        assertEquals(1L, scalar("SELECT count(*) FROM feature_flags f WHERE f.name = 'CLASH-NAME'"
                + " AND (f.workspace_id = '" + target + "' OR f.id IN (SELECT feature_flag_id FROM"
                + " feature_flag_shares WHERE workspace_id = '" + target + "'))"));
        assertInvariants();
    }

    @Test
    void shareOfAFlagIntoAWorkspaceRacingARenameOfItsOwnedFlagSerialise() {
        String target = workspace("Payments team");
        String source = workspace("Search team");
        String shared = createOk(flagBody("shared-one", source, "BOOLEAN", BOOLEAN_VALUE)).id();
        String renamed = createOk(flagBody("old-name", target, "BOOLEAN", BOOLEAN_VALUE)).id();
        Connection holder = beginHeldTransaction();
        try {
            holdWorkspace(holder, target);
            CompletableFuture<Response> share = async(() ->
                    putFlag(shared, flagBody("shared-one", source, "BOOLEAN", BOOLEAN_VALUE, shares(target), null)));
            CompletableFuture<Response> rename = async(() ->
                    putFlag(renamed, flagBody("shared-one", target, "BOOLEAN", BOOLEAN_VALUE)));
            awaitLockWaiters(2);
            commit(holder);

            assertOneOf(List.of(List.of(200, 409), List.of(409, 200)), share.join().status(), rename.join().status());
        } finally {
            close(holder);
        }
        assertInvariants();
    }

    @Test
    void ownerChangeIntoAWorkspaceRacingACreateOfTheSameNameThere() {
        String from = workspace("Billing team");
        String into = workspace("Search team");
        String moving = createOk(flagBody("move-me", from, "BOOLEAN", BOOLEAN_VALUE)).id();
        Connection holder = beginHeldTransaction();
        try {
            holdWorkspace(holder, into);
            CompletableFuture<Response> move = async(() ->
                    putFlag(moving, flagBody("move-me", into, "BOOLEAN", BOOLEAN_VALUE)));
            CompletableFuture<Response> create = async(() ->
                    createFlag(flagBody("move-me", into, "BOOLEAN", BOOLEAN_VALUE)));
            awaitLockWaiters(2);
            commit(holder);

            assertOneOf(List.of(List.of(200, 409), List.of(409, 201)), move.join().status(), create.join().status());
        } finally {
            close(holder);
        }
        assertInvariants();
    }

    @Test
    void renameWithAKeptShareTargetRacingACreateOfTheNewNameInThatTarget() {
        String owner = workspace("Search team");
        String target = workspace("Payments team");
        String flag = createOk(flagBody("old-name", owner, "BOOLEAN", BOOLEAN_VALUE, shares(target), null)).id();
        Connection holder = beginHeldTransaction();
        try {
            holdWorkspace(holder, target);
            CompletableFuture<Response> rename = async(() ->
                    putFlag(flag, flagBody("new-name", owner, "BOOLEAN", BOOLEAN_VALUE, shares(target), null)));
            CompletableFuture<Response> create = async(() ->
                    createFlag(flagBody("new-name", target, "BOOLEAN", BOOLEAN_VALUE)));
            awaitLockWaiters(2);
            commit(holder);

            assertOneOf(List.of(List.of(200, 409), List.of(409, 201)), rename.join().status(), create.join().status());
        } finally {
            close(holder);
        }
        assertInvariants();
    }

    @Test
    void shareIntoAWorkspaceRacingItsDeleteLeavesNoDanglingShare() {
        String target = workspace("Payments team");
        String owner = workspace("Search team");
        String flag = createOk(flagBody("share-probe", owner, "BOOLEAN", BOOLEAN_VALUE)).id();
        Connection holder = beginHeldTransaction();
        try {
            holdWorkspace(holder, target);
            CompletableFuture<Response> share = async(() ->
                    putFlag(flag, flagBody("share-probe", owner, "BOOLEAN", BOOLEAN_VALUE, shares(target), null)));
            CompletableFuture<Response> delete = async(() -> deleteWorkspace(target));
            awaitLockWaiters(2);
            commit(holder);

            Response shared = share.join();
            Response deleted = delete.join();
            assertOneOf(List.of(List.of(200, 409), List.of(400, 204)), shared.status(), deleted.status());
            if (shared.status() == 400) {
                assertFieldError(shared, 400, "sharedWorkspaces[0]", "UNKNOWN_WORKSPACE");
            }
            if (deleted.status() == 409) {
                assertTrue(deleted.text("detail").contains("SHARE-PROBE"), deleted.text("detail"));
            } else {
                assertEquals(0L, scalar("SELECT count(*) FROM workspaces WHERE id = '" + target + "'"));
            }
        } finally {
            close(holder);
        }
        assertInvariants();
    }

    @Test
    void createIntoAWorkspaceRacingItsDeleteLeavesNoFlagForAMissingWorkspace() {
        String owner = workspace("Payments team");
        Connection holder = beginHeldTransaction();
        try {
            holdWorkspace(holder, owner);
            CompletableFuture<Response> create = async(() ->
                    createFlag(flagBody("owned-probe", owner, "BOOLEAN", BOOLEAN_VALUE)));
            CompletableFuture<Response> delete = async(() -> deleteWorkspace(owner));
            awaitLockWaiters(2);
            commit(holder);

            Response created = create.join();
            Response deleted = delete.join();
            assertOneOf(List.of(List.of(201, 409), List.of(400, 204)), created.status(), deleted.status());
            if (created.status() == 400) {
                assertFieldError(created, 400, "workspaceId", "UNKNOWN_WORKSPACE");
            }
            if (deleted.status() == 409) {
                assertTrue(deleted.text("detail").contains("OWNED-PROBE"), deleted.text("detail"));
            }
        } finally {
            close(holder);
        }
        assertInvariants();
    }

    /**
     * Two PUTs of one flag race on its version. Without If-Match the stale writer repeats its attempt after the other
     * commits; the retry is the version guard at work. The retried attempt re-reads the renamed row and then applies its
     * own submitted body, so the stored name is the submitted name and the version is three.
     */
    @Test
    void shareRetriesAgainstARenamedFlagAndAppliesItsBodyOnTheNewVersion() {
        String owner = workspace("Payments team");
        String target = workspace("Search team");
        String flag = createOk(flagBody("share-me", owner, "BOOLEAN", BOOLEAN_VALUE)).id();
        Connection holder = beginHeldTransaction();
        try {
            holdFlag(holder, flag);
            CompletableFuture<Response> share = async(() ->
                    putFlag(flag, flagBody("share-me", owner, "BOOLEAN", BOOLEAN_VALUE, shares(target), null)));
            awaitLockWaiters(1);
            runOn(holder, "UPDATE feature_flags SET name = $1, version = version + 1 WHERE id = $2",
                    "RENAMED-FLAG", UUID.fromString(flag));
            commit(holder);

            Response shared = share.join();
            assertEquals(200, shared.status(), () -> "share did not apply: " + shared.body());
            assertEquals("\"3\"", shared.etag());
            assertEquals(3L, scalar("SELECT version FROM feature_flags WHERE id = '" + flag + "'"));
            assertEquals(List.of(target), sharedOf(getFlag(flag)));
            assertEquals("SHARE-ME", text("SELECT name FROM feature_flags WHERE id = '" + flag + "'"));
        } finally {
            close(holder);
        }
        assertInvariants();
    }

    @Test
    void writersInOppositeLockOrdersNeverDeadlockOverFiftyIterations() {
        String x = workspace("Payments team");
        String y = workspace("Search team");
        for (int iteration = 0; iteration < 50; iteration++) {
            String first = String.format("lock-a-%02d", iteration);
            String second = String.format("lock-b-%02d", iteration);
            Connection holder = beginHeldTransaction();
            try {
                holdWorkspace(holder, x);
                CompletableFuture<Response> a = async(() ->
                        createFlag(flagBody(first, x, "BOOLEAN", BOOLEAN_VALUE, shares(y), null)));
                CompletableFuture<Response> b = async(() ->
                        createFlag(flagBody(second, y, "BOOLEAN", BOOLEAN_VALUE, shares(x), null)));
                awaitLockWaiters(2);
                commit(holder);

                assertEquals(201, a.join().status(), "iteration " + iteration + " writer A must not deadlock");
                assertEquals(201, b.join().status(), "iteration " + iteration + " writer B must not deadlock");
            } finally {
                close(holder);
            }
        }
        assertEquals(100L, scalar("SELECT count(*) FROM feature_flags"));
        assertInvariants();
    }

    /**
     * Two PUTs without If-Match on one flag, one changing only status and one changing only value. Both bodies are full
     * replacements, so the final state must equal one of them exactly, and both writes must have applied (version 3).
     */
    @Test
    void twoUnconditionedPutsOfOneFlagLoseNoUpdate() {
        String owner = workspace("Payments team");
        String flag = createOk(flagBody("contend-me", owner, "BOOLEAN", BOOLEAN_VALUE)).id();
        Connection holder = beginHeldTransaction();
        try {
            holdFlag(holder, flag);
            CompletableFuture<Response> statusOnly = async(() ->
                    putFlag(flag, flagBody("contend-me", DESCRIPTION, owner, "BOOLEAN", BOOLEAN_VALUE, null, "true")));
            CompletableFuture<Response> valueOnly = async(() ->
                    putFlag(flag, flagBody("contend-me", DESCRIPTION, owner, "BOOLEAN", "{\"enabled\":false}", null,
                            "false")));
            awaitLockWaiters(2);
            commit(holder);

            assertEquals(200, statusOnly.join().status());
            assertEquals(200, valueOnly.join().status());
            Response stored = getFlag(flag);
            assertEquals("\"3\"", stored.etag());
            boolean statusOnlyLast = stored.body().path("status").asBoolean()
                    && stored.body().path("value").equals(json("{\"enabled\":true}"));
            boolean valueOnlyLast = !stored.body().path("status").asBoolean()
                    && stored.body().path("value").equals(json("{\"enabled\":false}"));
            assertTrue(statusOnlyLast || valueOnlyLast, () -> "final state matches neither body: " + stored.body());
        } finally {
            close(holder);
        }
        assertInvariants();
    }

    private static CompletableFuture<Response> async(Supplier<Response> request) {
        return CompletableFuture.supplyAsync(request);
    }

    /** Holds the NO KEY UPDATE lock that a writer of a workspace takes, until the holder commits. */
    private static void holdWorkspace(Connection holder, String workspaceId) {
        holdRow(holder, "SELECT id FROM workspaces WHERE id = $1 FOR NO KEY UPDATE", workspaceId);
    }

    /** Holds the row lock of one flag, until the holder commits. */
    private static void holdFlag(Connection holder, String flagId) {
        holdRow(holder, "SELECT id FROM feature_flags WHERE id = $1 FOR UPDATE", flagId);
    }

    private static void holdRow(Connection holder, String sql, String id) {
        Mono.from(holder.createStatement(sql).bind(0, UUID.fromString(id)).execute())
                .flatMapMany(result -> result.map((row, metadata) -> row.get(0)))
                .collectList()
                .block();
    }

    private static void runOn(Connection connection, String sql, Object... binds) {
        Statement statement = connection.createStatement(sql);
        for (int index = 0; index < binds.length; index++) {
            statement.bind(index, binds[index]);
        }
        Mono.from(statement.execute())
                .flatMap(result -> Mono.from(result.getRowsUpdated()))
                .block();
    }

    private static void commit(Connection holder) {
        Mono.from(holder.commitTransaction()).block();
    }

    private static void close(Connection connection) {
        Mono.from(connection.close()).block();
    }
}
