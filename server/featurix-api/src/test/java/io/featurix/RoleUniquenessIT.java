package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

class RoleUniquenessIT extends AbstractRoleIT {

    @Test
    void createWithNameDifferingOnlyInCaseReturns409() {
        createRole("Developer", "Builds things");

        Response rejected = createRole("DEVELOPER", "Another");

        assertProblem(rejected, 409, ROLES);
        assertEquals(List.of("Developer"), listRoles().body().valueStream()
                .map(role -> role.path("name").asString()).toList());
        assertEquals(1, scalar("SELECT count(*) FROM roles"));
    }

    @Test
    void renameToAnotherRolesNameReturns409AndKeepsEverything() {
        fourEnvironments();
        createRole("Auditor", "Reads everything");
        Response reviewer = createRole("Reviewer", "Reviews flags");
        Response before = getRole(reviewer.id());

        Response rejected = putRole(reviewer.id(), roleBody("auditor", "A new description"));

        assertProblem(rejected, 409, ROLES + "/" + reviewer.id());
        Response after = getRole(reviewer.id());
        assertEquals(before.body(), after.body());
        assertEquals(before.etag(), after.etag());
    }

    @Test
    void roleMayChangeTheCaseOfItsOwnName() {
        Response created = createRole("Auditor", "Reads everything");

        Response updated = putRole(created.id(), roleBody("AUDITOR", "Reads everything"));

        assertEquals(200, updated.status());
        assertEquals("AUDITOR", updated.text("name"));
        assertEquals("\"2\"", updated.etag());
    }

    @Test
    void concurrentCreatesOfCanaryAndCanaryYieldOne201AndOne409() {
        for (int round = 0; round < 20; round++) {
            fourEnvironments();
            CyclicBarrier startTogether = new CyclicBarrier(2);
            Mono<Response> upper = raceCreate(startTogether, "Canary");
            Mono<Response> lower = raceCreate(startTogether, "canary");

            List<Response> responses = Mono.zip(upper, lower)
                    .map(pair -> List.of(pair.getT1(), pair.getT2()))
                    .block(Duration.ofSeconds(30));

            assertEquals(List.of(201, 409), responses.stream().map(Response::status).sorted().toList(),
                    "round " + round);
            assertTrue(responses.stream().noneMatch(response -> response.status() >= 500));
            assertEquals(1, scalar("SELECT count(*) FROM roles WHERE lower(name) = 'canary'"));
            assertProblem(responses.stream().filter(response -> response.status() == 409).findFirst().orElseThrow(),
                    409, ROLES);
            clearAll();
        }
    }

    private Mono<Response> raceCreate(CyclicBarrier startTogether, String name) {
        return Mono.fromCallable(() -> {
            startTogether.await(5, TimeUnit.SECONDS);
            return createRole(name, "Race");
        }).subscribeOn(Schedulers.boundedElastic());
    }
}
