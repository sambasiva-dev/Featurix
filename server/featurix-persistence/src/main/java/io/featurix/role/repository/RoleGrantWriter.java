package io.featurix.role.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * Writes {@code role_grants} rows. The table has a composite key and no R2DBC entity, so grants are written with
 * explicit statements, as workflow steps and flag shares are. Every method returns the number of rows the statement
 * touched, which is the signal the caller uses to tell a change from a no-op. Statements run in the caller's
 * transaction.
 */
@Component
public class RoleGrantWriter {

    private final DatabaseClient databaseClient;

    /**
     * Creates the writer.
     *
     * @param databaseClient reactive database client used for the statements
     */
    public RoleGrantWriter(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    /**
     * Inserts many grants of one role in one statement. An empty list writes nothing.
     *
     * @param roleId role identifier
     * @param grants grants to insert; the caller guarantees no repeats
     * @return number of inserted rows
     */
    public Mono<Long> insertAll(UUID roleId, List<RoleGrantInsert> grants) {
        if (grants.isEmpty()) {
            return Mono.just(0L);
        }
        StringBuilder values = new StringBuilder();
        for (int index = 0; index < grants.size(); index++) {
            if (index > 0) {
                values.append(", ");
            }
            values.append("(:roleId, :responsibility").append(index)
                    .append(", :environmentId").append(index).append(')');
        }
        DatabaseClient.GenericExecuteSpec statement = databaseClient.sql(
                "INSERT INTO role_grants (role_id, responsibility, environment_id) VALUES " + values)
                .bind("roleId", roleId);
        for (int index = 0; index < grants.size(); index++) {
            RoleGrantInsert grant = grants.get(index);
            statement = statement.bind("responsibility" + index, grant.responsibility())
                    .bind("environmentId" + index, grant.environmentId());
        }
        return statement.fetch().rowsUpdated();
    }

    /**
     * Inserts one grant unless the role already holds it.
     *
     * @param roleId role identifier
     * @param responsibility responsibility name as stored
     * @param environmentId environment identifier
     * @return 1 when the grant was added, 0 when the role already held it
     */
    public Mono<Long> insert(UUID roleId, String responsibility, UUID environmentId) {
        return databaseClient.sql("""
                INSERT INTO role_grants (role_id, responsibility, environment_id)
                VALUES (:roleId, :responsibility, :environmentId)
                ON CONFLICT DO NOTHING
                """)
                .bind("roleId", roleId)
                .bind("responsibility", responsibility)
                .bind("environmentId", environmentId)
                .fetch()
                .rowsUpdated();
    }

    /**
     * Deletes one grant.
     *
     * @param roleId role identifier
     * @param responsibility responsibility name as stored
     * @param environmentId environment identifier
     * @return 1 when the grant was removed, 0 when the role did not hold it
     */
    public Mono<Long> delete(UUID roleId, String responsibility, UUID environmentId) {
        return databaseClient.sql("""
                DELETE FROM role_grants
                WHERE role_id = :roleId AND responsibility = :responsibility AND environment_id = :environmentId
                """)
                .bind("roleId", roleId)
                .bind("responsibility", responsibility)
                .bind("environmentId", environmentId)
                .fetch()
                .rowsUpdated();
    }
}
