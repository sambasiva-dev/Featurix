package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

/** Updating a flag through a team: in place is allowed, the owner move is closed, and unusable bodies are 403. */
class FlagMoveAuthorizationIT extends TeamFixtures {

    private static final String FEATURES = "/api/v1/features";

    private String dev;

    @BeforeEach
    void world() {
        teamWorld();
        dev = envs.get("Dev");
    }

    private String body(String name, String workspaceJson) {
        return "{\"name\":\"" + name + "\",\"description\":\"Toggle\",\"workspaceId\":" + workspaceJson
                + ",\"environmentId\":\"" + dev + "\",\"type\":\"BOOLEAN\",\"value\":{\"enabled\":true}}";
    }

    private String flagIn(String workspace, String name) {
        Reply created = postAs(bootstrap(), FEATURES, body(name, "\"" + workspace + "\""));
        assertEquals(201, created.status(), created.text());
        return created.json().path("id").asString();
    }

    private String owner(String flag) {
        return text("SELECT workspace_id::text FROM feature_flags WHERE id = '" + flag + "'");
    }

    @Test
    @DisplayName("WST-FLG-01 to 04 a team-only editor updates in place and cannot move a flag in or out [WST-AUT-25]")
    void ownerMoveIsClosed() {
        String token = tm(p, "ed-1", "Editor", dev, "Edit-Flag");
        String mine = flagIn(p, "payments-api");
        String theirs = flagIn(s, "search-api");

        assertEquals(200, putAs(token, FEATURES + "/" + mine, body("payments-api", "\"" + p + "\"")).status());
        assertForbidden(putAs(token, FEATURES + "/" + mine, body("payments-api", "\"" + s + "\"")),
                FEATURES + "/" + mine);
        assertForbidden(putAs(token, FEATURES + "/" + theirs, body("search-api", "\"" + p + "\"")),
                FEATURES + "/" + theirs);
        assertForbidden(putAs(token, FEATURES + "/" + theirs, body("search-api", "\"" + s + "\"")),
                FEATURES + "/" + theirs);
        assertEquals(p, owner(mine));
        assertEquals(s, owner(theirs));
    }

    @Test
    @DisplayName("WST-D-11 unusable bodies are 403 for a team-only editor and change nothing; bootstrap keeps its status")
    void unusableBodiesAreForbidden() {
        String token = tm(p, "ed-1", "Editor", dev, "Edit-Flag");
        String flag = flagIn(p, "payments-api");
        String path = FEATURES + "/" + flag;
        String etag = getAs(bootstrap(), path).headers().getETag();

        for (String bad : new String[] {"{not json", "", "[]", body("payments-api", "null"),
                body("payments-api", "5"), body("payments-api", "\"nope\""),
                "{\"name\":\"payments-api\"}"}) {
            Reply reply = send(HttpMethod.PUT, path, bearer(token), bad.isEmpty() ? null : bad);
            assertForbidden(reply, path);
        }
        assertEquals(etag, getAs(bootstrap(), path).headers().getETag());
        assertEquals(400, send(HttpMethod.PUT, path, bearer(bootstrap()), "{not json").status());
    }

    @Test
    @DisplayName("WST-AUT-22 direct holders and administrators keep moving flags as in stage 1")
    void directHoldersMove() {
        String direct = holder("dir-1", "Editor", dev, "Edit-Flag");
        String flag = flagIn(p, "payments-api");

        assertEquals(200, putAs(direct, FEATURES + "/" + flag, body("payments-api", "\"" + s + "\"")).status());
        assertEquals(s, owner(flag));
        assertEquals(200, putAs(bootstrap(), FEATURES + "/" + flag, body("payments-api", "\"" + p + "\"")).status());
        assertEquals(p, owner(flag));
    }
}
