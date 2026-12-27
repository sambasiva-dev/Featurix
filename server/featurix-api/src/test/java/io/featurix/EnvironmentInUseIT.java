package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * Deleting an environment that a workflow still includes is refused with 409 naming those workflows. The refusal
 * changes nothing, and it is not a change to the environment's behaviour when no workflow uses it.
 */
class EnvironmentInUseIT extends AbstractWorkflowIT {

    private static final String IN_USE_TYPE = "https://featurix.io/problems/environment-in-use";

    @Test
    void deleteOfEnvironmentInUseReturns409NamingEveryWorkflow() {
        String stage = createEnvironment("Stage");
        String dev = createEnvironment("Dev");
        String test = createEnvironment("Test");
        String release = createWorkflow(workflowBody("Release path", "Main release route", dev, stage))
                .id();
        String hotfix = createWorkflow(workflowBody("Hotfix path", "Emergency route", stage, test)).id();
        createWorkflow(workflowBody("Other path", "Unrelated route", dev, test));
        Response environmentBefore = get(PATH + "/" + stage);
        Response releaseBefore = getWorkflow(release);
        Response hotfixBefore = getWorkflow(hotfix);

        Response withoutTag = delete(stage);
        assertProblem(withoutTag, 409, PATH + "/" + stage);
        assertEquals("Environment in use", withoutTag.text("title"));
        assertEquals(IN_USE_TYPE, withoutTag.text("type"));
        assertEquals("The environment is used by these workflows: Hotfix path, Release path.",
                withoutTag.text("detail"));

        Response withTag = delete(stage, "\"1\"");
        assertProblem(withTag, 409, PATH + "/" + stage);
        assertEquals(IN_USE_TYPE, withTag.text("type"));

        assertEquals(environmentBefore.body(), get(PATH + "/" + stage).body());
        assertEquals("\"1\"", get(PATH + "/" + stage).etag());
        assertEquals(releaseBefore.body(), getWorkflow(release).body());
        assertEquals(releaseBefore.etag(), getWorkflow(release).etag());
        assertEquals(hotfixBefore.body(), getWorkflow(hotfix).body());
        assertEquals(hotfixBefore.etag(), getWorkflow(hotfix).etag());
    }

    @Test
    void staleIfMatchOnEnvironmentInUseReturns412() {
        String stage = createEnvironment("Stage");
        String dev = createEnvironment("Dev");
        createWorkflow(workflowBody("Release path", "Main release route", dev, stage));
        assertEquals(200, putEnvironment("/" + stage, "{\"name\":\"Stage\"}").status());

        assertProblem(delete(stage, "\"1\""), 412, PATH + "/" + stage);

        Response remaining = get(PATH + "/" + stage);
        assertEquals(200, remaining.status());
        assertEquals("\"2\"", remaining.etag());
    }

    @Test
    void releasedEnvironmentCanBeDeleted() {
        String dev = createEnvironment("Dev");
        String test = createEnvironment("Test");
        String stageOne = createEnvironment("Stage");
        String stageTwo = createEnvironment("Stage Two");
        String release = createWorkflow(workflowBody("Release path", "Main release route", dev, stageOne)).id();
        String hotfix = createWorkflow(workflowBody("Hotfix path", "Emergency route", dev, stageTwo)).id();

        // Row (a): the only workflow using the environment is deleted.
        assertEquals(204, deleteWorkflow(release).status());
        assertEquals(204, delete(stageOne).status());
        assertEquals(404, get(PATH + "/" + stageOne).status());

        // Row (b): the only workflow using the environment is updated to leave it out.
        assertEquals(200, putWorkflow(hotfix, workflowBody("Hotfix path", "Emergency route", dev, test)).status());
        assertEquals(204, delete(stageTwo).status());
        assertEquals(404, get(PATH + "/" + stageTwo).status());
    }
}
