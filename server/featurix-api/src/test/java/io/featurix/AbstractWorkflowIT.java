package io.featurix;

import java.util.Arrays;
import java.util.stream.Collectors;

import io.r2dbc.spi.Connection;
import io.r2dbc.spi.ConnectionFactory;
import org.junit.jupiter.api.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import reactor.core.publisher.Mono;

/**
 * Base for workflow integration tests: shares the full-stack harness of {@link AbstractApiIT} and adds request
 * helpers for {@code /api/v1/workflows}.
 */
@Tag("integration")
abstract class AbstractWorkflowIT extends AbstractApiIT {

    protected static final String WORKFLOWS = "/api/v1/workflows";

    @Autowired
    protected ConnectionFactory connectionFactory;

    /**
     * Runs a single-value query on a fresh connection and returns the first column of the first row as a long.
     *
     * @param sql query returning one bigint
     * @return the value
     */
    protected long scalar(String sql) {
        return Mono.from(connectionFactory.create())
                .flatMap(connection -> Mono.from(connection.createStatement(sql).execute())
                        .flatMap(result -> Mono.from(result.map((row, metadata) -> row.get(0, Long.class))))
                        .flatMap(value -> Mono.from(connection.close()).thenReturn(value)))
                .block();
    }

    /**
     * Runs a statement that returns no rows, such as DDL or a data change, on a fresh connection.
     *
     * @param sql statement to run
     */
    protected void execute(String sql) {
        Mono.from(connectionFactory.create())
                .flatMap(connection -> Mono.from(connection.createStatement(sql).execute())
                        .flatMap(result -> Mono.from(result.getRowsUpdated()))
                        .then(Mono.from(connection.close())))
                .block();
    }

    /**
     * Opens a connection and starts a transaction on it, so a test can hold row locks while the API works.
     *
     * @return connection with an open transaction; the caller commits or rolls back and closes it
     */
    protected Connection beginHeldTransaction() {
        Connection connection = Mono.from(connectionFactory.create()).block();
        Mono.from(connection.beginTransaction()).block();
        return connection;
    }

    /**
     * Creates an environment through the environment API and returns its identifier.
     *
     * @param name environment name
     * @return environment identifier
     */
    protected String createEnvironment(String name) {
        return post("{\"name\":\"" + name + "\"}").id();
    }

    /**
     * Builds a workflow request body with the given sequence, in order.
     *
     * @param name workflow name
     * @param description workflow description
     * @param environmentIds environment identifiers in sequence order
     * @return JSON body
     */
    protected static String workflowBody(String name, String description, String... environmentIds) {
        String ids = Arrays.stream(environmentIds).map(id -> "\"" + id + "\"").collect(Collectors.joining(","));
        return "{\"name\":\"" + name + "\",\"description\":\"" + description + "\",\"environmentIds\":[" + ids + "]}";
    }

    protected Response createWorkflow(String body) {
        return read(client.post().uri(WORKFLOWS).contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .bodyValue(body).exchange());
    }

    protected Response getWorkflow(String id) {
        return get(WORKFLOWS + "/" + id);
    }

    protected Response listWorkflows() {
        return get(WORKFLOWS);
    }

    protected Response putWorkflow(String id, String body, String... ifMatch) {
        return read(client.put().uri(WORKFLOWS + "/" + id)
                .headers(headers -> Arrays.stream(ifMatch).forEach(headers::setIfMatch))
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange());
    }

    protected Response deleteWorkflow(String id, String... ifMatch) {
        return read(client.delete().uri(WORKFLOWS + "/" + id)
                .headers(headers -> Arrays.stream(ifMatch).forEach(headers::setIfMatch))
                .exchange());
    }
}
