package io.featurix.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/** U-06: the roles converter yields authority {@code featurix-admin} only for the exact string. */
class RolesAuthorityConverterTest {

    private static final Set<String> ADMIN = Set.of("featurix-admin");

    private final RolesAuthorityConverter converter = new RolesAuthorityConverter("roles");

    @Test
    void exactValueGivesTheAuthorityFromAnArrayAStringAndASpaceDelimitedString() {
        assertEquals(ADMIN, names(converter.convert(jwt("roles", List.of("featurix-admin")))));
        assertEquals(ADMIN, names(converter.convert(jwt("roles", "featurix-admin"))));
        assertEquals(Set.of("a", "featurix-admin"), names(converter.convert(jwt("roles", "a featurix-admin"))));
    }

    @Test
    void otherValuesNeverMatchAndNeverGetAPrefixOrFoldedCase() {
        assertEquals(Set.of("ROLE_featurix-admin"), names(converter.convert(jwt("roles",
                List.of("ROLE_featurix-admin")))));
        assertEquals(Set.of("Featurix-Admin"), names(converter.convert(jwt("roles", List.of("Featurix-Admin")))));
        assertEquals(Set.of("Admin"), names(converter.convert(jwt("roles", List.of("Admin")))));
        assertEquals(Set.of("reader"), names(converter.convert(jwt("roles", List.of("reader")))));
    }

    @Test
    void emptyMissingAndWrongTypedClaimsGiveNoAuthoritiesAndNoError() {
        assertTrue(converter.convert(jwt("roles", List.<String>of())).isEmpty());
        assertTrue(converter.convert(jwt("other", "x")).isEmpty());
        assertTrue(converter.convert(jwt("roles", 123)).isEmpty());
        assertTrue(converter.convert(jwt("roles", null)).isEmpty());
        assertTrue(converter.convert(jwt("roles", "  ")).isEmpty());
    }

    @Test
    void scopeClaimNeverProducesScopeAuthorities() {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "RS256").claim("scope", "read write")
                .claim("roles", List.of("featurix-admin")).issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60)).build();

        assertEquals(ADMIN, names(converter.convert(jwt)));
    }

    @Test
    void configuredClaimNameIsTheOnlyOneRead() {
        RolesAuthorityConverter groups = new RolesAuthorityConverter("groups");

        assertEquals(ADMIN, names(groups.convert(jwt("groups", List.of("featurix-admin")))));
        assertTrue(groups.convert(jwt("roles", List.of("featurix-admin"))).isEmpty());
    }

    @Test
    void reactiveAuthenticationCarriesTheAuthorities() {
        AbstractAuthenticationToken authentication = RolesAuthorityConverter.authenticationConverter("roles")
                .convert(jwt("roles", List.of("featurix-admin"))).block();

        assertEquals(ADMIN, names(authentication.getAuthorities()));
    }

    private static Set<String> names(Collection<? extends GrantedAuthority> authorities) {
        return authorities.stream().map(GrantedAuthority::getAuthority).collect(Collectors.toSet());
    }

    private static Jwt jwt(String claim, Object value) {
        Jwt.Builder builder = Jwt.withTokenValue("t").header("alg", "RS256").claim("sub", "s")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60));
        builder.claims(claims -> claims.put(claim, value));
        return builder.build();
    }
}
