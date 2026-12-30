package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The body guard of a team-only flag update, over HTTP: what the controller then sees, size and content type. */
class FlagUpdateBodyGuardIT extends TeamFixtures {

    private static final String FEATURES = "/api/v1/features";

    private String dev;
    private String flag;
    private String token;

    @BeforeEach
    void world() {
        teamWorld();
        dev = envs.get("Dev");
        token = tm(p, "ed-1", "Editor", dev, "Edit-Flag");
        Reply created = postAs(bootstrap(), FEATURES, body("payments-api", "d"));
        flag = created.json().path("id").asString();
    }

    private String body(String name, String description) {
        return "{\"name\":\"" + name + "\",\"description\":\"" + description + "\",\"workspaceId\":\"" + p
                + "\",\"environmentId\":\"" + dev + "\",\"type\":\"BOOLEAN\",\"value\":{\"enabled\":true}}";
    }

    @Test
    @DisplayName("WST-D-11 the controller sees the exact bytes: non-ASCII text survives an allowed team update")
    void replayIsByteIdentical() {
        Reply updated = putAs(token, FEATURES + "/" + flag, body("payments-api", "Zahlungen: caf\u00e9 \u2713 \u00fcber"));

        assertEquals(200, updated.status(), updated.text());
        assertEquals("Zahlungen: caf\u00e9 \u2713 \u00fcber", updated.json().path("description").asString());
        assertEquals("Zahlungen: caf\u00e9 \u2713 \u00fcber",
                getAs(bootstrap(), FEATURES + "/" + flag).json().path("description").asString());
    }

    @Test
    @DisplayName("WST-B-02 an oversize body and a wrong content type are 403 for a team-only caller, flag unchanged")
    void oversizeAndWrongType() {
        String etag = getAs(bootstrap(), FEATURES + "/" + flag).headers().getETag();
        String big = body("payments-api", "x".repeat(300 * 1024));

        assertForbidden(putAs(token, FEATURES + "/" + flag, big), FEATURES + "/" + flag);
        var exchange = client.put().uri(FEATURES + "/" + flag).headers(h -> h.setBearerAuth(token))
                .contentType(org.springframework.http.MediaType.TEXT_PLAIN).bodyValue(body("payments-api", "d"))
                .exchange().expectBody().returnResult();
        assertEquals(403, exchange.getStatus().value());
        assertEquals(etag, getAs(bootstrap(), FEATURES + "/" + flag).headers().getETag());
    }
}
