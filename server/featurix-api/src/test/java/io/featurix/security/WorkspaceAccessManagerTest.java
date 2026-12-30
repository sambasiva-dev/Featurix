package io.featurix.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.featurix.core.access.DenialReason;
import io.featurix.core.role.RoleRules;
import io.featurix.featureflag.repository.FeatureFlagRepository;
import io.featurix.user.entity.AccessRow;
import io.featurix.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.server.authorization.AuthorizationContext;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Unit tests of the workspace write and edit managers: reasons, bootstrap, team scoping and failing closed. */
class WorkspaceAccessManagerTest {

    private static final UUID P = UUID.randomUUID();
    private static final UUID S = UUID.randomUUID();
    private static final UUID DEV = UUID.randomUUID();
    private static final UUID ROLE = UUID.randomUUID();
    private static final UUID USER = UUID.randomUUID();

    private final UserRepository repository = mock(UserRepository.class);
    private final AccessAuthorizer authorizer = new AccessAuthorizer(repository, mock(FeatureFlagRepository.class),
            new SecurityProperties("iss", "aud", "tid", null, null, null, null, "oid", null));
    private final WorkspaceWriteAccessManager write = new WorkspaceWriteAccessManager(authorizer);
    private final WorkspaceEditAccessManager edit = new WorkspaceEditAccessManager(authorizer);

    private static Mono<Authentication> auth(Object... claims) {
        Jwt.Builder builder = Jwt.withTokenValue("t").header("alg", "RS256").issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60)).claim("filler", "x");
        for (int i = 0; i < claims.length; i += 2) {
            builder.claim((String) claims[i], claims[i + 1]);
        }
        return Mono.just(new JwtAuthenticationToken(builder.build(), List.of()));
    }

    private static MockServerWebExchange exchange() {
        return MockServerWebExchange.from(MockServerHttpRequest.put("/api/v1/workspaces/" + P));
    }

    private static AuthorizationContext context(MockServerWebExchange exchange, String workspace) {
        return new AuthorizationContext(exchange, Map.of(WorkspaceEditAccessManager.WORKSPACE_ID_VARIABLE, workspace));
    }

    private void direct(String identity, String grant) {
        when(repository.findAccessRows(identity)).thenReturn(Flux.just(new AccessRow(USER, ROLE, DEV, grant)));
    }

    private void teamOnly(String identity, UUID workspace, String grant) {
        when(repository.findAccessRows(identity)).thenReturn(Flux.just(new AccessRow(USER, null, null, null),
                new AccessRow(USER, ROLE, DEV, grant, workspace)));
    }

    @Test
    @DisplayName("WST-U-11 bootstrap is granted with no query and no reason set")
    void bootstrap() {
        MockServerWebExchange exchange = exchange();

        assertTrue(write.authorize(auth("roles", List.of("featurix-admin")), context(exchange, P.toString()))
                .block().isGranted());
        assertTrue(edit.authorize(auth("roles", List.of("featurix-admin")), context(exchange, "not-a-uuid"))
                .block().isGranted());

        verifyNoInteractions(repository);
        assertNull(exchange.getAttribute(Denial.ATTRIBUTE));
    }

    @Test
    @DisplayName("WST-U-12 write counts a direct Manage-Workspace and an administrator, never a team grant")
    void writeRule() {
        direct("mgr", "Manage-Workspace");
        when(repository.findAccessRows("adm")).thenReturn(Flux.just(new AccessRow(USER, RoleRules.ADMIN_ID, DEV, null)));
        teamOnly("team", P, "Manage-Workspace");
        MockServerWebExchange refused = exchange();

        assertTrue(write.authorize(auth("oid", "mgr"), context(exchange(), P.toString())).block().isGranted());
        assertTrue(write.authorize(auth("oid", "adm"), context(exchange(), P.toString())).block().isGranted());
        assertFalse(write.authorize(auth("oid", "team"), context(refused, P.toString())).block().isGranted());
        assertEquals(DenialReason.MISSING_GRANT, refused.getAttribute(Denial.ATTRIBUTE));
    }

    @Test
    @DisplayName("WST-U-12 edit adds the workspace's own team and passes the path variable unchanged")
    void editRule() {
        teamOnly("team", P, "Manage-Workspace");

        assertTrue(edit.authorize(auth("oid", "team"), context(exchange(), P.toString())).block().isGranted());
        MockServerWebExchange other = exchange();
        assertFalse(edit.authorize(auth("oid", "team"), context(other, S.toString())).block().isGranted());
        assertEquals(DenialReason.MISSING_GRANT, other.getAttribute(Denial.ATTRIBUTE));
        assertFalse(edit.authorize(auth("oid", "team"), context(exchange(), "not-a-uuid")).block().isGranted());
        direct("mgr", "Manage-Workspace");
        assertTrue(edit.authorize(auth("oid", "mgr"), context(exchange(), "not-a-uuid")).block().isGranted());
    }

    @Test
    @DisplayName("WST-U-12 an unregistered caller and an empty authentication get an explicit denial")
    void explicitDenials() {
        when(repository.findAccessRows("none")).thenReturn(Flux.empty());
        MockServerWebExchange unregistered = exchange();
        MockServerWebExchange empty = exchange();

        assertFalse(write.authorize(auth("oid", "none"), context(unregistered, P.toString())).block().isGranted());
        assertFalse(edit.authorize(Mono.empty(), context(empty, P.toString())).block().isGranted());

        assertEquals(DenialReason.USER_NOT_REGISTERED, unregistered.getAttribute(Denial.ATTRIBUTE));
        assertEquals(DenialReason.USER_NOT_REGISTERED, empty.getAttribute(Denial.ATTRIBUTE));
    }

    @Test
    @DisplayName("WST-U-13 a repository error propagates and never allows; bootstrap still allows")
    void failClosed() {
        when(repository.findAccessRows("down")).thenReturn(Flux.error(new IllegalStateException("db down")));

        Mono<AuthorizationResult> writeResult = write.authorize(auth("oid", "down"), context(exchange(), P.toString()));
        Mono<AuthorizationResult> editResult = edit.authorize(auth("oid", "down"), context(exchange(), P.toString()));

        assertThrows(AccessCheckFailedException.class, writeResult::block);
        assertThrows(AccessCheckFailedException.class, editResult::block);
        assertTrue(edit.authorize(auth("roles", List.of("featurix-admin")), context(exchange(), P.toString()))
                .block().isGranted());
    }
}
