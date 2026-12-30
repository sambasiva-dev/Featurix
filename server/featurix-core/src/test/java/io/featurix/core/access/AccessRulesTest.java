package io.featurix.core.access;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import io.featurix.core.access.AccessProfile.AssignedRole;
import io.featurix.core.role.Responsibility;
import io.featurix.core.role.RoleRules;
import org.junit.jupiter.api.Test;

/** Pure access rules: real records, no mocks. Pins UAC-U-01, UAC-U-02, UAC-U-03 and UAC-U-05. */
class AccessRulesTest {

    private static final UUID DEV = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final UUID TEST = UUID.fromString("00000000-0000-0000-0000-0000000000d2");
    private static final UUID OTHER_ROLE = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final Set<Responsibility> VIEWS = Set.of(Responsibility.VIEW_ENVIRONMENT, Responsibility.VIEW_FLAG,
            Responsibility.VIEW_WORKFLOW, Responsibility.VIEW_WORKSPACE);

    private static AccessProfile profile(AssignedRole... assignments) {
        return new AccessProfile(true, List.of(assignments));
    }

    private static AssignedRole assigned(UUID role, UUID environment, Responsibility... grants) {
        return new AssignedRole(role, environment, Set.of(grants));
    }

    @Test
    void adminIsRecognisedByRoleIdWhateverTheEnvironmentAndGrants() {
        assertTrue(AccessRules.isAdministrator(profile(assigned(RoleRules.ADMIN_ID, DEV))));
        assertTrue(AccessRules.isAdministrator(profile(assigned(RoleRules.ADMIN_ID, TEST))));
    }

    @Test
    void aRoleNamedAdminWithAnotherIdIsNotAnAdministrator() {
        AccessProfile lookalike = profile(assigned(OTHER_ROLE, DEV, Responsibility.values()));

        assertFalse(AccessRules.isAdministrator(lookalike));
    }

    @Test
    void anUnregisteredProfileIsNotAnAdministrator() {
        assertFalse(AccessRules.isAdministrator(AccessProfile.UNREGISTERED));
    }

    @Test
    void anUnregisteredProfileCannotCarryAssignments() {
        assertThrows(IllegalArgumentException.class,
                () -> new AccessProfile(false, List.of(assigned(RoleRules.ADMIN_ID, DEV))));
    }

    @Test
    void manageFlagOnDevPermitsEditAndManageOnDevOnly() {
        AccessProfile developer = profile(assigned(OTHER_ROLE, DEV, Responsibility.MANAGE_FLAG));

        assertTrue(AccessRules.permits(developer, Responsibility.EDIT_FLAG, DEV));
        assertTrue(AccessRules.permits(developer, Responsibility.MANAGE_FLAG, DEV));
        assertTrue(AccessRules.permits(developer, Responsibility.VIEW_FLAG, DEV));
        assertFalse(AccessRules.permits(developer, Responsibility.MANAGE_FLAG, TEST));
        assertFalse(AccessRules.permits(developer, Responsibility.EDIT_FLAG, TEST));
    }

    @Test
    void editFlagOnTestDoesNotPermitManageFlagAnywhere() {
        AccessProfile tester = profile(assigned(OTHER_ROLE, TEST, Responsibility.EDIT_FLAG));

        assertTrue(AccessRules.permits(tester, Responsibility.EDIT_FLAG, TEST));
        assertFalse(AccessRules.permits(tester, Responsibility.MANAGE_FLAG, TEST));
        assertFalse(AccessRules.permitsOnAnyEnvironment(tester, Responsibility.MANAGE_FLAG));
    }

    @Test
    void viewsAloneDoNotPermitEditOrManage() {
        AccessProfile reader = profile(new AssignedRole(OTHER_ROLE, DEV, VIEWS));

        assertFalse(AccessRules.permits(reader, Responsibility.EDIT_FLAG, DEV));
        assertFalse(AccessRules.permits(reader, Responsibility.MANAGE_FLAG, DEV));
        assertTrue(AccessRules.permits(reader, Responsibility.VIEW_FLAG, DEV));
    }

    @Test
    void anUnregisteredProfilePermitsNothing() {
        assertFalse(AccessRules.permits(AccessProfile.UNREGISTERED, Responsibility.VIEW_FLAG, DEV));
        assertFalse(AccessRules.permitsOnAnyEnvironment(AccessProfile.UNREGISTERED, Responsibility.VIEW_FLAG));
    }

