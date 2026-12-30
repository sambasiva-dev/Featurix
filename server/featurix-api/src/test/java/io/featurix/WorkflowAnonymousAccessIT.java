package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Workflow endpoints require a valid token. I-60 (read lists the seeded Standard Release workflow) lives in
 * {@link SeededTokenAccessIT}.
 */
class WorkflowAnonymousAccessIT extends AbstractSecurityIT {

    private String body() {
        return workflowBody("Release path", "Main release route", createEnvironment("Dev"),
                createEnvironment("Stage"));
    }

    @Test
    @DisplayName("I-61 workflows: write with an administrator token succeeds")
    void writeWithValidTokenReturns201() {
        Reply created = postAs(tokens.admin(), WORKFLOWS, body());

        assertEquals(201, created.status(), created.text());
    }

    @Test
    @DisplayName("I-62 workflows: read without a token is rejected")
    void listWithoutCredentialsReturns401() {
        assertUnauthorizedNoToken(getAs(null, WORKFLOWS), WORKFLOWS);
    }

    @Test
    @DisplayName("I-63 workflows: write without a token is rejected and stores nothing")
    void createWithoutCredentialsReturns401AndStoresNothing() {
        String body = body();
        long before = scalar("SELECT count(*) FROM workflows");

        Reply created = postAs(null, WORKFLOWS, body);

        assertUnauthorizedNoToken(created, WORKFLOWS);
        assertEquals(before, scalar("SELECT count(*) FROM workflows"));
    }

    @Test
    @DisplayName("I-64 workflows: wrong-audience token is rejected")
    void wrongAudienceTokenReturns401() {
        assertUnauthorizedInvalidToken(getAs(tokens.wrongAudience(), WORKFLOWS), WORKFLOWS);
    }
}
