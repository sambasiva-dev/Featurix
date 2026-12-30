package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;

import io.featurix.AbstractApiIT.Response;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** The environment of a feature flag: required on write, shown in every response, fixed for the flag's life. */
@Tag("integration")
class FeatureFlagEnvironmentIT extends AbstractFeatureFlagIT {

    private static boolean hasError(Response response, String field, String code) {
        for (JsonNode error : response.body().path("errors")) {
            if (field.equals(error.path("field").asString()) && code.equals(error.path("code").asString())) {
                return true;
            }
        }
        return false;
    }

    @Test
    @DisplayName("UAC-FLG-01 and 03 a created flag carries its environment and eleven properties")
    void createdFlagCarriesItsEnvironment() {
        String payments = workspace("Payments team");

        Response created = createOk(flagBody("payments-api", payments, "BOOLEAN", BOOLEAN_VALUE));

        assertEquals("\"1\"", created.etag());
        assertEquals("PAYMENTS-API", created.text("name"));
        assertEquals(devId, created.body().path("environment").path("id").asString());
        assertEquals("Dev", created.body().path("environment").path("name").asString());
        assertEquals(Set.of("id", "name", "description", "workspaceId", "environment", "sharedWorkspaces", "type",
                "value", "status", "createdAt", "updatedAt"), Set.copyOf(created.body().propertyNames()));
        assertEquals(Set.of("id", "name"), Set.copyOf(created.body().path("environment").propertyNames()));
    }

    @Test
    @DisplayName("UAC-FLG-04 and 39 a renamed environment shows in the flag and in lists, with no flag write")
    void aRenamedEnvironmentShows() {
        String payments = workspace("Payments team");
        Response created = createOk(flagBody("payments-api", payments, "BOOLEAN", BOOLEAN_VALUE));
        String etag = get("/api/v1/environments/" + devId).etag();
        assertEquals(200, put(devId, "{\"name\":\"Development\"}", etag).status());

        Response fetched = getFlag(created.id());
        Response listed = listFlags("Payments team");

        assertEquals("Development", fetched.body().path("environment").path("name").asString());
        assertEquals(devId, fetched.body().path("environment").path("id").asString());
        assertEquals("\"1\"", fetched.etag());
        assertEquals("Development", listed.body().get(0).path("environment").path("name").asString());
    }

    @Test
    @DisplayName("UAC-FLG-35 and 36 environmentId is required and must be a UUID")
    void environmentIdIsRequired() {
        String payments = workspace("Payments team");

        Response missing = createFlag(flagBodyIn("payments-api", DESCRIPTION, payments, null, "BOOLEAN",
                BOOLEAN_VALUE, null, null));
        Response nulled = createFlag(flagBody("payments-api", payments, "BOOLEAN", BOOLEAN_VALUE)
                .replace("\"environmentId\":\"" + devId + "\"", "\"environmentId\":null"));
        Response malformed = createFlag(flagBodyIn("payments-api", DESCRIPTION, payments, "not-a-uuid", "BOOLEAN",
                BOOLEAN_VALUE, null, null));

        assertEquals(400, missing.status());
        assertTrue(hasError(missing, "environmentId", "REQUIRED"), missing.body().toString());
        assertEquals(400, nulled.status());
        assertTrue(hasError(nulled, "environmentId", "REQUIRED"), nulled.body().toString());
        assertEquals(400, malformed.status());
        assertTrue(hasError(malformed, "environmentId", "INVALID"), malformed.body().toString());
        assertEquals(0L, scalar("SELECT count(*) FROM feature_flags"));
    }

    @Test
    @DisplayName("UAC-FLG-38 environment is not a request property")
    void environmentIsNotARequestProperty() {
        String payments = workspace("Payments team");
        String body = flagBody("payments-api", payments, "BOOLEAN", BOOLEAN_VALUE)
                .replaceFirst("}$", ",\"environment\":{\"id\":\"" + devId + "\"}}");

        Response rejected = createFlag(body);

        assertEquals(400, rejected.status());
        assertTrue(hasError(rejected, "environment", "UNKNOWN_PROPERTY"), rejected.body().toString());
    }

    @Test
    @DisplayName("UAC-FLG-37 an unknown environment is refused and nothing is stored")
    void anUnknownEnvironmentIsRefused() {
        String payments = workspace("Payments team");

        Response refused = createFlag(flagBodyIn("payments-api", DESCRIPTION, payments, randomUuid(), "BOOLEAN",
                BOOLEAN_VALUE, null, null));

        assertEquals(400, refused.status());
        assertTrue(hasError(refused, "environmentId", "UNKNOWN_ENVIRONMENT"), refused.body().toString());
        assertEquals(0L, scalar("SELECT count(*) FROM feature_flags"));
    }

