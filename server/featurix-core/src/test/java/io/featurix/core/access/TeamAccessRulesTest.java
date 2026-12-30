package io.featurix.core.access;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import io.featurix.core.access.AccessProfile.AssignedRole;
import io.featurix.core.access.AccessProfile.TeamAssignedRole;
import io.featurix.core.role.Responsibility;
import io.featurix.core.role.RoleRules;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The rules that read team assignments: workspace scoping, the union with direct rights, and the new write rules. */
class TeamAccessRulesTest {

    private static final UUID P = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID S = UUID.fromString("00000000-0000-0000-0000-0000000000c2");
    private static final UUID DEV = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final UUID TEST = UUID.fromString("00000000-0000-0000-0000-0000000000d2");
    private static final UUID ROLE = UUID.fromString("00000000-0000-0000-0000-0000000000a1");

    private static TeamAssignedRole team(UUID workspace, UUID environment, Responsibility... grants) {
        return new TeamAssignedRole(workspace, ROLE, environment, Set.of(grants));
    }

    private static AssignedRole direct(UUID environment, Responsibility... grants) {
        return new AssignedRole(ROLE, environment, Set.of(grants));
    }

    private static AccessProfile profile(List<AssignedRole> direct, List<TeamAssignedRole> team) {
        return new AccessProfile(true, direct, team);
    }

    @Test
    @DisplayName("WST-U-01 a team grant counts for its own workspace and environment only")
    void teamGrantIsScoped() {
        AccessProfile p = profile(List.of(), List.of(team(P, DEV, Responsibility.MANAGE_FLAG)));

        assertTrue(AccessRules.flagWrite(p, Responsibility.MANAGE_FLAG, DEV, P).allowed());
        assertTrue(AccessRules.flagWrite(p, Responsibility.EDIT_FLAG, DEV, P).allowed());
        assertFalse(AccessRules.flagWrite(p, Responsibility.MANAGE_FLAG, DEV, S).allowed());
        assertFalse(AccessRules.flagWrite(p, Responsibility.MANAGE_FLAG, TEST, P).allowed());
        assertFalse(AccessRules.flagWrite(p, Responsibility.MANAGE_FLAG, DEV, null).allowed());
        assertFalse(AccessRules.flagWrite(p, Responsibility.MANAGE_FLAG, DEV).allowed());
    }

    @Test
    @DisplayName("WST-U-02 a direct right ignores the workspace, so a null workspace never reduces it")
    void directRightIgnoresTheWorkspace() {
        AccessProfile p = profile(List.of(direct(DEV, Responsibility.MANAGE_FLAG)), List.of());

        assertTrue(AccessRules.flagWrite(p, Responsibility.MANAGE_FLAG, DEV, null).allowed());
        assertTrue(AccessRules.flagWrite(p, Responsibility.MANAGE_FLAG, DEV, S).allowed());
    }

    @Test
    @DisplayName("WST-U-03 team rows never make an administrator or a user reader")
    void teamRowsDoNotAdministerOrRead() {
        AccessProfile p = profile(List.of(), List.of(
                new TeamAssignedRole(P, RoleRules.ADMIN_ID, DEV, Set.of(Responsibility.MANAGE_WORKSPACE)),
                team(P, DEV, Responsibility.MANAGE_WORKSPACE)));

        assertFalse(AccessRules.isAdministrator(p));
        assertFalse(AccessRules.mayReadUsers(p));
        assertFalse(AccessRules.permitsOnAnyEnvironment(p, Responsibility.MANAGE_WORKSPACE));
        assertFalse(AccessRules.workspaceWrite(p).allowed());
    }

    @Test
    @DisplayName("WST-U-04 workspace write is an administrator or a direct Manage-Workspace")
    void workspaceWriteRule() {
        assertTrue(AccessRules.workspaceWrite(profile(List.of(direct(TEST, Responsibility.MANAGE_WORKSPACE)),
                List.of())).allowed());
        AccessDecision none = AccessRules.workspaceWrite(profile(List.of(direct(DEV, Responsibility.EDIT_FLAG)),
                List.of()));
        assertFalse(none.allowed());
        assertEquals(DenialReason.MISSING_GRANT, none.reason());
        assertEquals(DenialReason.USER_NOT_REGISTERED,
                AccessRules.workspaceWrite(AccessProfile.UNREGISTERED).reason());
    }

