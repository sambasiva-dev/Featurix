package io.featurix;

import java.util.Map;

import org.junit.jupiter.api.Tag;

/**
 * Fixtures for authorization tests. Callers are named by what they are: {@link #BOOTSTRAP} is the bootstrap token
 * (role claim {@code featurix-admin}, no stored user), {@link #NOUSER} carries an identity no user has, {@link #BARE}
 * is a registered user with no assignment and {@link #CC} is a client-credentials token with no identity claim.
 * Registered users are created through the API with the default administrator client and exist only while a test runs.
 */
@Tag("integration")
abstract class AbstractAccessIT extends AbstractSecurityIT {

    /** Identity that no test ever registers. */
    protected static final String NOUSER_IDENTITY = "nobody-registered";

    /** Token with the bootstrap role. */
    protected String bootstrap() {
        return tokens.admin();
    }

    /** Token whose identity is not a registered user. */
    protected String nouser() {
        return tokens.withIdentity(TestTokens.IDENTITY_CLAIM, NOUSER_IDENTITY);
    }

    /** Token with no identity claim, as a client-credentials token has. */
    protected String cc() {
        return tokens.noRoles();
    }

    /** Registers a user with no assignment and returns its token. */
    protected String bare(String identity) {
        registerUser(identity);
        return tokens.withIdentity(TestTokens.IDENTITY_CLAIM, identity);
    }

    /** Registers a user, assigns it the protected Admin role on one environment and returns its token. */
    protected String storedAdmin(String identity, String environmentId) {
        String user = registerUser(identity).id();
        String admin = insertAdminRole();
        assign(user, admin, environmentId);
        return tokens.withIdentity(TestTokens.IDENTITY_CLAIM, identity);
    }

    /**
     * Registers a user holding a new role with the given responsibilities granted on one environment, and returns its
     * token.
     *
     * @param identity identity to register
     * @param roleName name of the new role
     * @param environmentId environment of the grants and of the assignment
     * @param responsibilities responsibilities granted to the role on that environment
     * @return the token of the user
     */
    protected String holder(String identity, String roleName, String environmentId, String... responsibilities) {
        Response created = createRole(roleName, "Fixture");
        org.junit.jupiter.api.Assertions.assertEquals(201, created.status(), () -> "role fixture: " + created.body());
        String role = created.id();
        for (String responsibility : responsibilities) {
            Response added = addGrant(role, responsibility, environmentId);
            org.junit.jupiter.api.Assertions.assertEquals(200, added.status(), () -> "grant fixture: " + added.body());
        }
        String user = registerUser(identity).id();
        Response assigned = assign(user, role, environmentId);
        org.junit.jupiter.api.Assertions.assertEquals(200, assigned.status(), () -> "assign fixture: " + assigned.body());
        return tokens.withIdentity(TestTokens.IDENTITY_CLAIM, identity);
    }

    protected Map<String, String> environments() {
        return fourEnvironments();
    }
}
