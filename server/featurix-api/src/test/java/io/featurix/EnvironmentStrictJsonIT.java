package io.featurix;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class EnvironmentStrictJsonIT extends AbstractApiIT {

    @Test
    void unknownJsonPropertyColorReturns400UnknownPropertyFieldError() {
        client.post().uri("/api/v1/environments")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"QA\",\"color\":\"blue\"}")
                .exchange()
                .expectStatus().isBadRequest()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .jsonPath("$.errors[0].field").isEqualTo("color")
                .jsonPath("$.errors[0].code").isEqualTo("UNKNOWN_PROPERTY")
                .jsonPath("$.errors[0].message").isNotEmpty();

        client.get().uri("/api/v1/environments")
                .exchange()
                .expectStatus().isOk()
                .expectBody().json("[]");
    }
}
