package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;

import io.featurix.environment.entity.EnvironmentEntity;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class EnvironmentReadIT extends AbstractApiIT {

    @Test
    void listReturnsStageAndDevOrderedWithContractShapedItems() {
        EnvironmentEntity stage = insert("Stage", "Stage", 1L);
        EnvironmentEntity dev = insert("Dev", "Development", 1L);

        Response response = get(PATH);

        assertEquals(200, response.status());
        assertEquals(2, response.body().size());
        EnvironmentEntity[] expected = {dev, stage};
        for (int index = 0; index < expected.length; index++) {
            var item = response.body().get(index);
            assertEquals(5, item.size());
            assertEquals(expected[index].id().toString(), item.path("id").asString());
            assertEquals(expected[index].name(), item.path("name").asString());
            assertEquals(expected[index].description(), item.path("description").asString());
            assertEquals(FIXTURE_TIME, Instant.parse(item.path("createdAt").asString()));
            assertEquals(FIXTURE_TIME, Instant.parse(item.path("updatedAt").asString()));
        }
    }

    @Test
    void listReturnsEmptyJsonArrayWhenTableIsEmpty() {
        assertEquals(0L, repository.count().block());

        Response response = get(PATH);

        assertEquals(200, response.status());
        assertEquals(MediaType.APPLICATION_JSON, response.headers().getContentType());
        assertEquals("[]", response.body().toString());
    }

    @Test
    void retrieveExistingEnvironmentReturnsBodyAndQuotedVersionEtag() {
        EnvironmentEntity stage = insert("Stage", "Staging", 1L);

        Response response = get(PATH + "/" + stage.id());

        assertEquals(200, response.status());
        assertEquals("\"1\"", response.etag());
        assertEquals(stage.id().toString(), response.id());
        assertEquals("Stage", response.text("name"));
        assertEquals("Staging", response.text("description"));
        assertEquals(FIXTURE_TIME, Instant.parse(response.text("createdAt")));
        assertEquals(FIXTURE_TIME, Instant.parse(response.text("updatedAt")));
    }

    @Test
    void retrieveUnknownUuidReturns404ProblemDetails() {
        String path = PATH + "/99999999-9999-9999-9999-999999999999";

        assertProblem(get(path), 404, path);
    }
}
