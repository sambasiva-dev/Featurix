package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;

import io.featurix.environment.entity.EnvironmentEntity;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

class EnvironmentConcurrencyIT extends AbstractApiIT {

    @Test
    void renamingToAnotherEnvironmentsNameReturns409AndLeavesTargetUnchanged() {
        EnvironmentEntity target = insert("Stage", "Staging", 1L);
        EnvironmentEntity other = insert("Production", "Live", 1L);
        String path = PATH + "/" + target.id();
        Response before = get(path);

        Response rejected = put(target.id().toString(),
                "{\"name\":\"Production\",\"description\":\"Attempted rename\"}");

        assertProblem(rejected, 409, path);
        Response after = get(path);
        assertEquals(before.body(), after.body());
        assertEquals("\"1\"", after.etag());
        assertEquals(other, repository.findById(other.id()).block());
    }

    @Test
    void updateWithMatchingIfMatchReturns200AndEtagTwo() {
        Response created = post("{\"name\":\"Stage\"}");
        assertEquals("\"1\"", created.etag());

        Response updated = put(created.id(), "{\"name\":\"Production\",\"description\":\"Live\"}", "\"1\"");

        assertEquals(200, updated.status());
        assertEquals("\"2\"", updated.etag());
        Response loaded = get(PATH + "/" + created.id());
        assertEquals("\"2\"", loaded.etag());
        assertEquals("Production", loaded.text("name"));
        assertEquals("Live", loaded.text("description"));
    }

    @Test
    void updateWithStaleIfMatchReturns412AndLeavesStateUnchanged() {
        EnvironmentEntity stage = insert("Stage", "Original", 2L);
        String path = PATH + "/" + stage.id();
        Response before = get(path);

        Response rejected = put(stage.id().toString(),
                "{\"name\":\"ShouldNotApply\",\"description\":\"Stale\"}", "\"1\"");

        assertProblem(rejected, 412, path);
        Response after = get(path);
        assertEquals(before.body(), after.body());
        assertEquals("\"2\"", after.etag());
    }

    @Test
    void updateWithoutIfMatchProceedsAndIncrementsVersion() {
        Response created = post("{\"name\":\"Stage\",\"description\":\"Old\"}");

        Response updated = put(created.id(), "{\"name\":\"Stage\",\"description\":\"New\"}");

        assertEquals(200, updated.status());
        assertEquals("\"2\"", updated.etag());
        Response loaded = get(PATH + "/" + created.id());
        assertEquals("\"2\"", loaded.etag());
        assertEquals("New", loaded.text("description"));
    }
    @Test
    void concurrentUpdatesWithoutIfMatchAllSucceed() {
        String id = insert("Stage", null, 1L).id().toString();

        List<Integer> statuses = concurrently(5, () -> put(id, "{\"name\":\"Stage\"}").status());

        assertEquals(List.of(200, 200, 200, 200, 200), statuses);
        assertEquals("\"6\"", get(PATH + "/" + id).etag());
    }

    @Test
    void concurrentUpdatesWithSameIfMatchLetOnlyOneWin() {
        String id = insert("Stage", null, 1L).id().toString();

        List<Integer> statuses = concurrently(5, () -> put(id, "{\"name\":\"Stage\"}", "\"1\"").status());

        assertEquals(List.of(200, 412, 412, 412, 412), statuses);
        assertEquals("\"2\"", get(PATH + "/" + id).etag());
    }

    private static List<Integer> concurrently(int count, Callable<Integer> request) {
        return Flux.range(0, count)
                .flatMap(index -> Mono.fromCallable(request).subscribeOn(Schedulers.boundedElastic()), count)
                .sort()
                .collectList()
                .block(Duration.ofSeconds(30));
    }
}
