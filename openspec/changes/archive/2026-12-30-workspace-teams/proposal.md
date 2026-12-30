## Why

Workspace create, edit and delete are open to any valid token, and rights on a workspace's feature flags can only be given to a user organization-wide. The owner wants a workspace to carry its own team, so users get role-based permissions on that workspace's flags, and wants workspace changes limited to administrators and managers (`interview.md` Round 1 Q1, Round 2 Q1 to Q4, confirmed in the Playback). This is stage 2 of 2 and builds on the archived `user-access-control`.

## What Changes

- **New: one team per workspace.** Each workspace has exactly one team: no name, no description, no id of its own, created and deleted with the workspace. It is reached through routes under the workspace; the workspace body and `ETag` do not change (Round 1 Q1; Round 2 Q1, Q6).
- **New: team assignments.** An assignment is (user, role, environment) held through one workspace. Only registered users; add and remove are idempotent; an unknown workspace, user, role or environment gives 404; one user may hold several roles and sit in several workspaces' teams. `Admin` cannot be assigned through a team: administrator stays a direct, organization-wide status (Round 2 Q2).
- **Cleanup.** Deleting a user, role, environment or workspace removes the matching team assignments. Deleting a workspace never gets a 409 for its team; the existing refusal for feature flags stays (Round 2 Q2, Q4).
- **Modified: flag writes also accept team grants.** A flag create (`Manage-Flag`) or update (`Edit-Flag`) in workspace W is allowed on a grant held directly (organization-wide, stage 1) or through W's team; rights are the union. Only the flag's owning workspace decides, so a flag shared into another workspace is not decided by that workspace's team. Reads and the environment, workflow, role and user rules do not change (Round 2 Q3).
  - **Owner moves are closed (Round 3 Q8).** A flag update that changes `workspaceId` also needs `Edit-Flag` or `Manage-Flag` on the flag's environment in the target workspace (direct, or through the target workspace's team), else 403, decided before validation and lookup. A caller holding the right directly is unaffected, as is an update that keeps the owner.
- **BREAKING: workspace writes are gated.** Create, edit and delete of a workspace need an administrator, or `Manage-Workspace` on at least one environment held directly (by grant, not role name, stage 1 Q24). A `Manage-Workspace` held only through W's team allows editing W, not create and not delete. Everyone else gets 403 `application/problem+json`, checked before validation or lookup (order 401, 403, then 400/404/409/412), so a non-permitted caller also gets 403 for an unknown workspace. Reads stay open to any valid token. Callers that write workspaces today with an unprivileged token will get 403 (Round 2 Q4).
- **Team assignment access.** Writes need an administrator, or `Manage-Workspace` for that workspace (direct, or through its team). Reads need an administrator or `Manage-Workspace` on at least one environment (the user-read rule), because they expose user identities; others get 403 (Round 2 Q5).
- **Assignment changes apply to the next request,** as in stage 1.
- **Out of scope:** team names or descriptions, several teams per workspace, caching and audit of assignment changes (stage 1 Q17), `Approve-Propagation`, a dashboard, changing the eight responsibilities.

## Capabilities

### New Capabilities
- `workspace-teams`: the single unnamed team of each workspace and its (user, role, environment) assignments: add, remove and list, idempotency, the registered-user and no-`Admin` rules, cleanup when a user, role, environment or workspace is deleted, the team's effective rights, and who may write or read them.

