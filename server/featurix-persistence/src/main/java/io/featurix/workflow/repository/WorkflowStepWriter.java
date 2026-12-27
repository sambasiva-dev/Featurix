package io.featurix.workflow.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * Writes all steps of one workflow in a single statement. The sequence is written in submitted order, with positions
 * {@code 0..n-1}; the caller has already validated it.
 */
@Component
public class WorkflowStepWriter {

    private final DatabaseClient databaseClient;

    /**
     * Creates the writer.
     *
     * @param databaseClient reactive database client used for the multi-row insert
     */
    public WorkflowStepWriter(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    /**
     * Inserts the steps of a workflow in one statement. An empty sequence writes nothing.
     *
     * @param workflowId workflow identifier
     * @param environmentIds environment identifiers in sequence order
     * @return completion signal
     */
    public Mono<Void> insertAll(UUID workflowId, List<UUID> environmentIds) {
        if (environmentIds.isEmpty()) {
            return Mono.empty();
        }
        StringBuilder values = new StringBuilder();
        for (int index = 0; index < environmentIds.size(); index++) {
            if (index > 0) {
                values.append(", ");
            }
            values.append("(:workflowId").append(index)
                    .append(", :position").append(index)
                    .append(", :environmentId").append(index).append(')');
        }
        DatabaseClient.GenericExecuteSpec statement = databaseClient.sql(
                "INSERT INTO workflow_steps (workflow_id, position, environment_id) VALUES " + values);
        for (int index = 0; index < environmentIds.size(); index++) {
            statement = statement.bind("workflowId" + index, workflowId)
                    .bind("position" + index, index)
                    .bind("environmentId" + index, environmentIds.get(index));
        }
        return statement.then();
    }
}
