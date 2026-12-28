package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import io.r2dbc.spi.Connection;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

class WorkspaceConcurrencyIT extends AbstractWorkspaceIT {

    @Test
    void matchingIfMatchUpdatesAndReturnsNextEtag() {
        String workflow = workflowFixture();
        Response created = createWorkspace(workspaceBody("Team alpha", "Main team", workflow));

        Response updated = putWorkspace(created.id(), workspaceBody("Team beta", "Main team", workflow),
                created.etag());

        assertEquals(200, updated.status());
        assertEquals("\"2\"", updated.etag());
    }

    @Test
    void staleIfMatchOnUpdateReturns412AndChangesNothing() {
        String workflow = workflowFixture();
        Response created = createWorkspace(workspaceBody("Team alpha", "Main team", workflow));
        assertEquals(200, putWorkspace(created.id(), workspaceBody("Team beta", "Main team", workflow),
                created.etag()).status());

        Response stale = putWorkspace(created.id(), workspaceBody("Team gamma", "Main team", workflow),
                created.etag());

        assertProblem(stale, 412, WORKSPACES + "/" + created.id());
        assertEquals("Team beta", getWorkspace(created.id()).text("name"));
    }

    @Test
    void workspaceDeletedDuringConditionalUpdateReturns404() {
        String workflow = workflowFixture();
        Response created = createWorkspace(workspaceBody("Team alpha", "Main team", workflow));
        Connection holder = beginHeldTransaction();
        try {
            Mono.from(holder.createStatement("DELETE FROM workspaces WHERE id = $1")
                    .bind(0, UUID.fromString(created.id()))
                    .execute())
                    .flatMap(result -> Mono.from(result.getRowsUpdated()))
                    .block();
            CompletableFuture<Response> update = CompletableFuture.supplyAsync(() ->
                    putWorkspace(created.id(), workspaceBody("Team beta", "Main team", workflow), created.etag()));
            awaitLockWaiters(1);

            Mono.from(holder.commitTransaction()).block();
            Response result = update.join();

            assertEquals(404, result.status());
        } finally {
            Mono.from(holder.close()).block();
        }
    }

    @Test
    void staleIfMatchOnDeleteReturns412AndKeepsWorkspace() {
        String workflow = workflowFixture();
        Response created = createWorkspace(workspaceBody("Team alpha", "Main team", workflow));

        Response stale = deleteWorkspace(created.id(), "\"9\"");

        assertProblem(stale, 412, WORKSPACES + "/" + created.id());
        assertEquals(200, getWorkspace(created.id()).status());
    }
}
