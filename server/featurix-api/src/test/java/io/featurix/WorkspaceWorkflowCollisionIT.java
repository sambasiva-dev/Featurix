package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;

import io.r2dbc.spi.Connection;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

/**
 * Forces a workspace write and a workflow delete to meet on the same workflow row, then checks that the outcome is one
 * of the two serial orders and that no server error or dangling default workspace is ever left behind. The meeting is
 * forced by a held {@code FOR UPDATE} on the workflow row: the delete waits on it, then the write waits on the lock the
 * delete holds, so no test sleeps.
 */
class WorkspaceWorkflowCollisionIT extends AbstractWorkspaceIT {

    private static final int MIXED_OPERATIONS = 240;
    private static final Set<Integer> EXPECTED_STATUSES = Set.of(200, 201, 204, 400, 404, 409, 412);
    private static final String DANGLING_DEFAULTS = "SELECT count(*) FROM workspaces w "
            + "LEFT JOIN workflows f ON f.id = w.default_workflow_id WHERE f.id IS NULL";

    @Test
    void createCollidingWithDeleteOfItsDefaultWorkflowEndsIn201And409Or204And400() {
        String workflow = newWorkflow("Release path", environments());

        List<Response> outcome = raceAgainstDelete(workflow, () ->
                createWorkspace(workspaceBody("Team alpha", "Main team", workflow)));

        assertOneOrderWon(outcome.get(0), outcome.get(1), 201);
    }

    @Test
    void updateCollidingWithDeleteOfItsNewDefaultWorkflowEndsIn200And409Or204And400() {
        String[] environments = environments();
        String original = newWorkflow("Release path", environments);
        String target = newWorkflow("Hotfix path", environments);
        Response workspace = createWorkspace(workspaceBody("Team alpha", "Main team", original));

        List<Response> outcome = raceAgainstDelete(target, () ->
                putWorkspace(workspace.id(), workspaceBody("Team alpha", "Main team", target), workspace.etag()));

        assertOneOrderWon(outcome.get(0), outcome.get(1), 200);
    }

    @Test
    void noWorkspaceIsLeftPointingAtAMissingWorkflowAfterCollisions() {
        String[] environments = environments();
        for (int index = 0; index < 3; index++) {
            final int round = index;
            String workflow = newWorkflow("Create round " + round, environments);
            List<Response> created = raceAgainstDelete(workflow, () ->
                    createWorkspace(workspaceBody("Create " + round, "Main team", workflow)));
            assertOneOrderWon(created.get(0), created.get(1), 201);

            String original = newWorkflow("Original " + round, environments);
            String target = newWorkflow("Target " + round, environments);
            Response workspace = createWorkspace(workspaceBody("Update " + round, "Main team", original));
            List<Response> updated = raceAgainstDelete(target, () ->
                    putWorkspace(workspace.id(), workspaceBody("Update " + round, "Main team", target),
                            workspace.etag()));
            assertOneOrderWon(updated.get(0), updated.get(1), 200);
        }

        assertEquals(0L, scalar(DANGLING_DEFAULTS));
    }

    @Test
    void mixedWorkspaceAndWorkflowOperationsNeverReturnAServerError() throws Exception {
        String[] environments = environments();
        List<String> workflows = new CopyOnWriteArrayList<>();
        List<String> workspaces = new CopyOnWriteArrayList<>();
        for (int index = 0; index < 4; index++) {
            workflows.add(newWorkflow("Route " + index, environments));
        }
        Random random = new Random(20261228L);
        List<Supplier<Response>> operations = new ArrayList<>();
        for (int op = 0; op < MIXED_OPERATIONS; op++) {
            int kind = random.nextInt(10);
            int slot = random.nextInt(1000);
            int team = random.nextInt(12);
            operations.add(() -> mixedOperation(kind, slot, team, environments, workflows, workspaces));
        }

        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<Response>> futures = new ArrayList<>();
            for (Supplier<Response> operation : operations) {
                futures.add(pool.submit(operation::get));
            }
            for (Future<Response> future : futures) {
                Response response = future.get();
                if (response != null) {
                    assertTrue(EXPECTED_STATUSES.contains(response.status()),
                            "unexpected status " + response.status() + " " + response.body());
                }
            }
        } finally {
            pool.shutdownNow();
        }