### Modified Capabilities
- `workspaces`: the requirement "Workspace API requires a valid token" changes (create, edit and delete need an administrator or `Manage-Workspace`, with the team-only edit exception; reads need a valid token); "Delete a workspace" gains the removal of the team and a check-order position for the 403.
- `api-authentication`: "Any valid token may read; writes need a stored grant", renamed "...every write needs a stored grant" (workspace writes are no longer open; its scenario "Workspace writes still need only a valid token" would be false, so the requirement is renamed and rewritten), "Feature flag writes need a stored grant" (team grants count), "Checks run in a fixed order" (the workspace 403), and "Unregistered and unassigned callers are view-only" (workspace writes are now refused to them).
- `feature-flags`: the requirement "Feature Flag API requires a valid token and writes need a stored grant" accepts a grant held through the owning workspace's team; a new requirement "Moving a feature flag to another workspace needs a write right there" closes owner moves (Round 3 Q8).
- `users`: "Assignments never refer to a missing role or environment" extends to team assignments, and "Delete a user" removes the user's team assignments.
- `roles`: the requirement "Role API requires a valid token and role writes require an administrator" (renamed "...role writes require an administrator, and stored roles decide other writes") says stored roles "SHALL NOT restrict workspace writes"; that becomes untrue, so it changes to say stored roles (`Manage-Workspace`) decide workspace writes, and the scenario "Roles do not restrict other APIs" (a `Developer`-only user creates a workspace and gets 201) now gets 403. Added at the orchestrator's decision after the specs phase found the conflict.

## Impact

- **Code (expected, to be confirmed in design):** `featurix-core` (the team-assignment rules and the combined direct-plus-team effective-rights rule beside `io.featurix.core.access`); `featurix-persistence` (a new table for team assignments with a Liquibase migration, foreign keys to workspace, user, role and environment with cascade, and a query for the team rows); `featurix-api` (workspace write rules in the security chain, the flag update and create guards, team routes under `/api/v1/workspaces/{workspaceId}`).
- **Contract (BREAKING):** `POST`, `PUT` and `DELETE` on `/api/v1/workspaces/**` gain 403; new routes for team assignments; flag writes gain a new way to be allowed (no new error). `docs/api/featurix.openapi.yaml` needs the routes and 403 responses. Existing workspace suites (integration, contract, e2e) send tokens with no grants on workspace writes and must be updated.
- **Spec text outside the deltas:** the Purpose line of `openspec/specs/roles/spec.md` ends "(workspace writes excluded)", which becomes untrue. Per the specs instruction, a Purpose change is made directly in the main spec, not in a delta; it needs a direct edit at archive. `environments` is left unchanged (its "Delete refusal keeps role grants and user assignments" scenario does not name team assignments; the case is covered in `workspace-teams`).
- **Flag update guard:** because the owner-move rule depends on the body's `workspaceId`, a flag update by a caller who holds the right only through teams can no longer be decided from the route alone; the update needs a body-dependent check before binding, as flag create has today (to be designed).
- **Authorization lookup:** flag writes and workspace writes need the caller's team rows for the owning workspace in addition to direct rows; the flag create guard and flag update manager must learn the flag's workspace. Per-request cost is not measured; caching stays deferred.
- **Data:** new tables only; existing workspaces start with an empty team; no existing row changes and no data migration is needed.
- **Configuration:** none new; the identity claim and bootstrap role from stage 1 are reused. The real identity provider and claim shape are still unconfirmed (`openspec/config.yaml`).
- **Risk triggers hit:** auth/RBAC/security; persistence schema and migrations; public REST contract (BREAKING). Not hit: evaluation or rollout math, audit-trail integrity (no assignment audit is added), ETag behavior beyond the existing pattern, production secrets, PII (the identity is not PII, stage 1 Q26).

### Open questions (owner: Sambasiva Reddy)

1. **Expected team size** (users per workspace team) and number of workspaces: not given. Deferrable; the team read is unpaged, as the user list is.
2. **Carried over from stage 1, unchanged:** the real identity provider and claim shape, and transport security.

## Artifact Plan

| Artifact | Decision | Reason |
| :-- | :-- | :-- |
| e2e-test | Include | Auth/RBAC and breaking public REST contract: workspace writes now give 403 to unprivileged tokens, and team grants change flag write outcomes; 200, 201, 204, 403 and 401 outcomes must be checked against the running API. |
| performance-test | Include | Flag and workspace writes now need an extra team-row lookup on the request path, persistence-backed with caching deferred, so latency needs a baseline. |
| business-specification | Include | Teams and workspace gating move from planned to delivered in the product ledger, and the team is a new business concept. |
| system-architecture | Include | New persistence table and migration, new authorization rules and routes; the architecture ledger must show them. |

**Review Depth:** escalated
