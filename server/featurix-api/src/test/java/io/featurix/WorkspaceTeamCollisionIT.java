package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.function.Supplier;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A team add racing the delete of one of its parents. Allowed outcomes only: the delete wins, the add ends 200 or 404,
 * nothing is 5xx and no row is left. This does not prove the absence of deadlocks, and a user delete against a role
 * delete over the same team rows is not tested (a deadlock is possible there; see the design's residual risk).
 */
class WorkspaceTeamCollisionIT extends TeamFixtures {

    private static final int ROUNDS = 10;

    private void race(String kind, Supplier<Reply> delete, Supplier<Reply> add) {
        CountDownLatch start = new CountDownLatch(1);
        CompletableFuture<Reply> adding = CompletableFuture.supplyAsync(() -> {
            await(start);
            return add.get();
        });
        CompletableFuture<Reply> deleting = CompletableFuture.supplyAsync(() -> {
            await(start);
            return delete.get();
        });
        start.countDown();
        Reply added = adding.join();
        Reply deleted = deleting.join();

        assertEquals(204, deleted.status(), kind + " delete " + deleted.text());
        assertTrue(added.status() == 200 || added.status() == 404, kind + " add " + added.status());
    }

    @Test
    @DisplayName("WST-TEM-46 and WST-D-10 racing a team add against a role, user, environment and workspace delete")
    void racingRounds() {
        teamWorld();
        for (int round = 0; round < ROUNDS; round++) {
            String role = createRole("Racer" + round, "d").id();
            String user = registerUser("racer-" + round).id();
            String environment = createEnvironment("Env" + round);
            String workspace = text("SELECT id::text FROM workspaces WHERE name = 'Search team'");
            String dev = envs.get("Dev");

            race("role", () -> deleteAs(bootstrap(), ROLES + "/" + role),
                    () -> team(p, user, role, dev));
            assertEquals(0L, scalar("SELECT count(*) FROM workspace_team_assignments WHERE role_id = '" + role + "'"));

            String role2 = createRole("Keeper" + round, "d").id();
            race("environment", () -> deleteAs(bootstrap(), "/api/v1/environments/" + environment),
                    () -> team(p, user, role2, environment));
            assertEquals(0L, scalar("SELECT count(*) FROM workspace_team_assignments WHERE environment_id = '"
                    + environment + "'"));

            race("user", () -> deleteAs(bootstrap(), "/api/v1/users/" + user), () -> team(p, user, role2, dev));
            assertEquals(0L, scalar("SELECT count(*) FROM workspace_team_assignments WHERE user_id = '" + user + "'"));

            String other = registerUser("keeper-" + round).id();
            race("workspace", () -> deleteAs(bootstrap(), WORKSPACES + "/" + workspace),
                    () -> team(workspace, other, role2, dev));
            assertEquals(0L, scalar("SELECT count(*) FROM workspace_team_assignments WHERE workspace_id = '"
                    + workspace + "'"));
            // recreate the deleted workspace for the next round
            String workflow = text("SELECT id::text FROM workflows LIMIT 1");
            assertEquals(201, postAs(bootstrap(), WORKSPACES, "{\"name\":\"Search team\",\"description\":\"d\","
                    + "\"defaultWorkflowId\":\"" + workflow + "\"}").status());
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
