package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import io.featurix.environment.entity.EnvironmentEntity;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

class EnvironmentCreateConflictIT extends AbstractApiIT {

    @Test
    void duplicateNameCreateReturns409AndCreatesNoNewRow() {
        EnvironmentEntity stage = insert("Stage", "Stage", 1L);

        assertProblem(post("{\"name\":\"Stage\"}"), 409, PATH);

        assertEquals(List.of(stage), repository.findAll().collectList().block());
    }

    @Test
    void caseSensitiveUniquenessStoresPaddedLowercaseNameVerbatim() {
        insert("Dev", "Development", 1L);

        Response created = post("{\"name\":\" dev \"}");

        assertEquals(201, created.status());
        assertEquals(" dev ", created.text("name"));
        List<String> names = get(PATH).body().valueStream().map(item -> item.path("name").asString()).toList();
        assertEquals(2, names.size());
        assertEquals(List.of(" dev ", "Dev"), names.stream().sorted().toList());
    }

    @Test
    void concurrentCreatesWithSameNameYieldOne201AndOne409() {
        CyclicBarrier startTogether = new CyclicBarrier(2);
        Mono<Response> create = Mono.fromCallable(() -> {
            startTogether.await(5, TimeUnit.SECONDS);
            return post("{\"name\":\"Canary\"}");
        }).subscribeOn(Schedulers.boundedElastic());

        List<Response> responses = Mono.zip(create, create)
                .map(pair -> List.of(pair.getT1(), pair.getT2()))
                .block(Duration.ofSeconds(30));

        assertEquals(List.of(201, 409), responses.stream().map(Response::status).sorted().toList());
        Response created = Stream.of(responses.get(0), responses.get(1)).filter(r -> r.status() == 201)
                .findFirst().orElseThrow();
        Response rejected = Stream.of(responses.get(0), responses.get(1)).filter(r -> r.status() == 409)
                .findFirst().orElseThrow();
        assertEquals("Canary", created.text("name"));
        assertProblem(rejected, 409, PATH);
        assertEquals(1, get(PATH).body().size());
    }
}
