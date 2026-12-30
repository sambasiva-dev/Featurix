package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Environment endpoints require a valid token. The shared {@code client} still sends an {@code ADMIN} token for
 * fixtures; every call under test goes through {@link #send} with exactly the {@code Authorization} header it names.
 * I-50 (read lists the seeded environments) lives in {@link SeededTokenAccessIT}.
 */
class EnvironmentAnonymousAccessIT extends AbstractSecurityIT {

    private static final String BODY = "{\"name\":\"NoAuth\",\"description\":\"No credentials\"}";

    @Test
    @DisplayName("I-51 environments: write with an administrator token succeeds")
    void writeWithValidTokenReturns201() {
        Reply created = postAs(tokens.admin(), PATH, BODY);

        assertEquals(201, created.status(), created.text());
        assertEquals("NoAuth", created.json().path("name").asString());
        assertEquals(200, get(PATH + "/" + created.json().path("id").asString()).status());
    }

    @Test
    @DisplayName("I-52 environments: read without a token is rejected")
    void listWithoutAuthorizationHeaderReturns401() {
        insert("QA", null, 1L);

        Reply response = getAs(null, PATH);

        assertUnauthorizedNoToken(response, PATH);
    }

    @Test
    @DisplayName("I-53 environments: write without a token is rejected and stores nothing")
    void createWithoutAuthorizationHeaderReturns401AndStoresNothing() {
        long before = environmentCount();

        Reply created = postAs(null, PATH, BODY);

        assertUnauthorizedNoToken(created, PATH);
        assertEquals(before, environmentCount());
        assertTrue(get(PATH).body().valueStream().noneMatch(item -> "NoAuth".equals(item.path("name").asString())));
    }

    @Test
    @DisplayName("I-54 environments: expired token is rejected")
    void expiredTokenReturns401() {
        assertUnauthorizedInvalidToken(getAs(tokens.expired(120), PATH), PATH);
    }
}
