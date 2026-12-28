package io.featurix;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;

import org.junit.jupiter.api.Tag;
import org.springframework.http.MediaType;

/**
 * Base for workspace integration tests: shares the full-stack harness of {@link AbstractWorkflowIT} and adds request
 * helpers for {@code /api/v1/workspaces}. The shared fixture is emptied before each test, so every test creates the
 * workflows it needs.
 */
@Tag("integration")
abstract class AbstractWorkspaceIT extends AbstractWorkflowIT {

    protected static final String WORKSPACES = "/api/v1/workspaces";

    private static final Duration LOCK_WAIT_TIMEOUT = Duration.ofSeconds(10);

    /**
     * Creates a two-step workflow through the API, for use as a default workflow.
     *
     * @return workflow identifier
     */
    protected String workflowFixture() {
        String dev = createEnvironment("Dev");
        String test = createEnvironment("Test");
        return createWorkflow(workflowBody("Release path", "Main route", dev, test)).id();
    }

    /**
     * Builds a workspace request body.
     *
     * @param name workspace name
     * @param description workspace description
     * @param defaultWorkflowId identifier of the default workflow
     * @return JSON body
     */
    protected static String workspaceBody(String name, String description, String defaultWorkflowId) {
        return "{\"name\":\"" + name + "\",\"description\":\"" + description + "\",\"defaultWorkflowId\":\""
                + defaultWorkflowId + "\"}";
    }

    protected Response createWorkspace(String body) {
        return read(client.post().uri(WORKSPACES).contentType(MediaType.APPLICATION_JSON).bodyValue(body).exchange());
    }

    protected Response getWorkspace(String id) {
        return get(WORKSPACES + "/" + id);
    }

    protected Response listWorkspaces() {
        return get(WORKSPACES);
    }

    protected Response putWorkspace(String id, String body, String... ifMatch) {
        return read(client.put().uri(WORKSPACES + "/" + id)
                .headers(headers -> Arrays.stream(ifMatch).forEach(headers::setIfMatch))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange());
    }

    protected Response deleteWorkspace(String id, String... ifMatch) {
        return read(client.delete().uri(WORKSPACES + "/" + id)
                .headers(headers -> Arrays.stream(ifMatch).forEach(headers::setIfMatch))
                .exchange());
    }

    /**
     * Waits until the given number of database sessions are blocked on a lock, so a test can be sure a competing write
     * has reached the row it contends for before the holder releases it.
     *
     * @param expected number of sessions that must be waiting
     */
    protected void awaitLockWaiters(int expected) {
        Instant deadline = Instant.now().plus(LOCK_WAIT_TIMEOUT);
        while (scalar("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' "
                + "AND pid <> pg_backend_pid()") < expected) {
            org.junit.jupiter.api.Assertions.assertTrue(Instant.now().isBefore(deadline),
                    "expected " + expected + " sessions waiting on a lock");
            Thread.onSpinWait();
        }
    }
}
