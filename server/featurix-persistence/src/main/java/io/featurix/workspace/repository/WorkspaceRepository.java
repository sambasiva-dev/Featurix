package io.featurix.workspace.repository;

import java.util.UUID;

import io.featurix.workspace.entity.WorkspaceEntity;
import io.featurix.workspace.entity.WorkspaceRow;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * R2DBC repository for workspaces. Reads join the workflows table so each workspace carries its default workflow's
 * current name in the same statement. No SQL here enforces business rules; the database constraints and the service
 * do.
 */
public interface WorkspaceRepository extends ReactiveCrudRepository<WorkspaceEntity, UUID> {

    /** Shared projection: one row per workspace with its default workflow's name. */
    String JOINED_SELECT = """
            SELECT w.id, w.name, w.description, w.default_workflow_id, w.version, w.created_at, w.updated_at,
                   wf.name AS default_workflow_name
            FROM workspaces w
            JOIN workflows wf ON wf.id = w.default_workflow_id
            """;

    /**
     * Returns every workspace, ordered by name ignoring case.
     *
     * @return one row per workspace
     */
    @Query(JOINED_SELECT + """
            ORDER BY lower(w.name COLLATE "C"), w.id
            """)
    Flux<WorkspaceRow> findAllJoined();

    /**
     * Returns one workspace with its default workflow's current name.
     *
     * @param workspaceId workspace identifier
     * @return the row, empty when the workspace does not exist
     */
    @Query(JOINED_SELECT + """
            WHERE w.id = :workspaceId
            """)
    Mono<WorkspaceRow> findJoinedById(UUID workspaceId);

    /**
     * Returns the names of the workspaces that use a workflow as their default, ordered by name ignoring case.
     *
     * @param workflowId workflow identifier
     * @return workspace names
     */
    @Query("""
            SELECT w.name FROM workspaces w
            WHERE w.default_workflow_id = :workflowId
            ORDER BY lower(w.name COLLATE "C")
            """)
    Flux<String> findNamesUsingWorkflow(UUID workflowId);

    /**
     * Deletes the workspace row in one statement.
     *
     * @param id workspace identifier
     * @return number of deleted rows
     */
    Mono<Long> removeById(UUID id);

    /**
     * Deletes the workspace only when it still has the given version.
     *
     * @param id workspace identifier
     * @param version required current version
     * @return number of deleted rows
     */
    Mono<Long> deleteByIdAndVersion(UUID id, long version);
}