    @Test
    @DisplayName("UAC-FLG-40 to 44 the environment cannot change on update")
    void theEnvironmentCannotChange() {
        String payments = workspace("Payments team");
        Response created = createOk(flagBody("payments-api", payments, "BOOLEAN", BOOLEAN_VALUE));

        Response same = putFlag(created.id(), flagBody("payments-api", payments, "BOOLEAN", BOOLEAN_VALUE));
        Response moved = putFlag(created.id(), flagBodyIn("payments-api", DESCRIPTION, payments, testEnvId,
                "BOOLEAN", BOOLEAN_VALUE, null, null));
        Response omitted = putFlag(created.id(), flagBodyIn("payments-api", DESCRIPTION, payments, null, "BOOLEAN",
                BOOLEAN_VALUE, null, null));

        assertEquals(200, same.status());
        assertEquals("\"2\"", same.etag());
        assertEquals(400, moved.status());
        assertTrue(hasError(moved, "environmentId", "ENVIRONMENT_IMMUTABLE"), moved.body().toString());
        assertEquals(400, omitted.status());
        assertTrue(hasError(omitted, "environmentId", "REQUIRED"), omitted.body().toString());
        Response after = getFlag(created.id());
        assertEquals("\"2\"", after.etag());
        assertEquals(devId, after.body().path("environment").path("id").asString());
    }

    @Test
    @DisplayName("UAC-FLG-23 to 26 and UAC-D-14 precedence: a stale tag beats the environment, the environment beats the workspace")
    void precedence() {
        String payments = workspace("Payments team");
        Response created = createOk(flagBody("payments-api", payments, "BOOLEAN", BOOLEAN_VALUE));
        String moved = flagBodyIn("payments-api", DESCRIPTION, payments, testEnvId, "BOOLEAN", BOOLEAN_VALUE, null,
                null);
        String movedAndUnknownWorkspace = flagBodyIn("payments-api", DESCRIPTION, randomUuid(), testEnvId, "BOOLEAN",
                BOOLEAN_VALUE, null, null);

        Response stale = putFlag(created.id(), moved, "\"9\"");
        Response immutable = putFlag(created.id(), movedAndUnknownWorkspace);

        assertEquals(412, stale.status());
        assertEquals(400, immutable.status());
        assertTrue(hasError(immutable, "environmentId", "ENVIRONMENT_IMMUTABLE"), immutable.body().toString());
        assertEquals("\"1\"", getFlag(created.id()).etag());
    }

    @Test
    @DisplayName("UAC-FLG-05 to 07 a name is unique per workspace and environment")
    void namesAreUniquePerWorkspaceAndEnvironment() {
        String payments = workspace("Payments team");
        String search = workspace("Search team");
        createOk(flagBody("payments-api", payments, "BOOLEAN", BOOLEAN_VALUE));

        Response sameEnvironment = createFlag(flagBody("payments-api", payments, "BOOLEAN", BOOLEAN_VALUE));
        Response otherEnvironment = createFlag(flagBodyIn("payments-api", DESCRIPTION, payments, testEnvId,
                "BOOLEAN", BOOLEAN_VALUE, null, null));
        Response otherWorkspace = createFlag(flagBody("payments-api", search, "BOOLEAN", BOOLEAN_VALUE));

        assertEquals(409, sameEnvironment.status());
        assertEquals(201, otherEnvironment.status());
        assertEquals(201, otherWorkspace.status(), otherWorkspace.body().toString());
    }

    @Test
    @DisplayName("UAC-FLG-12 to 22 a shared-in name clashes only inside the same environment")
    void aSharedInNameClashesOnlyInTheSameEnvironment() {
        String payments = workspace("Payments team");
        String search = workspace("Search team");
        createOk(flagBody("shared-toggle", payments, "BOOLEAN", BOOLEAN_VALUE, shares(search), null));

        Response sameEnvironment = createFlag(flagBody("shared-toggle", search, "BOOLEAN", BOOLEAN_VALUE));
        Response otherEnvironment = createFlag(flagBodyIn("shared-toggle", DESCRIPTION, search, testEnvId,
                "BOOLEAN", BOOLEAN_VALUE, null, null));

        assertEquals(409, sameEnvironment.status());
        assertEquals(201, otherEnvironment.status(), otherEnvironment.body().toString());
    }

    private static String randomUuid() {
        return java.util.UUID.randomUUID().toString();
    }
}
