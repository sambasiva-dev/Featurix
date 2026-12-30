package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

/** Reads, delete and error shape of the user API. The default client is the bootstrap administrator. */
@Tag("integration")
class UserReadIT extends AbstractUserIT {

    @Value("${local.server.port}")
    private int serverPort;

    @Test
    @DisplayName("UAC-USR-12 users are listed by identity ignoring case")
    void listedByIdentityIgnoringCase() {
        registerUser("b-user");
        registerUser("A-user");
        registerUser("c-user");

        Response list = listUsers();

        assertEquals(200, list.status());
        assertEquals(List.of("A-user", "b-user", "c-user"),
                list.body().valueStream().map(user -> user.path("identity").asString()).toList());
    }

    @Test
    @DisplayName("UAC-USR-13 an empty registry lists nothing")
    void emptyRegistry() {
        Response list = listUsers();

        assertEquals(200, list.status());
        assertTrue(list.body().isArray());
        assertEquals(0, list.body().size());
    }

    @Test
    @DisplayName("UAC-USR-14 retrieve an existing user")
    void retrieveAnExistingUser() {
        Response created = registerUser("u-14");

        Response fetched = getUser(created.id());

        assertEquals(200, fetched.status());
        assertEquals(created.id(), fetched.id());
        assertEquals("u-14", fetched.text("identity"));
        assertEquals(fetched.text("createdAt"), Instant.parse(fetched.text("createdAt")).toString());
        assertTrue(fetched.text("createdAt").endsWith("Z"));
        assertTrue(fetched.text("updatedAt").endsWith("Z"));
    }

    @Test
    @DisplayName("UAC-USR-15 unknown user")
    void unknownUser() {
        String id = UUID.randomUUID().toString();

        assertProblem(getUser(id), 404, USERS + "/" + id);
    }

    @Test
    @DisplayName("UAC-USR-16 malformed identifier")
    void malformedIdentifier() {
        assertProblem(getUser("not-a-uuid"), 400, USERS + "/not-a-uuid");
    }

    @Test
    @DisplayName("UAC-USR-19 delete of an unknown user [WST-USR-05]")
    void deleteOfAnUnknownUser() {
        String id = UUID.randomUUID().toString();

        assertProblem(deleteUser(id), 404, USERS + "/" + id);
    }

    @Test
    @DisplayName("UAC-USR-55 no token is 401")
    void noTokenIs401() {
        WebTestClient anonymous = WebTestClient.bindToServer().baseUrl("http://localhost:" + serverPort).build();

        Response response = read(anonymous.get().uri(USERS).exchange());

        assertProblem(response, 401, USERS);
    }

    @Test
    @DisplayName("UAC-USR-56 unreadable request is 400 problem+json")
    void unreadableRequest() {
        Response malformed = read(client.post().uri(USERS).contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{not json").exchange());
        Response text = read(client.post().uri(USERS).contentType(MediaType.TEXT_PLAIN).bodyValue("hello")
                .exchange());

        assertProblem(malformed, 400, USERS);
        assertProblem(text, 400, USERS);
    }

    @Test
    @DisplayName("UAC-USR-57 not-found has no internals")
    void notFoundHasNoInternals() {
        String id = UUID.randomUUID().toString();

        Response response = getUser(id);

        assertProblem(response, 404, USERS + "/" + id);
        assertFalse(response.body().toString().matches("(?s).*\\w+Exception.*"));
        assertFalse(response.body().has("stackTrace"));
        assertFalse(response.body().has("trace"));
    }
}
