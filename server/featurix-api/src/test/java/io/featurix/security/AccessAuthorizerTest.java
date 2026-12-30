package io.featurix.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import io.featurix.core.access.AccessDecision;
import io.featurix.core.access.AccessProfile;
import io.featurix.core.access.DenialReason;
import io.featurix.core.role.Responsibility;
import io.featurix.core.role.RoleRules;
import io.featurix.user.entity.AccessRow;
import io.featurix.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.oauth2.jwt.Jwt;
import reactor.core.publisher.Flux;

/** Unit tests of the bootstrap check, identity claim reading and profile building (UAC-U-06 to 10). */
class AccessAuthorizerTest {

    private static final UUID DEV = UUID.randomUUID();
    private static final UUID TEST = UUID.randomUUID();
    private static final UUID DEVELOPER = UUID.randomUUID();

    private final UserRepository repository = mock(UserRepository.class);
    private final io.featurix.featureflag.repository.FeatureFlagRepository flagRepository =
            mock(io.featurix.featureflag.repository.FeatureFlagRepository.class);

    private AccessAuthorizer authorizer(String rolesClaim, String identityClaim, String bootstrap) {
        return new AccessAuthorizer(repository, flagRepository, new SecurityProperties("iss", "aud", "tid", null, null, null,
                rolesClaim, identityClaim, bootstrap));
    }

    private AccessAuthorizer defaults() {
        return authorizer(null, "oid", null);
    }

