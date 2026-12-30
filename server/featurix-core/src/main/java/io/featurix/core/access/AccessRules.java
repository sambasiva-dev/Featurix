package io.featurix.core.access;

import java.util.Objects;
import java.util.UUID;

import io.featurix.core.role.Responsibility;
import io.featurix.core.role.RoleRules;

/**
 * The pure rules that decide what a caller may do, from the caller's {@link AccessProfile} alone. Everything here is
 * decided by role identifier and grant, never by role name, so renaming a role changes nobody's rights.
 *
 * <p>An administrator is a registered user assigned the {@code Admin} role. {@code Admin} is organization-wide: the
 * assignment still names an environment, but it has no narrowing effect. The bootstrap token is handled before any
 * profile exists and never reaches these rules.
 */
public final class AccessRules {

    private AccessRules() {
    }

    /**
     * Tells whether the caller is a stored administrator, whatever the environment of the assignment.
     *
     * @param profile the caller's profile
     * @return {@code true} when the caller holds the {@code Admin} role anywhere
     */
    public static boolean isAdministrator(AccessProfile profile) {
        Objects.requireNonNull(profile, "profile");
        return profile.registered() && profile.assignments().stream()
                .anyMatch(assigned -> RoleRules.isAdmin(assigned.roleId()));
    }

    /**
     * Tells whether the caller holds a responsibility on one environment, through an assignment on that environment
     * whose role grants it or grants a responsibility that implies it. An administrator is not special here.
     *
     * @param profile the caller's profile
     * @param responsibility the responsibility needed
     * @param environmentId the environment it is needed on
     * @return {@code true} when an assignment on that environment grants it
     */
    public static boolean permits(AccessProfile profile, Responsibility responsibility, UUID environmentId) {
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(environmentId, "environmentId");
        return profile.registered() && profile.assignments().stream()
                .filter(assigned -> assigned.environmentId().equals(environmentId))
                .anyMatch(assigned -> covers(assigned, responsibility));
    }

    /**
     * Tells whether the caller holds a responsibility on at least one assigned environment.
     *
     * @param profile the caller's profile
     * @param responsibility the responsibility needed
     * @return {@code true} when some assignment grants it
     */
    public static boolean permitsOnAnyEnvironment(AccessProfile profile, Responsibility responsibility) {
        Objects.requireNonNull(profile, "profile");
        return profile.registered() && profile.assignments().stream()
                .anyMatch(assigned -> covers(assigned, responsibility));
    }

    /**
     * Tells whether the caller may read the user registry: an administrator, or a holder of {@code Manage-Workspace}
     * on any environment. The test is by grant, so a renamed {@code Manager} role still reads.
     *
     * @param profile the caller's profile
     * @return {@code true} when the caller may read users
     */
    public static boolean mayReadUsers(AccessProfile profile) {
        return isAdministrator(profile) || permitsOnAnyEnvironment(profile, Responsibility.MANAGE_WORKSPACE);
    }

    /**
     * Decides an administration write (roles, users, assignments, environments, workflows): only an administrator.
     *
     * @param profile the caller's profile
     * @return allowed, or denied as {@link DenialReason#NOT_AN_ADMINISTRATOR}
     */
    public static AccessDecision administration(AccessProfile profile) {
        return isAdministrator(profile)
                ? AccessDecision.allow()
                : AccessDecision.deny(DenialReason.NOT_AN_ADMINISTRATOR);
    }

    /**
     * Decides a feature flag write on one environment: an administrator, or a holder of the responsibility there.
     *
     * @param profile the caller's profile
     * @param responsibility {@code Manage-Flag} to create or delete, {@code Edit-Flag} to update
     * @param environmentId the flag's environment
     * @return allowed, or denied as unregistered or as missing the grant
     */
    public static AccessDecision flagWrite(AccessProfile profile, Responsibility responsibility, UUID environmentId) {
        if (isAdministrator(profile) || permits(profile, responsibility, environmentId)) {
            return AccessDecision.allow();
        }
        return AccessDecision.deny(refusalReason(profile));
    }

    /**
     * Decides whether a flag write could be allowed on some environment, without knowing which: used to refuse early
     * a caller who holds the responsibility nowhere, before any flag is read.
     *
     * @param profile the caller's profile
     * @param responsibility the responsibility needed
     * @return allowed, or denied as unregistered or as missing the grant
     */
    public static AccessDecision flagWriteSomewhere(AccessProfile profile, Responsibility responsibility) {
        if (isAdministrator(profile) || permitsOnAnyEnvironment(profile, responsibility)) {
            return AccessDecision.allow();
        }
        return AccessDecision.deny(refusalReason(profile));
    }

    /**
     * Decides a read of the user registry.
     *
     * @param profile the caller's profile
     * @return allowed, or denied as unregistered or as missing the grant
     */
    public static AccessDecision userRead(AccessProfile profile) {
        return mayReadUsers(profile) ? AccessDecision.allow() : AccessDecision.deny(refusalReason(profile));
    }

    private static DenialReason refusalReason(AccessProfile profile) {
        return profile.registered() ? DenialReason.MISSING_GRANT : DenialReason.USER_NOT_REGISTERED;
    }

    private static boolean covers(AccessProfile.AssignedRole assigned, Responsibility needed) {
        return assigned.grants().stream()
                .anyMatch(grant -> grant == needed || grant.implies().contains(needed));
    }
}
