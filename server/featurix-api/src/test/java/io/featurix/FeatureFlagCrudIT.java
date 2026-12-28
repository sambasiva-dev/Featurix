package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.featurix.AbstractApiIT.Response;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Create, read and update through the host, with the stored row checked in the database. */
@Tag("integration")
class FeatureFlagCrudIT extends AbstractFeatureFlagIT {

    @Test
    void createStoresUppercaseVersionOneUnsharedAndStatusFalse() {
        String owner = workspace("Payments team");

        Response created = createOk(flagBody("payments-api", owner, "BOOLEAN", BOOLEAN_VALUE));

        String id = created.id();
        assertEquals("\"1\"", created.etag());
        assertEquals("/api/v1/features/" + id, created.headers().getLocation().getPath());
        assertEquals("PAYMENTS-API", text("SELECT name FROM feature_flags WHERE id = '" + id + "'"));
        assertEquals(1L, scalar("SELECT version FROM feature_flags WHERE id = '" + id + "'"));
        assertEquals("false", text("SELECT status::text FROM feature_flags WHERE id = '" + id + "'"));
        assertEquals(0L, scalar("SELECT count(*) FROM feature_flag_shares WHERE feature_flag_id = '" + id + "'"));
    }

    @Test
    void getAfterCreateReturnsTheSameBodyAndEtagOne() {
        String owner = workspace("Payments team");
        Response created = createOk(flagBody("payments-api", owner, "BOOLEAN", BOOLEAN_VALUE));

        Response fetched = getFlag(created.id());

        assertEquals(200, fetched.status());
        assertEquals("\"1\"", fetched.etag());
        assertEquals(created.body(), fetched.body());
    }

    @Test
    void putAfterCreateReplacesFieldsKeepsCreatedAtAndReturnsEtagTwo() {
        String owner = workspace("Payments team");
        Response created = createOk(flagBody("payments-api", owner, "BOOLEAN", BOOLEAN_VALUE));
        String id = created.id();
        String createdAtBefore = text("SELECT created_at::text FROM feature_flags WHERE id = '" + id + "'");

        Response updated = putFlag(id, flagBody("payments-api", "Changed description", owner, "ROLE-BASED",
                "{\"roles\":[\"ADMIN\"]}", null, null));

        assertEquals(200, updated.status());
        assertEquals("\"2\"", updated.etag());
        assertEquals("Changed description", updated.text("description"));
        assertEquals("ROLE-BASED", updated.text("type"));
        assertEquals(created.body().path("createdAt"), updated.body().path("createdAt"));
        assertEquals(createdAtBefore, text("SELECT created_at::text FROM feature_flags WHERE id = '" + id + "'"));
    }

    @Test
    void putWithStatusTrueStoresStatusAndReturnsEtagTwo() {
        String owner = workspace("Payments team");
        String id = createOk(flagBody("payments-api", owner, "BOOLEAN", BOOLEAN_VALUE)).id();

        Response updated = putFlag(id, flagBody("payments-api", owner, "BOOLEAN", BOOLEAN_VALUE, null, "true"));

        assertEquals(200, updated.status());
        assertEquals(true, updated.body().path("status").asBoolean());
        assertEquals("\"2\"", updated.etag());
        assertEquals("true", text("SELECT status::text FROM feature_flags WHERE id = '" + id + "'"));
    }

    @Test
    void staleIfMatchIsRejectedAndTheStoredStateIsUnchanged() {
        String owner = workspace("Payments team");
        String id = createOk(flagBody("payments-api", owner, "BOOLEAN", BOOLEAN_VALUE)).id();
        assertEquals(200, putFlag(id, flagBody("payments-api", owner, "BOOLEAN", BOOLEAN_VALUE, null, null),
                "\"1\"").status());
        Response before = getFlag(id);

        Response stale = putFlag(id, flagBody("renamed-api", "Other description", owner, "ROLE-BASED",
                "{\"roles\":[\"ADMIN\"]}", shares(workspace("Search team")), "true"), "\"1\"");

        assertProblem(stale, 412, "/api/v1/features/" + id);
        Response after = getFlag(id);
        assertEquals(before.body(), after.body());
        assertEquals("\"2\"", after.etag());
        assertEquals(2L, scalar("SELECT version FROM feature_flags WHERE id = '" + id + "'"));
    }

    @Test
    void sixtyFourCharacterNameIsStoredUppercaseAtFullLength() {
        String owner = workspace("Payments team");
        String name = "abcdefghij".repeat(6) + "abcd";

        Response created = createOk(flagBody(name, owner, "BOOLEAN", BOOLEAN_VALUE));

        String expected = name.toUpperCase(java.util.Locale.ROOT);
        assertEquals(expected, created.text("name"));
        assertEquals(64L, scalar("SELECT length(name) FROM feature_flags WHERE id = '" + created.id() + "'"));
        assertEquals(expected, text("SELECT name FROM feature_flags WHERE id = '" + created.id() + "'"));
    }

    @Test
    void globalCanOwnAFlagAndTheRowRecordsGlobal() {
        Response created = createOk(flagBody("core-toggle", GLOBAL_ID, "BOOLEAN", BOOLEAN_VALUE));

        assertEquals(GLOBAL_ID, created.text("workspaceId"));
        assertEquals(GLOBAL_ID, text("SELECT workspace_id::text FROM feature_flags WHERE id = '" + created.id()
                + "'"));
    }
}
