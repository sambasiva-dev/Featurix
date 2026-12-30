package io.featurix;

import java.util.Arrays;

import org.junit.jupiter.api.Tag;
import org.springframework.http.MediaType;

/**
 * Base for user integration tests: shares the full-stack harness of {@link AbstractRoleIT} and adds request helpers
 * for {@code /api/v1/users}. The default client sends the bootstrap {@code ADMIN} token, which may do everything.
 */
@Tag("integration")
abstract class AbstractUserIT extends AbstractRoleIT {

    protected static final String USERS = "/api/v1/users";

    /**
     * Builds a user registration body.
     *
     * @param identity the identity value
     * @return JSON body
     */
    protected static String userBody(String identity) {
        return "{\"identity\":\"" + identity + "\"}";
    }

    protected Response registerUser(String identity) {
        return registerUserBody(userBody(identity));
    }

    protected Response registerUserBody(String body) {
        return read(client.post().uri(USERS).contentType(MediaType.APPLICATION_JSON).bodyValue(body).exchange());
    }

    protected Response getUser(String id) {
        return get(USERS + "/" + id);
    }

    protected Response listUsers() {
        return get(USERS);
    }

    protected Response deleteUser(String id, String... ifMatch) {
        return read(client.delete().uri(USERS + "/" + id)
                .headers(headers -> Arrays.stream(ifMatch).forEach(headers::setIfMatch))
                .exchange());
    }

    protected long userCount() {
        return scalar("SELECT count(*) FROM users");
    }

    protected static String assignmentPath(String userId, String roleId, String environmentId) {
        return USERS + "/" + userId + "/assignments/" + roleId + "/environments/" + environmentId;
    }

    protected Response assign(String userId, String roleId, String environmentId) {
        return read(client.put().uri(assignmentPath(userId, roleId, environmentId)).exchange());
    }

    protected Response unassign(String userId, String roleId, String environmentId) {
        return read(client.delete().uri(assignmentPath(userId, roleId, environmentId)).exchange());
    }

    protected Response listAssignments(String userId) {
        return get(USERS + "/" + userId + "/assignments");
    }

    /**
     * Returns the {@code role@environment} pairs of an {@code assignments} array in body order.
     *
     * @param array an {@code assignments} node
     * @return the pairs in order
     */
    protected static java.util.List<String> assignmentsOf(tools.jackson.databind.JsonNode array) {
        return array.valueStream()
                .map(assignment -> assignment.path("role").path("name").asString() + "@"
                        + assignment.path("environment").path("name").asString())
                .toList();
    }

    /** Inserts the protected Admin role with its fixed identifier; the harness truncates the seeded roles away. */
    protected String insertAdminRole() {
        String id = io.featurix.core.role.RoleRules.ADMIN_ID.toString();
        if (scalar("SELECT count(*) FROM roles WHERE id = '" + id + "'") > 0) {
            return id;
        }
        execute("INSERT INTO roles (id, name, description, version, created_at, updated_at) VALUES ('" + id
                + "', 'Admin', 'Full access', 1, now(), now())");
        return id;
    }
}