    @Test
    @DisplayName("WST-U-05 workspace write: administrator and a direct Manage-Workspace allow, a team grant, Manage-Flag only and no assignment deny")
    void teamManageWorkspaceIsInert() {
        AccessProfile p = profile(List.of(), List.of(team(P, TEST, Responsibility.MANAGE_WORKSPACE)));

        assertFalse(AccessRules.workspaceWrite(p).allowed());
        assertTrue(AccessRules.workspaceWrite(profile(List.of(direct(DEV, Responsibility.MANAGE_WORKSPACE)),
                List.of())).allowed());
        assertTrue(AccessRules.workspaceWrite(profile(List.of(new AssignedRole(RoleRules.ADMIN_ID, DEV, Set.of())),
                List.of())).allowed());
        assertFalse(AccessRules.workspaceWrite(profile(List.of(direct(DEV, Responsibility.MANAGE_FLAG)), List.of()))
                .allowed());
        assertEquals(io.featurix.core.access.DenialReason.MISSING_GRANT,
                AccessRules.workspaceWrite(profile(List.of(), List.of())).reason());
        assertEquals(io.featurix.core.access.DenialReason.USER_NOT_REGISTERED,
                AccessRules.workspaceWrite(AccessProfile.UNREGISTERED).reason());
    }

    @Test
    @DisplayName("WST-U-06 flagWriteSomewhere counts team rows of any workspace")
    void flagWriteSomewhereCountsTeams() {
        assertTrue(AccessRules.flagWriteSomewhere(profile(List.of(), List.of(team(S, TEST, Responsibility.EDIT_FLAG))),
                Responsibility.EDIT_FLAG).allowed());
        assertFalse(AccessRules.flagWriteSomewhere(profile(List.of(), List.of(team(S, TEST, Responsibility.VIEW_FLAG))),
                Responsibility.EDIT_FLAG).allowed());
    }

    @Test
    @DisplayName("WST-U-07 an update that keeps the owner needs the owner's team; a move needs both teams")
    void flagUpdateTargetRule() {
        AccessProfile owner = profile(List.of(), List.of(team(P, DEV, Responsibility.EDIT_FLAG)));
        AccessProfile both = profile(List.of(), List.of(team(P, DEV, Responsibility.EDIT_FLAG),
                team(S, DEV, Responsibility.EDIT_FLAG)));
        AccessProfile targetOnly = profile(List.of(), List.of(team(S, DEV, Responsibility.EDIT_FLAG)));

        assertTrue(AccessRules.flagUpdateTarget(owner, Responsibility.EDIT_FLAG, DEV, P, P).allowed());
        assertFalse(AccessRules.flagUpdateTarget(owner, Responsibility.EDIT_FLAG, DEV, P, S).allowed());
        assertFalse(AccessRules.flagUpdateTarget(owner, Responsibility.EDIT_FLAG, DEV, P, null).allowed());
        assertTrue(AccessRules.flagUpdateTarget(both, Responsibility.EDIT_FLAG, DEV, P, S).allowed());
        assertFalse(AccessRules.flagUpdateTarget(targetOnly, Responsibility.EDIT_FLAG, DEV, P, S).allowed());
        assertTrue(AccessRules.flagUpdateTarget(profile(List.of(direct(DEV, Responsibility.EDIT_FLAG)), List.of()),
                Responsibility.EDIT_FLAG, DEV, P, null).allowed());
        assertFalse(AccessRules.flagUpdateTarget(profile(List.of(direct(TEST, Responsibility.MANAGE_FLAG)), List.of()),
                Responsibility.EDIT_FLAG, DEV, P, S).allowed());
    }

    @Test
    @DisplayName("WST-U-08 a profile rejects team rows when unregistered; the two-argument form has none")
    void profileRules() {
        assertThrows(IllegalArgumentException.class,
                () -> new AccessProfile(false, List.of(), List.of(team(P, DEV, Responsibility.EDIT_FLAG))));
        assertTrue(new AccessProfile(true, List.of()).teamAssignments().isEmpty());
        assertThrows(UnsupportedOperationException.class,
                () -> new AccessProfile(true, List.of(), List.of()).teamAssignments().add(team(P, DEV)));
    }
}