    private static Jwt jwt(Object... pairs) {
        Jwt.Builder builder = Jwt.withTokenValue("t").header("alg", "RS256").issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60)).claim("filler", "x");
        for (int i = 0; i < pairs.length; i += 2) {
            builder.claim((String) pairs[i], pairs[i + 1]);
        }
        return builder.build();
    }

    private static void assertDenied(AccessDecision decision, DenialReason reason) {
        assertFalse(decision.allowed());
        assertEquals(reason, decision.reason());
    }

    @Test
    void bootstrapIsAllowedWithoutAnyQuery() {
        AccessDecision decision = defaults().administration(jwt("roles", List.of("featurix-admin"))).block();

        assertTrue(decision.allowed());
        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Featurix-Admin", "ROLE_featurix-admin", "Admin", "featurix-admin2"})
    void nearMissesAreNotBootstrapAndQueryOnce(String value) {
        when(repository.findAccessRows("u-1")).thenReturn(Flux.empty());

        AccessDecision decision = defaults().administration(jwt("roles", List.of(value), "oid", "u-1")).block();

        assertDenied(decision, DenialReason.NOT_AN_ADMINISTRATOR);
        verify(repository).findAccessRows("u-1");
    }

    @Test
    void aBareStringAndNoClaimAreNotBootstrap() {
        when(repository.findAccessRows("u-1")).thenReturn(Flux.empty());

        assertFalse(defaults().isBootstrap(jwt("roles", "featurix-admin")));
        assertFalse(defaults().isBootstrap(jwt("other", "x")));
        assertDenied(defaults().administration(jwt("roles", "featurix-admin", "oid", "u-1")).block(),
                DenialReason.NOT_AN_ADMINISTRATOR);
    }

    @Test
    void customRolesClaimAndBootstrapValueAreHonoured() {
        AccessAuthorizer custom = authorizer("groups", "oid", "platform-owner");

        assertTrue(custom.isBootstrap(jwt("groups", List.of("platform-owner"))));
        assertFalse(custom.isBootstrap(jwt("roles", List.of("platform-owner"))));
        assertFalse(custom.isBootstrap(jwt("groups", List.of("featurix-admin"))));
        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @ValueSource(strings = {"oid", "preferred_username", "sub"})
    void onlyTheConfiguredIdentityClaimIsRead(String claim) {
        when(repository.findAccessRows(anyString())).thenReturn(Flux.empty());
        Jwt token = jwt("oid", "from-oid", "preferred_username", "from-pu", "sub", "from-sub");

        authorizer(null, claim, null).userRead(token).block();

        String expected = switch (claim) {
            case "oid" -> "from-oid";
            case "preferred_username" -> "from-pu";
            default -> "from-sub";
        };
        verify(repository).findAccessRows(expected);
        verifyNoMoreInteractions(repository);
    }

    @Test
    void anUnusableIdentityClaimIsUnregisteredWithNoQuery() {
        for (Object value : new Object[] {null, 42, List.of("u-1"), "", "   "}) {
            Jwt token = value == null ? jwt("filler2", "x") : jwt("oid", value);

            assertDenied(defaults().userRead(token).block(), DenialReason.USER_NOT_REGISTERED);
        }
        verifyNoInteractions(repository);
    }

    @Test
    void noIdentityClaimWithASubPresentDoesNotFallBackToSub() {
        assertDenied(defaults().flagWriteSomewhere(jwt("sub", "u-1"), Responsibility.MANAGE_FLAG).block(),
                DenialReason.USER_NOT_REGISTERED);
        verifyNoInteractions(repository);
    }

    @Test
    void theIdentityIsPassedUnchanged() {
        when(repository.findAccessRows("U-400")).thenReturn(Flux.empty());

        defaults().userRead(jwt("oid", "U-400")).block();

        verify(repository).findAccessRows("U-400");
    }

    @Test
    void aRegisteredUserWithNoAssignmentIsMissingAGrantNotUnregistered() {
        when(repository.findAccessRows("u-1")).thenReturn(Flux.just(new AccessRow(UUID.randomUUID(), null, null, null)));

        assertDenied(defaults().userRead(jwt("oid", "u-1")).block(), DenialReason.MISSING_GRANT);
    }

    @Test
    void grantsOfTheAssignedEnvironmentDecideFlagWrites() {
        UUID user = UUID.randomUUID();
        when(repository.findAccessRows("u-1")).thenReturn(Flux.just(
                new AccessRow(user, DEVELOPER, DEV, "Manage-Flag"),
                new AccessRow(user, DEVELOPER, DEV, "View-Flag")));
        Jwt token = jwt("oid", "u-1");

        assertTrue(defaults().flagWrite(token, Responsibility.MANAGE_FLAG, DEV).block().allowed());
        assertTrue(defaults().flagWrite(token, Responsibility.EDIT_FLAG, DEV).block().allowed());
        assertDenied(defaults().flagWrite(token, Responsibility.MANAGE_FLAG, TEST).block(),
                DenialReason.MISSING_GRANT);
    }

    @Test
    @org.junit.jupiter.api.DisplayName("WST-U-10 team rows are split from direct rows by their workspace [WST-U-10]")
    void teamRowsAreSplitFromDirectRowsByTheirWorkspace() {
        UUID user = UUID.randomUUID();
        UUID workspace = UUID.randomUUID();
        when(repository.findAccessRows("t-1")).thenReturn(Flux.just(
                new AccessRow(user, null, null, null),
                new AccessRow(user, DEVELOPER, DEV, "Edit-Flag", workspace)));
        Jwt token = jwt("oid", "t-1");

        // direct rights: none; team right: Edit-Flag on Dev through the workspace only
        assertDenied(defaults().flagWrite(token, Responsibility.EDIT_FLAG, DEV).block(), DenialReason.MISSING_GRANT);
        AccessProfile profile = defaults().profile(token).block();
        assertTrue(profile.registered());
        assertTrue(profile.assignments().isEmpty());
        assertEquals(1, profile.teamAssignments().size());
        assertEquals(workspace, profile.teamAssignments().getFirst().workspaceId());
    }

    @Test
    @org.junit.jupiter.api.DisplayName("WST-U-10 row order does not change the split, and a user with only team rows is registered")
    void rowOrderDoesNotChangeTheSplit() {
        UUID user = UUID.randomUUID();
        UUID workspace = UUID.randomUUID();
        when(repository.findAccessRows("t-2")).thenReturn(Flux.just(
                new AccessRow(user, DEVELOPER, DEV, "Edit-Flag", workspace),
                new AccessRow(user, null, null, null)));

        AccessProfile profile = defaults().profile(jwt("oid", "t-2")).block();

        assertTrue(profile.registered());
        assertTrue(profile.assignments().isEmpty());
        assertEquals(1, profile.teamAssignments().size());
    }

    @Test
    void anAssignmentOfAdminMakesAnAdministratorWhateverTheEnvironment() {
        UUID user = UUID.randomUUID();
        when(repository.findAccessRows("u-1")).thenReturn(Flux.just(
                new AccessRow(user, RoleRules.ADMIN_ID, TEST, null)));

        assertTrue(defaults().administration(jwt("oid", "u-1")).block().allowed());
    }

    @Test
    void aRoleHoldingNothingOnItsEnvironmentGrantsNothing() {
        UUID user = UUID.randomUUID();
        when(repository.findAccessRows("u-1")).thenReturn(Flux.just(new AccessRow(user, DEVELOPER, DEV, null)));

        assertDenied(defaults().flagWriteSomewhere(jwt("oid", "u-1"), Responsibility.MANAGE_FLAG).block(),
                DenialReason.MISSING_GRANT);
    }

    @Test
    void aStoredGrantWithAnUnknownResponsibilityFailsClosedWithAnError() {
        UUID user = UUID.randomUUID();
        when(repository.findAccessRows("u-1")).thenReturn(Flux.just(new AccessRow(user, DEVELOPER, DEV, "Bogus")));

        org.junit.jupiter.api.Assertions.assertThrows(AccessCheckFailedException.class,
                () -> defaults().userRead(jwt("oid", "u-1")).block());
    }
}
