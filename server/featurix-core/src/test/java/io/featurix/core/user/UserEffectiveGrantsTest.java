package io.featurix.core.user;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import io.featurix.core.role.Responsibility;
import io.featurix.core.role.RoleGrant;
import org.junit.jupiter.api.Test;

/**
 * Effective rights of a user, from assignments built the way the persistence join builds them: only the role's grants
 * on the assigned environment. Pins UAC-USR-41 to UAC-USR-44, UAC-U-04 and UAC-D-19. No mocks.
 */
class UserEffectiveGrantsTest {

    private static final UUID DEV = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final UUID TEST = UUID.fromString("00000000-0000-0000-0000-0000000000d2");
    private static final UUID STAGE = UUID.fromString("00000000-0000-0000-0000-0000000000d3");
    private static final UUID DEVELOPER = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID TESTER = UUID.fromString("00000000-0000-0000-0000-0000000000b2");
    private static final UUID MANAGER = UUID.fromString("00000000-0000-0000-0000-0000000000b3");
    private static final Instant NOW = Instant.parse("2026-12-30T00:00:00Z");

    private static final Set<Responsibility> VIEWS = EnumSet.of(Responsibility.VIEW_ENVIRONMENT,
            Responsibility.VIEW_FLAG, Responsibility.VIEW_WORKFLOW, Responsibility.VIEW_WORKSPACE);

    private static Set<Responsibility> with(Responsibility... extra) {
        Set<Responsibility> grants = EnumSet.copyOf(VIEWS);
        grants.addAll(List.of(extra));
        return grants;
    }

    private static UserAssignment developerOnDev() {
        return new UserAssignment(DEVELOPER, "Developer", DEV, "Dev", with(Responsibility.MANAGE_FLAG));
    }

    private static UserAssignment testerOnTest() {
        return new UserAssignment(TESTER, "Tester", TEST, "Test",
                with(Responsibility.EDIT_FLAG, Responsibility.APPROVE_PROPAGATION));
    }

    private static User user(UserAssignment... assignments) {
        return new User(UUID.randomUUID(), "u-1", List.of(assignments), NOW, NOW);
    }

    private static Set<String> names(List<RoleGrant> grants, UUID environment) {
        return grants.stream().filter(grant -> grant.environmentId().equals(environment))
                .map(grant -> grant.responsibility().wireName()).collect(Collectors.toSet());
    }

    @Test
    void developerOnDevGivesExactlySixGrantsOnDevAndNoneElsewhere() {
        List<RoleGrant> effective = user(developerOnDev()).effectiveGrants();

        assertEquals(Set.of("Edit-Flag", "Manage-Flag", "View-Environment", "View-Flag", "View-Workflow",
                "View-Workspace"), names(effective, DEV));
        assertEquals(6, effective.size());
        assertEquals(Set.of(), names(effective, TEST));
        assertEquals(Set.of(), names(effective, STAGE));
    }

    @Test
    void aRoleThatGrantsMoreElsewhereAddsNothingOnTheAssignedEnvironment() {
        UserAssignment managerOnDev = new UserAssignment(MANAGER, "Manager", DEV, "Dev",
                with(Responsibility.MANAGE_FLAG));

        List<RoleGrant> effective = user(managerOnDev).effectiveGrants();

        assertEquals(true, names(effective, DEV).contains("Manage-Flag"));
        assertEquals(Set.of(), names(effective, TEST));
        assertEquals(Set.of(), names(effective, STAGE));
    }

    @Test
    void differentEnvironmentsCombine() {
        List<RoleGrant> effective = user(developerOnDev(), testerOnTest()).effectiveGrants();

        assertEquals(true, names(effective, DEV).contains("Manage-Flag"));
        assertEquals(true, names(effective, TEST).contains("Edit-Flag"));
        assertEquals(false, names(effective, TEST).contains("Manage-Flag"));
    }

    @Test
    void overlappingAssignmentsDoNotDuplicateAGrant() {
        UserAssignment testerOnDev = new UserAssignment(TESTER, "Tester", DEV, "Dev", with());

        List<RoleGrant> effective = user(developerOnDev(), testerOnDev).effectiveGrants();

        assertEquals(1, effective.stream().filter(grant -> grant.environmentId().equals(DEV)
                && grant.responsibility() == Responsibility.VIEW_FLAG).count());
    }

    @Test
    void implicationIsOneStepAndNeverLeavesTheEnvironment() {
        assertEquals(List.of(Responsibility.EDIT_FLAG, Responsibility.VIEW_FLAG), Responsibility.MANAGE_FLAG.implies());
        assertEquals(List.of(Responsibility.VIEW_WORKSPACE), Responsibility.MANAGE_WORKSPACE.implies());
        assertEquals(List.of(), Responsibility.EDIT_FLAG.implies());
        assertEquals(List.of(), Responsibility.APPROVE_PROPAGATION.implies());
    }

    @Test
    void assignmentsAreOrderedByRoleNameIgnoringCaseThenEnvironmentName() {
        UserAssignment tester = testerOnTest();
        UserAssignment developerOnTest = new UserAssignment(DEVELOPER, "developer", TEST, "Test", with());

        User user = user(tester, developerOnTest, developerOnDev());

        assertEquals(List.of("Dev", "Test", "Test"),
                user.assignments().stream().map(UserAssignment::environmentName).toList());
        assertEquals(List.of("Developer", "developer", "Tester"),
                user.assignments().stream().map(UserAssignment::roleName).toList());
    }

    @Test
    void effectiveGrantsAreOrderedByResponsibilityNameIgnoringCaseThenEnvironmentName() {
        List<RoleGrant> effective = user(testerOnTest(), developerOnDev()).effectiveGrants();

        List<String> order = effective.stream()
                .map(grant -> grant.responsibility().wireName() + "@" + grant.environmentName()).toList();
        assertEquals(List.of("Approve-Propagation@Test", "Edit-Flag@Dev", "Edit-Flag@Test", "Manage-Flag@Dev",
                "View-Environment@Dev", "View-Environment@Test", "View-Flag@Dev", "View-Flag@Test",
                "View-Workflow@Dev", "View-Workflow@Test", "View-Workspace@Dev", "View-Workspace@Test"), order);
    }
}
