package io.featurix.user.repository;

import java.time.Instant;
import java.util.UUID;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * Writes {@code users} rows with explicit statements, because the table has no version column and so no entity
 * insert can tell a new row from an existing one. Statements run in the caller's transaction.
 */
@Component
public class UserWriter {

    private final DatabaseClient databaseClient;

    /**
     * Creates the writer.
     *
     * @param databaseClient reactive database client used for the statements
     */
    public UserWriter(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    /**
     * Inserts a user. A repeated identity fails with a duplicate key error from the unique index.
     *
     * @param id new user identifier
     * @param identity token claim value, stored exactly as given
     * @param now creation and update timestamp
     * @return number of inserted rows
     */
    public Mono<Long> insert(UUID id, String identity, Instant now) {
        return databaseClient.sql("""
                INSERT INTO users (id, identity, created_at, updated_at) VALUES (:id, :identity, :now, :now)
                """)
                .bind("id", id)
                .bind("identity", identity)
                .bind("now", now)
                .fetch()
                .rowsUpdated();
    }

    /**
     * Sets the update time of a user, after an assignment was added or removed.
     *
     * @param id user identifier
     * @param now new update timestamp
     * @return number of updated rows
     */
    public Mono<Long> touch(UUID id, Instant now) {
        return databaseClient.sql("UPDATE users SET updated_at = :now WHERE id = :id")
                .bind("now", now)
                .bind("id", id)
                .fetch()
                .rowsUpdated();
    }
}
