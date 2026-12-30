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
        return flagWrite(profile, responsibility, environmentId, null);
    }

    /**
     * Decides a feature flag write on one environment of one workspace: an administrator, a direct holder of the
     * responsibility there, or, when a workspace is given, a holder through that workspace's team. A {@code null}
     * workspace means direct rights only, so an unusable workspace can deny a team caller but never a direct one.
     *
     * @param profile the caller's profile
     * @param responsibility {@code Manage-Flag} to create or delete, {@code Edit-Flag} to update
     * @param environmentId the flag's environment
     * @param workspaceId the flag's owning workspace, or {@code null} for direct rights only
     * @return allowed, or denied as unregistered or as missing the grant
     */
    public static AccessDecision flagWrite(AccessProfile profile, Responsibility responsibility, UUID environmentId,
            UUID workspaceId) {
        if (isAdministrator(profile) || permits(profile, responsibility, environmentId)
                || (workspaceId != null && permitsThroughTeam(profile, responsibility, environmentId, workspaceId))) {
            return AccessDecision.allow();
        }
        return AccessDecision.deny(refusalReason(profile));
    }

    /**
     * Decides a flag update that may move the flag to another workspace. An administrator or a direct holder on the
     * flag's environment may update and move freely. Anyone else needs the right through the owning workspace's team,
     * and, when the target differs from the owner, through the target workspace's team too. A missing target denies.
     *
     * @param profile the caller's profile
     * @param responsibility {@code Edit-Flag}
     * @param environmentId the flag's stored environment
     * @param ownerId the flag's stored owning workspace
     * @param targetId the workspace named by the request, or {@code null} when unusable
     * @return allowed, or denied as unregistered or as missing the grant
     */
    public static AccessDecision flagUpdateTarget(AccessProfile profile, Responsibility responsibility,
            UUID environmentId, UUID ownerId, UUID targetId) {
        Objects.requireNonNull(ownerId, "ownerId");
        if (isAdministrator(profile) || permits(profile, responsibility, environmentId)) {
            return AccessDecision.allow();
        }
        boolean throughOwner = permitsThroughTeam(profile, responsibility, environmentId, ownerId);
        boolean throughTarget = targetId != null
                && (targetId.equals(ownerId) || permitsThroughTeam(profile, responsibility, environmentId, targetId));
        return throughOwner && throughTarget
                ? AccessDecision.allow()
                : AccessDecision.deny(refusalReason(profile));
    }

    /**
     * Tells whether the caller holds a responsibility on one environment through the team of one workspace.
     *
     * @param profile the caller's profile
     * @param responsibility the responsibility needed
     * @param environmentId the environment it is needed on
     * @param workspaceId the workspace whose team must hold it
     * @return {@code true} when a team assignment of that workspace on that environment grants it
     */
    public static boolean permitsThroughTeam(AccessProfile profile, Responsibility responsibility,
            UUID environmentId, UUID workspaceId) {
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(environmentId, "environmentId");
        Objects.requireNonNull(workspaceId, "workspaceId");
        return profile.registered() && profile.teamAssignments().stream()
                .filter(team -> team.workspaceId().equals(workspaceId) && team.environmentId().equals(environmentId))
                .anyMatch(team -> covers(team.grants(), responsibility));
    }

    /**
     * Decides creating or deleting a workspace: an administrator, or a direct holder of {@code Manage-Workspace} on
     * any environment. A team grant does not count here.
     *
     * @param profile the caller's profile
     * @return allowed, or denied as unregistered or as missing the grant
     */
    public static AccessDecision workspaceWrite(AccessProfile profile) {
        return mayReadUsers(profile) ? AccessDecision.allow() : AccessDecision.deny(refusalReason(profile));
    }

    /**
     * Decides editing one workspace and every write of its team: {@link #workspaceWrite}, or {@code Manage-Workspace}
     * through any team row of that workspace, on any environment. A {@code null} workspace (a malformed id) means
     * direct rights only.
     *
     * @param profile the caller's profile
     * @param workspaceId the workspace, or {@code null} when the path id is unusable
     * @return allowed, or denied as unregistered or as missing the grant
     */
    public static AccessDecision workspaceEdit(AccessProfile profile, UUID workspaceId) {
        if (workspaceWrite(profile).allowed()) {
            return AccessDecision.allow();
        }
        boolean throughTeam = workspaceId != null && profile.registered() && profile.teamAssignments().stream()
                .filter(team -> team.workspaceId().equals(workspaceId))
                .anyMatch(team -> covers(team.grants(), Responsibility.MANAGE_WORKSPACE));
        return throughTeam ? AccessDecision.allow() : AccessDecision.deny(refusalReason(profile));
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
        boolean throughTeam = profile.registered() && profile.teamAssignments().stream()
                .anyMatch(team -> covers(team.grants(), responsibility));
        if (isAdministrator(profile) || permitsOnAnyEnvironment(profile, responsibility) || throughTeam) {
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
        return covers(assigned.grants(), needed);
    }

    private static boolean covers(java.util.Set<Responsibility> grants, Responsibility needed) {
        return grants.stream().anyMatch(grant -> grant == needed || grant.implies().contains(needed));
    }
}
