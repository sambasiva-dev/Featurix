package io.featurix.security;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import io.featurix.core.access.AccessDecision;
import io.featurix.core.access.DenialReason;
import io.featurix.core.access.AccessProfile;
import io.featurix.core.access.AccessRules;
import io.featurix.core.role.Responsibility;
import io.featurix.featureflag.repository.FeatureFlagRepository;
import io.featurix.user.entity.AccessRow;
import io.featurix.user.repository.UserRepository;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * Turns a verified token into an access decision. The token's roles claim is checked first: a value equal to the
 * bootstrap role makes the caller an administrator with no lookup. Otherwise the identity claim is read, the stored
 * profile is loaded with one query and the pure rules in core decide. This class holds no rule of its own beyond that
 * order, and {@link #loadProfile(String)} is the only place the query is made, which is where a later cache would go.
 *
 * <p>Nothing here ever logs or returns the identity value.
 */
@Component
public class AccessAuthorizer {

    private final UserRepository userRepository;
    private final FeatureFlagRepository featureFlagRepository;
    private final SecurityProperties properties;

    /**
     * Creates the authorizer.
     *
     * @param userRepository repository whose access lookup is the query that loads a profile
     * @param featureFlagRepository repository read only for the environment of one flag, on updates
     * @param properties security settings naming the claims and the bootstrap value
     */
    public AccessAuthorizer(UserRepository userRepository, FeatureFlagRepository featureFlagRepository,
            SecurityProperties properties) {
        this.userRepository = userRepository;
        this.featureFlagRepository = featureFlagRepository;
        this.properties = properties;
    }

    /**
     * Decides an administration write.
     *
     * @param token verified token
     * @return the decision; never empty
     */
    public Mono<AccessDecision> administration(Jwt token) {
        return decide(token, AccessRules::administration);
    }

    /**
     * Decides a read of the user registry.
     *
     * @param token verified token
     * @return the decision; never empty
     */
    public Mono<AccessDecision> userRead(Jwt token) {
        return decide(token, AccessRules::userRead);
    }

    /**
     * Decides creating or deleting a workspace: an administrator, or a direct holder of {@code Manage-Workspace}.
     *
     * @param token verified token
     * @return the decision; never empty
     */
    public Mono<AccessDecision> workspaceWrite(Jwt token) {
        return decide(token, AccessRules::workspaceWrite);
    }

    /**
     * Decides editing one workspace and every write of its team: {@link #workspaceWrite}, or {@code Manage-Workspace}
     * through that workspace's team. A path id that is not a UUID is treated as unknown, so only direct rights count.
     *
     * @param token verified token
     * @param workspaceId the workspace id from the path, as text; may be {@code null}
     * @return the decision; never empty
     */
    public Mono<AccessDecision> workspaceEdit(Jwt token, String workspaceId) {
        UUID id = null;
        if (workspaceId != null) {
            try {
                id = UUID.fromString(workspaceId);
            } catch (IllegalArgumentException malformed) {
                id = null;
            }
        }
        UUID workspace = id;
        return decide(token, profile -> AccessRules.workspaceEdit(profile, workspace));
    }

    /**
     * Decides a flag write on one known environment.
     *
     * @param token verified token
     * @param responsibility needed responsibility
     * @param environmentId the flag's environment
     * @return the decision; never empty
     */
    public Mono<AccessDecision> flagWrite(Jwt token, Responsibility responsibility, UUID environmentId) {
        return decide(token, profile -> AccessRules.flagWrite(profile, responsibility, environmentId));
    }

    /**
     * Decides whether a flag write could be allowed on some environment.
     *
     * @param token verified token
     * @param responsibility needed responsibility
     * @return the decision; never empty
     */
    public Mono<AccessDecision> flagWriteSomewhere(Jwt token, Responsibility responsibility) {
        return decide(token, profile -> AccessRules.flagWriteSomewhere(profile, responsibility));
    }

    /**
     * Decides an update of one flag, whose environment is read only when the caller could be allowed at all: a
     * bootstrap token and a stored administrator are allowed without reading the flag, a caller who holds no edit
     * capable grant anywhere is refused without reading it, and only then is the flag's own environment read. A flag
     * that does not exist, an identifier that is not a UUID and an environment the caller does not hold all deny.
     *
     * @param token verified token
     * @param flagId the flag identifier from the path, as text
     * @return the decision; never empty
     */
    public Mono<AccessDecision> flagUpdate(Jwt token, String flagId) {
        if (isBootstrap(token)) {
            return Mono.just(AccessDecision.allow());
        }
        return profile(token).flatMap(profile -> {
            AccessDecision early = AccessRules.flagWriteSomewhere(profile, Responsibility.EDIT_FLAG);
            if (!early.allowed() || AccessRules.isAdministrator(profile)) {
                return Mono.just(early);
            }
            UUID id;
            try {
                id = UUID.fromString(flagId);
            } catch (IllegalArgumentException exception) {
                return Mono.just(AccessDecision.deny(DenialReason.MISSING_GRANT));
            }
            return featureFlagRepository.findEnvironmentIdById(id)
                    .map(environmentId -> AccessRules.flagWrite(profile, Responsibility.EDIT_FLAG, environmentId))
                    .defaultIfEmpty(AccessDecision.deny(DenialReason.MISSING_GRANT))
                    .onErrorMap(failure -> !(failure instanceof AccessCheckFailedException),
                            AccessCheckFailedException::new);
        });
    }

    /**
     * Loads the profile of the token's identity without the bootstrap shortcut: an identity claim that is not a
     * non-blank string is unregistered and no query is made.
     *
     * @param token verified token
     * @return the profile; never empty
     */
    public Mono<AccessProfile> profile(Jwt token) {
        Object identity = token.getClaim(properties.identityClaim());
        return identity instanceof String value && !value.isBlank()
                ? loadProfile(value)
                : Mono.just(AccessProfile.UNREGISTERED);
    }

    /**
     * Tells whether the token is a bootstrap administrator: its roles claim is a collection that holds the bootstrap
     * value exactly. The match is case-sensitive and adds no prefix; a bare string is not a collection.
     *
     * @param token verified token
     * @return {@code true} for a bootstrap administrator
     */
    public boolean isBootstrap(Jwt token) {
        Object claim = token.getClaim(properties.rolesClaim());
        return claim instanceof Collection<?> values && values.stream()
                .anyMatch(value -> properties.bootstrapRole().equals(value));
    }

    /**
     * Loads what is stored about one identity, which is the only access query. An identity with no user is
     * unregistered; a user with no assignment is registered and holds nothing.
     *
     * @param identity token claim value, passed through unchanged
     * @return the profile; never empty
     */
    public Mono<AccessProfile> loadProfile(String identity) {
        return userRepository.findAccessRows(identity).collectList().map(AccessAuthorizer::toProfile)
                .onErrorMap(failure -> !(failure instanceof AccessCheckFailedException),
                        AccessCheckFailedException::new);
    }

    private Mono<AccessDecision> decide(Jwt token, java.util.function.Function<AccessProfile, AccessDecision> rule) {
        if (isBootstrap(token)) {
            return Mono.just(AccessDecision.allow());
        }
        return profile(token).map(rule);
    }

    private static AccessProfile toProfile(List<AccessRow> rows) {
        if (rows.isEmpty()) {
            return AccessProfile.UNREGISTERED;
        }
        Map<String, Set<Responsibility>> grants = new LinkedHashMap<>();
        Map<String, AccessRow> heads = new LinkedHashMap<>();
        for (AccessRow row : rows) {
            if (row.roleId() == null || row.environmentId() == null) {
                continue;
            }
            String key = row.workspaceId() + "|" + row.roleId() + "|" + row.environmentId();
            heads.putIfAbsent(key, row);
            Set<Responsibility> held = grants.computeIfAbsent(key, k -> EnumSet.noneOf(Responsibility.class));
            if (row.responsibility() != null) {
                held.add(Responsibility.fromName(row.responsibility()).orElseThrow(
                        () -> new IllegalStateException("Stored grant has an unknown responsibility")));
            }
        }
        List<AccessProfile.AssignedRole> assignments = new ArrayList<>();
        List<AccessProfile.TeamAssignedRole> teamAssignments = new ArrayList<>();
        heads.forEach((key, row) -> {
            if (row.workspaceId() == null) {
                assignments.add(new AccessProfile.AssignedRole(row.roleId(), row.environmentId(), grants.get(key)));
            } else {
                teamAssignments.add(new AccessProfile.TeamAssignedRole(row.workspaceId(), row.roleId(),
                        row.environmentId(), grants.get(key)));
            }
        });
        return new AccessProfile(true, assignments, teamAssignments);
    }
}
