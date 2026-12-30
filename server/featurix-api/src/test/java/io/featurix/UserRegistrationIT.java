package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Registration of users: body, identity rules, exact uniqueness, concurrency. */
@Tag("integration")
class UserRegistrationIT extends AbstractUserIT {

    @Test
    @DisplayName("UAC-USR-01 body properties of a new user")
    void bodyPropertiesOfANewUser() {
        Response created = registerUser("u-1");
        Response fetched = getUser(created.id());

        for (Response response : List.of(created, fetched)) {
            assertEquals(List.of("id", "identity", "assignments", "effectiveGrants", "createdAt", "updatedAt"),
                    response.body().propertyNames().stream().toList());
            assertEquals(0, response.body().path("assignments").size());
            assertEquals(0, response.body().path("effectiveGrants").size());
        }
        assertNull(created.etag());
    }

    @Test
    @DisplayName("UAC-USR-03 register a user")
    void registerAUser() {
        String identity = "3f2a9c1e-0000-4000-8000-000000000001";

        Response created = registerUser(identity);

        assertEquals(201, created.status());
        assertTrue(created.headers().getLocation().getPath().endsWith("/api/v1/users/" + created.id()));
        assertEquals(identity, created.text("identity"));
        assertEquals(created.text("createdAt"), created.text("updatedAt"));
        assertEquals(1L, userCount());
    }

    @Test
    @DisplayName("UAC-USR-04 maximum identity length")
    void maximumIdentityLength() {
        String identity = "x".repeat(255);

        Response created = registerUser(identity);

        assertEquals(201, created.status());
        assertEquals(identity, created.text("identity"));
    }

    @Test
    @DisplayName("UAC-USR-05 over-long identity")
    void overLongIdentity() {
        Response rejected = registerUser("x".repeat(256));

        assertProblem(rejected, 400, USERS);
        assertEquals("identity", rejected.body().path("errors").get(0).path("field").asString());
        assertEquals(0L, userCount());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"identity\":null}", "{\"identity\":\"\"}", "{\"identity\":\"   \"}"})
    @DisplayName("UAC-USR-06 missing, null or blank identity")
    void missingNullOrBlankIdentity(String body) {
        Response rejected = registerUserBody(body);

        assertProblem(rejected, 400, USERS);
        assertTrue(rejected.body().path("errors").valueStream()
                .anyMatch(error -> "identity".equals(error.path("field").asString())));
        assertEquals(0L, userCount());
    }

    @Test
    @DisplayName("UAC-USR-07 assignments cannot be supplied")
    void assignmentsCannotBeSupplied() {
        Response rejected = registerUserBody("{\"identity\":\"u-1\",\"assignments\":[]}");

        assertProblem(rejected, 400, USERS);
        assertTrue(rejected.body().path("errors").valueStream()
                .anyMatch(error -> "assignments".equals(error.path("field").asString())));
        assertEquals(0L, userCount());
    }

    @Test
    @DisplayName("UAC-USR-08 unknown property")
    void unknownProperty() {
        Response rejected = registerUserBody("{\"identity\":\"u-1\",\"color\":\"red\"}");

        assertProblem(rejected, 400, USERS);
        assertTrue(rejected.body().path("errors").valueStream()
                .anyMatch(error -> "color".equals(error.path("field").asString())));
        assertEquals(0L, userCount());
    }

    @Test
    @DisplayName("UAC-USR-09 duplicate identity")
    void duplicateIdentity() {
        registerUser("u-100");

        Response duplicate = registerUser("u-100");

        assertProblem(duplicate, 409, USERS);
        assertEquals(1L, userCount());
    }

    @Test
    @DisplayName("UAC-USR-10 identity differing only in case is a different identity")
    void identityDifferingOnlyInCase() {
        assertEquals(201, registerUser("u-abc").status());
        assertEquals(201, registerUser("U-ABC").status());

        assertEquals(2L, userCount());
    }

    @Test
    @DisplayName("UAC-USR-11 concurrent registration of one identity")
    void concurrentRegistrationOfOneIdentity() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 20; round++) {
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Integer>> results = new ArrayList<>();
                for (int worker = 0; worker < 2; worker++) {
                    results.add(pool.submit(() -> {
                        start.await();
                        return registerUser("u-200").status();
                    }));
                }
                start.countDown();
                List<Integer> statuses = new ArrayList<>();
                for (Future<Integer> result : results) {
                    statuses.add(result.get());
                }
                statuses.sort(Integer::compare);
                assertEquals(List.of(201, 409), statuses, "round " + round);
                assertEquals(1L, userCount());
                execute("DELETE FROM users");
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("UAC-USR-18 a deleted identity can be registered again [WST-USR-03]")
    void aDeletedIdentityCanBeRegisteredAgain() {
        Response first = registerUser("u-300");
        assertEquals(204, deleteUser(first.id()).status());

        Response again = registerUser("u-300");

        assertEquals(201, again.status());
        assertNotEquals(first.id(), again.id());
        assertEquals(0, again.body().path("assignments").size());
    }

    @Test
    @DisplayName("UAC-D-17 users carry no ETag and If-Match on delete is ignored")
    void usersCarryNoETagAndIfMatchIsIgnored() {
        Response created = registerUser("u-1");
        assertNull(created.etag());
        assertNull(getUser(created.id()).etag());
        assertNull(listUsers().etag());

        Response deleted = deleteUser(created.id(), "\"9\"");

        assertEquals(204, deleted.status());
    }

    @Test
    @DisplayName("UAC-D-18 the only registered user can be deleted")
    void theOnlyRegisteredUserCanBeDeleted() {
        Response only = registerUser("only");

        assertEquals(204, deleteUser(only.id()).status());
        assertEquals(0L, userCount());
        assertFalse(Stream.of(listUsers().body()).anyMatch(node -> node.size() > 0));
    }
}
