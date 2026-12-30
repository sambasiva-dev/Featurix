package io.featurix.core.featureflag;

import static io.featurix.core.featureflag.FeatureFlagRequests.acceptedBody;
import static io.featurix.core.featureflag.FeatureFlagRequests.assertFieldCode;
import static io.featurix.core.featureflag.FeatureFlagRequests.assertFieldViolation;
import static io.featurix.core.featureflag.FeatureFlagRequests.booleanBody;
import static io.featurix.core.featureflag.FeatureFlagRequests.rejectedBody;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import io.featurix.core.workspace.WorkspaceRules;
import org.junit.jupiter.api.Test;

class FeatureFlagOwnerAndShapeTest {

    private static final String BODY_WITHOUT_OWNER = "{\"name\":\"payments-api\","
            + "\"description\":\"Payments API toggle\",\"type\":\"BOOLEAN\",\"value\":{\"enabled\":true}}";

    @Test
    void malformedOwnerIsRejectedOnWorkspaceId() {
        String body = booleanBody("").replace(FeatureFlagRequests.OWNER.toString(), "not-a-uuid");

        assertFieldCode(rejectedBody(body), "workspaceId", FieldViolation.INVALID);
    }

    @Test
    void absentOrNullOwnerIsRejectedOnWorkspaceId() {
        assertFieldCode(rejectedBody(BODY_WITHOUT_OWNER), "workspaceId", FieldViolation.REQUIRED);

        String nullOwner = booleanBody("").replace("\"workspaceId\":\"" + FeatureFlagRequests.OWNER + "\"",
                "\"workspaceId\":null");
        assertFieldCode(rejectedBody(nullOwner), "workspaceId", FieldViolation.REQUIRED);
    }

    @Test
    void globalMayOwnAFeatureFlagWithoutAnExistenceCheck() {
        String body = booleanBody("").replace(FeatureFlagRequests.OWNER.toString(),
                WorkspaceRules.GLOBAL_ID.toString());

        FeatureFlag flag = acceptedBody(body);

        assertEquals(WorkspaceRules.GLOBAL_ID, flag.workspaceId());
    }

    @Test
    void workspaceNameIsRejectedAsAnUnknownProperty() {
        List<FieldViolation> violations = rejectedBody(booleanBody(",\"workspaceName\":\"Payments team\""));

        assertFieldCode(violations, "workspaceName", FieldViolation.UNKNOWN_PROPERTY);
    }

    @Test
    void unknownPropertyIsRejectedByName() {
        assertFieldCode(rejectedBody(booleanBody(",\"color\":\"red\"")), "color", FieldViolation.UNKNOWN_PROPERTY);
    }

    @Test
    void timezoneOnAScheduledBodyIsRejectedByName() {
        String body = "{\"name\":\"payments-api\",\"description\":\"Payments API toggle\",\"workspaceId\":\""
                + FeatureFlagRequests.OWNER + "\",\"type\":\"SCHEDULED\",\"value\":{\"cron\":\"0 9 * * 1-5\"},"
                + "\"timezone\":\"Europe/Berlin\"}";

        assertFieldCode(rejectedBody(body), "timezone", FieldViolation.UNKNOWN_PROPERTY);
    }

    @Test
    void malformedSharedWorkspaceIsRejectedOnItsIndex() {
        String body = booleanBody(",\"sharedWorkspaces\":[\"not-a-uuid\"]");

        assertFieldCode(rejectedBody(body), "sharedWorkspaces[0]", FieldViolation.INVALID);
    }

