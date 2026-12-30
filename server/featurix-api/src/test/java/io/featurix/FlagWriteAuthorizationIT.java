package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

/** Flag writes are decided by the caller's grants on the flag's environment. */
@Tag("integration")
class FlagWriteAuthorizationIT extends AbstractAccessIT {

    private static final String FEATURES = "/api/v1/features";

    private Map<String, String> envs;
    private String workspace;

    @BeforeEach
    void fixtures() {
        envs = environments();
        String workflow = createWorkflow(workflowBody("Release path", "Main", envs.get("Dev"), envs.get("Test")))
                .id();
        Response created = read(client.post().uri("/api/v1/workspaces").contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"Payments team\",\"description\":\"d\",\"defaultWorkflowId\":\"" + workflow
                        + "\"}").exchange());
        workspace = created.id();
    }

    private String flagBody(String name, String environmentId) {
        return "{\"name\":\"" + name + "\",\"description\":\"Toggle\",\"workspaceId\":\"" + workspace
                + "\",\"environmentId\":\"" + environmentId + "\",\"type\":\"BOOLEAN\",\"value\":{\"enabled\":true}}";
    }

    private String existingFlag(String name, String environmentId) {
        Reply created = postAs(bootstrap(), FEATURES, flagBody(name, environmentId));
        assertEquals(201, created.status(), created.text());
        return created.json().path("id").asString();
    }

    @Test
    @DisplayName("UAC-AUT-06 and 20 a Manage-Flag holder creates in its environment only [WST-AUT-13]")
    void manageFlagCreatesInItsEnvironmentOnly() {
        String token = holder("dev-1", "Developer", envs.get("Dev"), "Manage-Flag");

        Reply allowed = postAs(token, FEATURES, flagBody("payments-api", envs.get("Dev")));
        Reply otherEnvironment = postAs(token, FEATURES, flagBody("payments-api", envs.get("Test")));

        assertEquals(201, allowed.status(), allowed.text());
        assertForbidden(otherEnvironment, FEATURES);
        assertEquals(1L, scalar("SELECT count(*) FROM feature_flags"));
    }

    @Test
    @DisplayName("UAC-AUT-23 Edit-Flag alone cannot create")
    void editFlagAloneCannotCreate() {
        String token = holder("tester-1", "Tester", envs.get("Dev"), "Edit-Flag");

        assertForbidden(postAs(token, FEATURES, flagBody("payments-api", envs.get("Dev"))), FEATURES);
        assertEquals(0L, scalar("SELECT count(*) FROM feature_flags"));
    }

    @Test
    @DisplayName("UAC-AUT-34 and 35 callers without a grant are refused on create")
    void callersWithoutAGrantAreRefused() {
        String body = flagBody("payments-api", envs.get("Dev"));

        assertForbidden(postAs(nouser(), FEATURES, body), FEATURES);
        assertForbidden(postAs(cc(), FEATURES, body), FEATURES);
        assertForbidden(postAs(bare("bare-1"), FEATURES, body), FEATURES);
        assertForbidden(postAs(tokens.reader(), FEATURES, body), FEATURES);
        assertEquals(0L, scalar("SELECT count(*) FROM feature_flags"));
    }

    @Test
    @DisplayName("UAC-AUT-42 and 43 a stored administrator and the bootstrap token create anywhere [WST-AUT-16] [WST-AUT-17]")
    void administratorsCreateAnywhere() {
        String admin = storedAdmin("a-1", envs.get("Test"));

        assertEquals(201, postAs(admin, FEATURES, flagBody("flag-one", envs.get("Dev"))).status());
        assertEquals(201, postAs(bootstrap(), FEATURES, flagBody("flag-two", envs.get("Test"))).status());
    }

    @Test
    @DisplayName("UAC-AUT-41 and 44 update needs Edit-Flag or Manage-Flag on the flag's stored environment [WST-AUT-15] [WST-AUT-18]")
    void updateNeedsEditOnTheStoredEnvironment() {
        String devFlag = existingFlag("dev-flag", envs.get("Dev"));
        String testFlag = existingFlag("test-flag", envs.get("Test"));
        String editor = holder("ed-1", "Tester", envs.get("Dev"), "Edit-Flag");
        String manager = holder("mg-1", "Developer", envs.get("Test"), "Manage-Flag");

        assertEquals(200, putAs(editor, FEATURES + "/" + devFlag, flagBody("dev-flag", envs.get("Dev"))).status());
        assertForbidden(putAs(editor, FEATURES + "/" + testFlag, flagBody("test-flag", envs.get("Test"))),
                FEATURES + "/" + testFlag);
        assertEquals(200, putAs(manager, FEATURES + "/" + testFlag, flagBody("test-flag", envs.get("Test")))
                .status());
        assertForbidden(putAs(nouser(), FEATURES + "/" + devFlag, flagBody("dev-flag", envs.get("Dev"))),
                FEATURES + "/" + devFlag);
    }

    @Test
    @DisplayName("UAC-USR-23 identity is matched exactly: U-400 is not u-400 and nothing changes")
    void identityIsMatchedExactly() {
        String flag = existingFlag("dev-flag", envs.get("Dev"));
        holder("u-400", "Tester", envs.get("Dev"), "Edit-Flag");
        String shouting = tokens.withIdentity("oid", "U-400");

        Reply refused = putAs(shouting, FEATURES + "/" + flag, flagBody("dev-flag", envs.get("Dev")));

        assertForbidden(refused, FEATURES + "/" + flag);
        assertEquals("\"1\"", getAs(bootstrap(), FEATURES + "/" + flag).headers().getETag());
    }

    @Test
    @DisplayName("UAC-AUT-24 to 26 an unknown flag id and a malformed id are 403 for a non-holder, 404 and 400 for an administrator")
    void checkOrderOnUpdate() {
        String missing = java.util.UUID.randomUUID().toString();

        assertForbidden(putAs(nouser(), FEATURES + "/" + missing, flagBody("x-flag", envs.get("Dev"))),
                FEATURES + "/" + missing);
        assertForbidden(putAs(nouser(), FEATURES + "/not-a-uuid", flagBody("x-flag", envs.get("Dev"))),
                FEATURES + "/not-a-uuid");
        assertEquals(404, putAs(bootstrap(), FEATURES + "/" + missing, flagBody("x-flag", envs.get("Dev"))).status());
        assertEquals(400, putAs(bootstrap(), FEATURES + "/not-a-uuid", flagBody("x-flag", envs.get("Dev"))).status());
    }

    @Test
    @DisplayName("UAC-D-13 an administrator keeps today's answers for unusable bodies; a non-administrator gets 403")
    void unusableBodies() {
        String developer = holder("dev-1", "Developer", envs.get("Dev"), "Manage-Flag");
        String[] bodies = {"{not json", "", "[]"};

        for (String content : bodies) {
            Reply asAdmin = send(org.springframework.http.HttpMethod.POST, FEATURES, bearer(bootstrap()),
                    content.isEmpty() ? null : content);
            Reply asDeveloper = send(org.springframework.http.HttpMethod.POST, FEATURES, bearer(developer),
                    content.isEmpty() ? null : content);

            assertEquals(400, asAdmin.status(), "admin body: " + content);
            assertFalse(asAdmin.status() == 403);
            assertForbidden(asDeveloper, FEATURES);
        }
        Reply textAdmin = read2(bootstrap(), MediaType.TEXT_PLAIN);
        Reply textDeveloper = read2(developer, MediaType.TEXT_PLAIN);
        assertEquals(400, textAdmin.status());
        assertForbidden(textDeveloper, FEATURES);
    }

    private Reply read2(String token, MediaType type) {
        var exchange = client.post().uri(FEATURES).headers(h -> h.setBearerAuth(token)).contentType(type)
                .bodyValue("hello").exchange().expectBody().returnResult();
        return new Reply(exchange.getStatus().value(), exchange.getResponseHeaders(), exchange.getResponseBody() == null
                ? "" : new String(exchange.getResponseBody(), java.nio.charset.StandardCharsets.UTF_8));
    }
}
