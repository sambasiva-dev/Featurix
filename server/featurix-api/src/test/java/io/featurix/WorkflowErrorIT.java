package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class WorkflowErrorIT extends AbstractWorkflowIT {

    private static final int CODEC_LIMIT_BYTES = 262_144;

    @Test
    void oversizedBodyIsA4xxAndStoresNothing() {
        String dev = createEnvironment("Dev");
        String stage = createEnvironment("Stage");
        String[] ids = new String[10_000];
        ids[0] = dev;
        for (int index = 1; index < ids.length - 1; index++) {
            ids[index] = UUID.randomUUID().toString();
        }
        ids[ids.length - 1] = stage;
        String body = workflowBody("Release path", "Main release route", ids);
        assertTrue(body.getBytes(StandardCharsets.UTF_8).length > CODEC_LIMIT_BYTES,
                "the body must exceed the default codec limit");

        Response response = createWorkflow(body);

        assertTrue(response.status() >= 400 && response.status() < 500,
                "expected a 4xx, got " + response.status());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, response.headers().getContentType());
        assertEquals("[]", listWorkflows().body().toString());
    }
}
