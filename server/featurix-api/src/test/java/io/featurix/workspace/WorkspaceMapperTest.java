package io.featurix.workspace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;

import io.featurix.core.workspace.DefaultWorkflow;
import io.featurix.core.workspace.Workspace;
import io.featurix.workspace.model.WorkspaceResponse;
import org.junit.jupiter.api.Test;

class WorkspaceMapperTest {

    private static final Instant NOW = Instant.parse("2026-12-28T12:00:00Z");

    @Test
    void versionIsNeverMappedToTheResponse() {
        Workspace workspace = new Workspace(UUID.randomUUID(), "Team alpha", "Main team",
                new DefaultWorkflow(UUID.randomUUID(), "Release path"), NOW, NOW, 7L);

        WorkspaceResponse response = new WorkspaceMapperImpl().toResponse(workspace);

        assertEquals(workspace.id(), response.id());
        assertEquals("Release path", response.defaultWorkflow().name());
        assertFalse(Arrays.stream(WorkspaceResponse.class.getRecordComponents())
                .anyMatch(component -> component.getName().equals("version")));
    }
}
