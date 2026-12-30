package io.featurix.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import reactor.core.publisher.Mono;

/** Reads the verified token out of an authentication, for the access managers and the create filter. */
final class JwtAccess {

    private JwtAccess() {
    }

    /**
     * Returns the verified token of an authentication.
     *
     * @param authentication the authentication of the request
     * @return the token, or empty when the authentication is not a verified bearer token
     */
    static Mono<Jwt> tokenOf(Mono<Authentication> authentication) {
        return authentication.flatMap(auth -> auth instanceof JwtAuthenticationToken token
                ? Mono.just(token.getToken())
                : Mono.empty());
    }
}
