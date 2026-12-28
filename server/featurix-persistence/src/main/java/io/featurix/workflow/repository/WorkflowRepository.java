package io.featurix.workflow.repository;

import java.util.UUID;

import io.featurix.workflow.entity.WorkflowEntity;
import io.featurix.workflow.entity.WorkflowStepRow;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * R2DBC repository for workflows and their ordered steps. A step refers to its environment by identifier; reads join
 * the environments table so each step carries the environment's current name in the same statement as the workflow
 * body. No SQL here enforces business rules, which the database constraints and the service handle.
 */
public interface WorkflowRepository extends ReactiveCrudRepository<WorkflowEntity, UUID> {

    /** Shared projection: one row per step, ordered by name ignoring case, then position. */
    String JOINED_SELECT = """
            SELECT w.id AS workflow_id, w.name, w.description, w.created_at, w.updated_at, w.version,
                   s.position, s.environment_id, e.name AS environment_name
            FROM workflows w
            JOIN workflow_steps s ON s.workflow_id = w.id
            JOIN environments e ON e.id = s.environment_id
            """;

    /**
     * Returns every workflow with its steps, ordered by name ignoring case.
     *
     * @return one row per step
     */
    @Query(JOINED_SELECT + """
            ORDER BY lower(w.name COLLATE "C"), w.id, s.position
            """)
    Flux<WorkflowStepRow> findAllWithSteps();

    /**
     * Returns one workflow with its steps in position order.
     *
     * @param workflowId workflow identifier
     * @return one row per step, empty when the workflow does not exist
     */
    @Query(JOINED_SELECT + """
            WHERE w.id = :workflowId
            ORDER BY s.position
            """)
    Flux<WorkflowStepRow> findWithSteps(UUID workflowId);

    /**
     * Locks one workflow row, in shared mode, until the surrounding transaction ends. A concurrent delete of the row
     * waits, and a delete that already committed is not returned, so a workspace that names this workflow as its
     * default never points at a workflow that disappears under it.
     *
     * @param id workflow identifier
     * @return the locked row, empty when the workflow does not exist
     */
    @Query("SELECT * FROM workflows WHERE id = :id FOR KEY SHARE")
    Mono<WorkflowEntity> lockById(UUID id);

    /**
     * Deletes every step of a workflow.
     *
     * @param workflowId workflow identifier
     * @return number of deleted steps
     */
    @Modifying
    @Query("DELETE FROM workflow_steps WHERE workflow_id = :workflowId")
    Mono<Integer> deleteSteps(UUID workflowId);

    /**
     * Returns the names of the workflows that include an environment, ordered by name ignoring case.
     *
     * @param environmentId environment identifier
     * @return workflow names
     */
    @Query("""
            SELECT w.name FROM workflows w
            WHERE EXISTS (SELECT 1 FROM workflow_steps s
                          WHERE s.workflow_id = w.id AND s.environment_id = :environmentId)
            ORDER BY lower(w.name COLLATE "C")
            """)
    Flux<String> findNamesUsingEnvironment(UUID environmentId);

    /**
     * Deletes the workflow row in one statement; its steps go with it by cascade.
     *
     * @param id workflow identifier
     * @return number of deleted rows
     */
    Mono<Long> removeById(UUID id);

    /**
     * Deletes the workflow only when it still has the given version.
     *
     * @param id workflow identifier
     * @param version required current version
     * @return number of deleted rows
     */
    Mono<Long> deleteByIdAndVersion(UUID id, long version);
}
