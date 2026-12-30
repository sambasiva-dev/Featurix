package io.featurix.workspace.repository;

import java.util.Collection;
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

    /**
     * Returns the workspace whose name equals the given name ignoring ASCII letter case. The case-insensitive unique index
     * on the name serves the lookup, and the unique index means at most one row can match.
     *
     * @param name workspace name as the caller wrote it
     * @return the matching workspace, empty when none has that name
     */
    @Query("SELECT * FROM workspaces WHERE lower(name COLLATE \"C\") = lower(:name COLLATE \"C\")")
    Mono<WorkspaceEntity> findByNameLower(String name);

    /**
     * Locks the given workspace rows in ascending identifier order, in NO KEY UPDATE mode, until the surrounding
     * transaction ends. Every writer that changes a workspace's view takes these locks in this order, so two of them
     * cannot wait on each other in opposite orders. A foreign key check takes the weaker FOR KEY SHARE lock, which this
     * lock does not block; a workspace delete takes a stronger lock, which it does block.
     *
     * @param ids workspace identifiers, non-empty
     * @return the locked rows in identifier order; an identifier with no row is absent from the result
     */
    @Query("SELECT * FROM workspaces WHERE id IN (:ids) ORDER BY id FOR NO KEY UPDATE")
    Flux<WorkspaceEntity> lockAllByIdIn(Collection<UUID> ids);

    /**
     * Locks one workspace row in {@code FOR KEY SHARE} mode until the surrounding transaction ends. A writer of the
     * workspace's team takes it so a concurrent delete of the workspace waits for the team change; it does not block
     * {@link #lockAllByIdIn}, which takes the stronger {@code NO KEY UPDATE} lock for flag writers.
     *
     * @param id workspace identifier
     * @return the locked row, empty when the workspace does not exist
     */
    @Query("SELECT * FROM workspaces WHERE id = :id FOR KEY SHARE")
    Mono<WorkspaceEntity> lockSharedById(UUID id);
}