    @Test
    void mayReadUsersByGrantAndNeverByRoleName() {
        assertTrue(AccessRules.mayReadUsers(profile(assigned(RoleRules.ADMIN_ID, DEV))));
        assertTrue(AccessRules.mayReadUsers(profile(assigned(OTHER_ROLE, DEV, Responsibility.MANAGE_WORKSPACE))));
        assertFalse(AccessRules.mayReadUsers(profile(assigned(OTHER_ROLE, TEST, Responsibility.EDIT_FLAG))));
        assertFalse(AccessRules.mayReadUsers(AccessProfile.UNREGISTERED));
    }

    @Test
    void denialReasonsDistinguishUnregisteredFromMissingGrantAndFromAdministration() {
        AccessProfile tester = profile(assigned(OTHER_ROLE, TEST, Responsibility.EDIT_FLAG));

        assertEquals(DenialReason.USER_NOT_REGISTERED, AccessRules.userRead(AccessProfile.UNREGISTERED).reason());
        assertEquals(DenialReason.MISSING_GRANT, AccessRules.userRead(tester).reason());
        assertEquals(DenialReason.NOT_AN_ADMINISTRATOR, AccessRules.administration(tester).reason());
        assertEquals(DenialReason.NOT_AN_ADMINISTRATOR,
                AccessRules.administration(AccessProfile.UNREGISTERED).reason());
        assertEquals(DenialReason.USER_NOT_REGISTERED,
                AccessRules.flagWrite(AccessProfile.UNREGISTERED, Responsibility.MANAGE_FLAG, DEV).reason());
        assertEquals(DenialReason.MISSING_GRANT,
                AccessRules.flagWrite(tester, Responsibility.MANAGE_FLAG, TEST).reason());
        assertTrue(AccessRules.administration(profile(assigned(RoleRules.ADMIN_ID, DEV))).allowed());
        assertTrue(AccessRules.userRead(profile(assigned(RoleRules.ADMIN_ID, DEV))).allowed());
    }

    @Test
    void anAdministratorMayWriteFlagsOnAnEnvironmentTheAdminRoleHoldsNoGrantOn() {
        AccessProfile admin = profile(assigned(RoleRules.ADMIN_ID, DEV));

        assertTrue(AccessRules.flagWrite(admin, Responsibility.MANAGE_FLAG, TEST).allowed());
        assertTrue(AccessRules.flagWriteSomewhere(admin, Responsibility.EDIT_FLAG).allowed());
    }

    @Test
    void flagWriteSomewhereRefusesACallerWhoHoldsTheResponsibilityNowhere() {
        AccessProfile reader = profile(new AssignedRole(OTHER_ROLE, DEV, VIEWS));

        assertEquals(DenialReason.MISSING_GRANT,
                AccessRules.flagWriteSomewhere(reader, Responsibility.EDIT_FLAG).reason());
        assertTrue(AccessRules.flagWriteSomewhere(
                profile(assigned(OTHER_ROLE, TEST, Responsibility.EDIT_FLAG)), Responsibility.EDIT_FLAG).allowed());
    }

    @Test
    void approvePropagationAnywhereMakesNobodyAnAdministratorOrAWriter() {
        AccessProfile approver = profile(assigned(OTHER_ROLE, TEST, Responsibility.APPROVE_PROPAGATION),
                assigned(OTHER_ROLE, DEV, Responsibility.APPROVE_PROPAGATION));

        assertFalse(AccessRules.isAdministrator(approver));
        for (Responsibility write : List.of(Responsibility.MANAGE_FLAG, Responsibility.EDIT_FLAG,
                Responsibility.MANAGE_WORKSPACE)) {
            assertFalse(AccessRules.permitsOnAnyEnvironment(approver, write), write.wireName());
        }
        assertFalse(AccessRules.administration(approver).allowed());
        assertFalse(AccessRules.mayReadUsers(approver));
    }

    @Test
    void aDecisionCarriesAReasonExactlyWhenItDenies() {
        assertTrue(AccessDecision.allow().allowed());
        assertEquals(null, AccessDecision.allow().reason());
        assertThrows(IllegalArgumentException.class, () -> new AccessDecision(true, DenialReason.MISSING_GRANT));
        assertThrows(IllegalArgumentException.class, () -> new AccessDecision(false, null));
    }
}
