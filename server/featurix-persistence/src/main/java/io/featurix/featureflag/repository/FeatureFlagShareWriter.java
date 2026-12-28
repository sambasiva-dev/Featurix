package io.featurix.featureflag.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * Replaces the share rows of one feature flag: the existing rows are deleted, then the new list is inserted with
 * positions {@code 0..n-1} in submitted order. The two statements run in the caller's transaction, so the replacement
 * is atomic with the flag write that precedes it.
 *
 * <p>The delete and the insert are two statements, not one. Inside a single statement PostgreSQL checks the primary key
 * and the unique key of the inserted rows against the table as it was before the statement, so re-inserting a position or
 * workspace that the same statement deletes would fail.
 *
 * <p>The caller has already validated the list: no repeats, no owner, no Global.
 */
@Component
public class FeatureFlagShareWriter {

    private final DatabaseClient databaseClient;

    /**
     * Creates the writer.
     *
     * @param databaseClient reactive database client used for the delete and the multi-row insert
     */
    public FeatureFlagShareWriter(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    /**
     * Replaces every share of a flag with the given workspaces, in the given order.
     *
     * @param featureFlagId flag identifier
     * @param workspaceIds shared workspace identifiers in submitted order; an empty list removes every share
     * @return completion signal
     */
    public Mono<Void> replace(UUID featureFlagId, List<UUID> workspaceIds) {
        return databaseClient.sql("DELETE FROM feature_flag_shares WHERE feature_flag_id = :featureFlagId")
                .bind("featureFlagId", featureFlagId)
                .then()
                .then(insertAll(featureFlagId, workspaceIds));
    }

    private Mono<Void> insertAll(UUID featureFlagId, List<UUID> workspaceIds) {
        if (workspaceIds.isEmpty()) {
            return Mono.empty();
        }
        StringBuilder values = new StringBuilder();
        for (int index = 0; index < workspaceIds.size(); index++) {
            if (index > 0) {
                values.append(", ");
            }
            values.append("(:featureFlagId, :workspaceId").append(index)
                    .append(", :position").append(index).append(')');
        }
        DatabaseClient.GenericExecuteSpec statement = databaseClient.sql(
                "INSERT INTO feature_flag_shares (feature_flag_id, workspace_id, position) VALUES " + values)
                .bind("featureFlagId", featureFlagId);
        for (int index = 0; index < workspaceIds.size(); index++) {
            statement = statement.bind("workspaceId" + index, workspaceIds.get(index))
                    .bind("position" + index, index);
        }
        return statement.then();
    }
}