        assertEquals(0L, scalar(DANGLING_DEFAULTS));
        assertEquals(200, listWorkspaces().status());
    }

    /**
     * Runs one workspace write and one workflow delete against the same workflow row, in an order forced by a held
     * lock. Returns the write's response first and the delete's second.
     */
    private List<Response> raceAgainstDelete(String workflowId, Supplier<Response> write) {
        Connection holder = beginHeldTransaction();
        try {
            lockWorkflowRow(holder, workflowId);
            CompletableFuture<Response> delete = CompletableFuture.supplyAsync(() -> deleteWorkflow(workflowId));
            awaitLockWaiters(1);
            CompletableFuture<Response> written = CompletableFuture.supplyAsync(write);
            awaitLockWaiters(2);
            Mono.from(holder.commitTransaction()).block();
            return List.of(written.join(), delete.join());
        } finally {
            Mono.from(holder.close()).block();
        }
    }

    /**
     * Accepts exactly the two serial orders. Write first: the write succeeds and the delete is refused as in use.
     * Delete first: the delete succeeds and the write is refused because its default workflow is gone.
     */
    private static void assertOneOrderWon(Response write, Response delete, int writeSucceeded) {
        boolean writeFirst = write.status() == writeSucceeded && delete.status() == 409
                && "Workflow in use".equals(delete.body().path("title").asString());
        boolean deleteFirst = delete.status() == 204 && write.status() == 400
                && "UNKNOWN_WORKFLOW".equals(write.body().path("errors").get(0).path("code").asString());
        assertTrue(writeFirst || deleteFirst,
                "write " + write.status() + " " + write.body() + "; delete " + delete.status() + " " + delete.body());
    }

    private Response mixedOperation(int kind, int slot, int team, String[] environments, List<String> workflows,
            List<String> workspaces) {
        String name = "Team " + team;
        if (kind < 4) {
            String workflow = pick(workflows, slot);
            if (workflow == null) {
                return null;
            }
            Response created = createWorkspace(workspaceBody(name, "Mixed", workflow));
            if (created.status() == 201) {
                workspaces.add(created.id());
            }
            return created;
        }
        if (kind < 6) {
            String workspace = pick(workspaces, slot);
            String workflow = pick(workflows, slot + 1);
            if (workspace == null || workflow == null) {
                return null;
            }
            return putWorkspace(workspace, workspaceBody(name, "Changed", workflow));
        }
        if (kind < 8) {
            String workspace = pick(workspaces, slot);
            return workspace == null ? null : deleteWorkspace(workspace);
        }
        if (kind == 8) {
            String workflow = pick(workflows, slot);
            return workflow == null ? null : deleteWorkflow(workflow);
        }
        Response created = createWorkflow(workflowBody("Route " + slot, "Mixed", environments[0], environments[1]));
        if (created.status() == 201) {
            workflows.add(created.id());
        }
        return created;
    }

    private static String pick(List<String> ids, int slot) {
        if (ids.isEmpty()) {
            return null;
        }
        return ids.get(Math.floorMod(slot, ids.size()));
    }

    private String[] environments() {
        return new String[] {createEnvironment("Dev"), createEnvironment("Test"), createEnvironment("Stage"),
                createEnvironment("Production")};
    }

    private String newWorkflow(String name, String[] environments) {
        Response created = createWorkflow(workflowBody(name, "Route", environments[0], environments[1]));
        assertEquals(201, created.status());
        return created.id();
    }

    /** Holds the workflow row for update, so a delete of it and a key-share lock on it must wait. */
    private static void lockWorkflowRow(Connection holder, String workflowId) {
        Mono.from(holder.createStatement("SELECT id FROM workflows WHERE id = $1 FOR UPDATE")
                        .bind(0, UUID.fromString(workflowId))
                        .execute())
                .flatMapMany(result -> result.map((row, metadata) -> row.get(0)))
                .then()
                .block();
    }
}
