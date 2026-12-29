package io.featurix.security;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtGrantedAuthoritiesConverterAdapter;
import reactor.core.publisher.Mono;

/**
 * Turns the values of the configured roles claim into authorities with the text unchanged: no prefix, no case
 * folding, and no scope authorities. The claim may be an array of strings or one space-delimited string. A missing
 * claim or one of any other type yields no authorities, never an error.
 */
public final class RolesAuthorityConverter implements Converter<Jwt, Collection<GrantedAuthority>> {

    private final String claimName;

    /**
     * Creates the converter.
     *
     * @param claimName name of the roles claim
     */
    public RolesAuthorityConverter(String claimName) {
        this.claimName = claimName;
    }

    /**
     * Wraps a roles converter for the claim in a reactive authentication converter.
     *
     * @param claimName name of the roles claim
     * @return converter from token to authentication
     */
    public static Converter<Jwt, Mono<AbstractAuthenticationToken>> authenticationConverter(String claimName) {
        ReactiveJwtAuthenticationConverter converter = new ReactiveJwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(
                new ReactiveJwtGrantedAuthoritiesConverterAdapter(new RolesAuthorityConverter(claimName)));
        return converter;
    }

    @Override
    public Collection<GrantedAuthority> convert(Jwt jwt) {
        Object claim = jwt.getClaim(claimName);
        Stream<String> values = switch (claim) {
            case String text -> Stream.of(text.trim().split("\\s+"));
            case Collection<?> items -> items.stream().filter(String.class::isInstance).map(String.class::cast);
            case null, default -> Stream.<String>empty();
        };
        Set<GrantedAuthority> authorities = values.filter(value -> !value.isEmpty())
                .<GrantedAuthority>map(SimpleGrantedAuthority::new)
                .collect(Collectors.toUnmodifiableSet());
        return List.copyOf(authorities);
    }
}
