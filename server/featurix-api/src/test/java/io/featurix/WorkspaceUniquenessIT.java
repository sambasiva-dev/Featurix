package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;

class WorkspaceUniquenessIT extends AbstractWorkspaceIT {

    @Test
    void createWithNameDifferingOnlyInCaseReturns409() {
        String workflow = workflowFixture();
        createWorkspace(workspaceBody("Team alpha", "Main team", workflow));

        Response duplicate = createWorkspace(workspaceBody("TEAM ALPHA", "Second team", workflow));

        assertProblem(duplicate, 409, WORKSPACES);
        assertEquals("Workspace name conflict", duplicate.body().path("title").asString());
        assertEquals(1, listWorkspaces().body().size());
    }

    @Test
    void renameToAnotherWorkspacesNameReturns409AndKeepsEverything() {
        String workflow = workflowFixture();
        createWorkspace(workspaceBody("Team alpha", "Main team", workflow));
        Response beta = createWorkspace(workspaceBody("Team beta", "Second team", workflow));

        Response renamed = putWorkspace(beta.id(), workspaceBody("team ALPHA", "Second team", workflow), beta.etag());

        assertProblem(renamed, 409, WORKSPACES + "/" + beta.id());
        Response current = getWorkspace(beta.id());
        assertEquals("Team beta", current.text("name"));
        assertEquals(beta.etag(), current.etag());
    }

    @Test
    void workspaceMayChangeTheCaseOfItsOwnName() {
        String workflow = workflowFixture();
        Response created = createWorkspace(workspaceBody("Team alpha", "Main team", workflow));

        Response recased = putWorkspace(created.id(), workspaceBody("TEAM ALPHA", "Main team", workflow),
                created.etag());

        assertEquals(200, recased.status());
        assertEquals("TEAM ALPHA", recased.text("name"));
    }

    @Test
    void concurrentCreatesOfOneNameYieldOne201AndOne409() {
        String workflow = workflowFixture();
        CompletableFuture<Response> first = CompletableFuture.supplyAsync(() ->
                createWorkspace(workspaceBody("Team racing", "First", workflow)));
        CompletableFuture<Response> second = CompletableFuture.supplyAsync(() ->
                createWorkspace(workspaceBody("team RACING", "Second", workflow)));

        List<Integer> statuses = List.of(first.join().status(), second.join().status()).stream().sorted().toList();

        assertEquals(List.of(201, 409), statuses);
        assertEquals(1, listWorkspaces().body().size());
    }
}