    @Test
    void fiftyOneSharedWorkspacesAreRejectedAndFiftyAreKeptInOrder() {
        List<UUID> fifty = new ArrayList<>();
        for (int index = 1; index <= 50; index++) {
            fifty.add(new UUID(0L, index));
        }
        List<UUID> fiftyOne = new ArrayList<>(fifty);
        fiftyOne.add(new UUID(0L, 51));

        assertFieldCode(rejectedBody(booleanBody(",\"sharedWorkspaces\":" + shares(fiftyOne))),
                "sharedWorkspaces", FieldViolation.INVALID_LENGTH);

        FeatureFlag accepted = acceptedBody(booleanBody(",\"sharedWorkspaces\":" + shares(fifty)));
        assertEquals(fifty, accepted.sharedWorkspaces());
    }

    @Test
    void absentSharedWorkspacesIsEmptyAndAnEmptyListIsEmpty() {
        assertEquals(List.of(), acceptedBody(booleanBody("")).sharedWorkspaces());
        assertEquals(List.of(), acceptedBody(booleanBody(",\"sharedWorkspaces\":[]")).sharedWorkspaces());
    }

    @Test
    void sharedWorkspacesAboveTheLimitBuiltDirectlyAreRefused() {
        List<UUID> fiftyOne = new ArrayList<>();
        for (int index = 1; index <= 51; index++) {
            fiftyOne.add(new UUID(0L, index));
        }

        FeatureFlagValidationException exception = assertThrows(FeatureFlagValidationException.class,
                () -> new FeatureFlag("payments-api", "Payments API toggle", FeatureFlagRequests.OWNER, FeatureFlagRequests.ENVIRONMENT, fiftyOne,
                        FeatureFlagType.BOOLEAN, FeatureFlagValue.of(FeatureFlagType.BOOLEAN,
                                FeatureFlagRequests.json("{\"enabled\":true}")), false));

        assertFieldViolation(exception.violations(), "sharedWorkspaces");
        assertTrue(exception.violations().stream()
                .anyMatch(violation -> violation.code().equals(FieldViolation.INVALID_LENGTH)));
    }

    @Test
    void environmentIdIsRequiredAndMustBeAUuid() {
        String withoutEnvironment = FeatureFlagRequests.booleanBody("")
                .replace(",\"environmentId\":\"" + FeatureFlagRequests.ENVIRONMENT + "\"", "");
        assertFieldCode(FeatureFlagRequests.rejectedBody(withoutEnvironment), "environmentId",
                FieldViolation.REQUIRED);
        assertFieldCode(FeatureFlagRequests.rejectedBody(FeatureFlagRequests.booleanBody("")
                .replace("\"" + FeatureFlagRequests.ENVIRONMENT + "\"", "null")), "environmentId",
                FieldViolation.REQUIRED);
        assertFieldCode(FeatureFlagRequests.rejectedBody(FeatureFlagRequests.booleanBody("")
                .replace("\"" + FeatureFlagRequests.ENVIRONMENT + "\"", "\"not-a-uuid\"")), "environmentId",
                FieldViolation.INVALID);
        assertFieldCode(FeatureFlagRequests.rejectedBody(FeatureFlagRequests.booleanBody("")
                .replace("\"" + FeatureFlagRequests.ENVIRONMENT + "\"", "5")), "environmentId",
                FieldViolation.INVALID);
        assertEquals(FeatureFlagRequests.ENVIRONMENT,
                FeatureFlagRequests.acceptedBody(FeatureFlagRequests.booleanBody("")).environmentId());
    }

    @Test
    void environmentIsNotAcceptedAsAProperty() {
        assertFieldCode(FeatureFlagRequests.rejectedBody(FeatureFlagRequests.booleanBody(
                ",\"environment\":{\"id\":\"" + FeatureFlagRequests.ENVIRONMENT + "\"}")), "environment",
                FieldViolation.UNKNOWN_PROPERTY);
    }

    private static String shares(List<UUID> ids) {
        StringBuilder text = new StringBuilder("[");
        for (int index = 0; index < ids.size(); index++) {
            if (index > 0) {
                text.append(',');
            }
            text.append('"').append(ids.get(index)).append('"');
        }
        return text.append(']').toString();
    }
}
