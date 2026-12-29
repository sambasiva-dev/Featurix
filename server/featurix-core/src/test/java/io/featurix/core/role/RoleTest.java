package io.featurix.core.role;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class RoleTest {

    private static final UUID DEV_ID = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final UUID TEST_ID = UUID.fromString("00000000-0000-0000-0000-0000000000d2");
    private static final UUID STAGE_ID = UUID.fromString("00000000-0000-0000-0000-0000000000d3");
    private static final UUID PROD_ID = UUID.fromString("00000000-0000-0000-0000-0000000000d4");
    private static final Instant NOW = Instant.parse("2026-12-29T00:00:00Z");

    private static RoleGrant dev(Responsibility responsibility) {
        return new RoleGrant(responsibility, DEV_ID, "Dev");
    }

    private static Role role(RoleGrant... grants) {
        return new Role(UUID.randomUUID(), "Auditor", "Reads everything", List.of(grants), NOW, NOW, 1L);
    }

    @Test
    void loneManageFlagOnDevEffectsEditManageAndViewOnDev() {
        Role role = role(dev(Responsibility.MANAGE_FLAG));

        assertEquals(List.of(dev(Responsibility.MANAGE_FLAG)), role.grants());
        assertEquals(List.of(dev(Responsibility.EDIT_FLAG), dev(Responsibility.MANAGE_FLAG),
                dev(Responsibility.VIEW_FLAG)), role.effectiveGrants());
    }

    @Test
    void explicitEditFlagIsNotDuplicatedByManageFlag() {
        Role role = role(dev(Responsibility.MANAGE_FLAG), dev(Responsibility.EDIT_FLAG));

        List<RoleGrant> effective = role.effectiveGrants();

        assertEquals(List.of(dev(Responsibility.EDIT_FLAG), dev(Responsibility.MANAGE_FLAG),
                dev(Responsibility.VIEW_FLAG)), effective);
        assertEquals(1, effective.stream().filter(g -> g.equals(dev(Responsibility.EDIT_FLAG))).count());
    }

    @Test
    void impliedGrantsNeverLeaveTheEnvironmentOfTheirSource() {
        List<RoleGrant> onlyDev = role(dev(Responsibility.MANAGE_FLAG)).effectiveGrants();
        assertTrue(onlyDev.stream().allMatch(g -> g.environmentId().equals(DEV_ID)));

        List<RoleGrant> withTest = role(dev(Responsibility.MANAGE_FLAG),
                new RoleGrant(Responsibility.VIEW_FLAG, TEST_ID, "Test")).effectiveGrants();
        List<RoleGrant> onTest = withTest.stream().filter(g -> g.environmentId().equals(TEST_ID)).toList();
        assertEquals(List.of(new RoleGrant(Responsibility.VIEW_FLAG, TEST_ID, "Test")), onTest);
        assertEquals(4, withTest.size());
    }

    @Test
    void effectiveGrantsOrderIsATotalOrder() {
        UUID lowId = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID highId = UUID.fromString("00000000-0000-0000-0000-000000000002");
        Role role = role(
                new RoleGrant(Responsibility.VIEW_FLAG, PROD_ID, "Production"),
                new RoleGrant(Responsibility.VIEW_FLAG, STAGE_ID, "Stage"),
                new RoleGrant(Responsibility.VIEW_FLAG, highId, "Same"),
                new RoleGrant(Responsibility.VIEW_FLAG, lowId, "Same"),
                new RoleGrant(Responsibility.EDIT_FLAG, TEST_ID, "Test"),
                new RoleGrant(Responsibility.APPROVE_PROPAGATION, DEV_ID, "Dev"));

        assertEquals(List.of(
                new RoleGrant(Responsibility.APPROVE_PROPAGATION, DEV_ID, "Dev"),
                new RoleGrant(Responsibility.EDIT_FLAG, TEST_ID, "Test"),
                new RoleGrant(Responsibility.VIEW_FLAG, PROD_ID, "Production"),
                new RoleGrant(Responsibility.VIEW_FLAG, lowId, "Same"),
                new RoleGrant(Responsibility.VIEW_FLAG, highId, "Same"),
                new RoleGrant(Responsibility.VIEW_FLAG, STAGE_ID, "Stage")), role.effectiveGrants());
    }

    @Test
    void explicitGrantsAreSortedLikeEffectiveGrants() {
        Role role = role(
                new RoleGrant(Responsibility.VIEW_FLAG, STAGE_ID, "Stage"),
                new RoleGrant(Responsibility.VIEW_FLAG, DEV_ID, "Dev"),
                new RoleGrant(Responsibility.APPROVE_PROPAGATION, TEST_ID, "Test"));

        assertEquals(List.of(
                new RoleGrant(Responsibility.APPROVE_PROPAGATION, TEST_ID, "Test"),
                new RoleGrant(Responsibility.VIEW_FLAG, DEV_ID, "Dev"),
                new RoleGrant(Responsibility.VIEW_FLAG, STAGE_ID, "Stage")), role.grants());
    }

    @Test
    void grantsAreCopiedAndEffectiveGrantsAreImmutable() {
        Role role = role(dev(Responsibility.MANAGE_FLAG));

        assertThrows(UnsupportedOperationException.class, () -> role.grants().add(dev(Responsibility.VIEW_FLAG)));
        assertThrows(UnsupportedOperationException.class,
                () -> role.effectiveGrants().add(dev(Responsibility.VIEW_FLAG)));
    }

    @Test
    void roleWithoutGrantsHasNoEffectiveGrants() {
        assertEquals(List.of(), role().effectiveGrants());
    }

    @Test
    void rejectsInvalidNameDescriptionAndMissingValues() {
        assertThrows(IllegalArgumentException.class,
                () -> new Role(UUID.randomUUID(), "ab", "Reads", List.of(), NOW, NOW, 1L));
        assertThrows(IllegalArgumentException.class,
                () -> new Role(UUID.randomUUID(), "Auditor", "   ", List.of(), NOW, NOW, 1L));
        assertThrows(NullPointerException.class,
                () -> new Role(null, "Auditor", "Reads", List.of(), NOW, NOW, 1L));
        assertThrows(NullPointerException.class,
                () -> new Role(UUID.randomUUID(), "Auditor", "Reads", null, NOW, NOW, 1L));
        assertThrows(NullPointerException.class, () -> new RoleGrant(null, DEV_ID, "Dev"));
    }
}
