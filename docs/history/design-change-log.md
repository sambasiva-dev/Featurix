# Design change log
| Date | Change | Summary |
| :-- | :-- | :-- |
| 2026-12-26 | environment-api | First live modules (core, persistence, api), `environments` table (UUIDv7 ids) and environment REST API |
| 2026-12-27 | workflow-api | Added `workflows` and `workflow_steps` (FK to environments), `/api/v1/workflows`; environment delete now 409 while in use |
| 2026-12-27 | workflow-api | Revised: workflow reads join steps only, names read in a second query; common exceptions moved to io.featurix.common |
| 2026-12-27 | workflow-api | Review fixes: WorkflowRules limits (2 to 10 steps), name and description CHECKs, batch step insert, delete via WorkflowService, error mapping split |
| 2026-12-27 | workflow-api | Core packages moved under io.featurix.core (environment, workflow); core exceptions now in io.featurix.core.exception, renamed from io.featurix.common |
| 2026-12-27 | workflow-api | Reverted: workflow reads join environments again so each step carries its current name in one statement; the second names read is removed |
| 2026-12-28 | workspace-api | Workspaces are added as a persistence, core and API module set; a guarded Global workspace and seeded Standard Release are stored through migration 003; a workflow used as a workspace default cannot be deleted. |
| 2026-12-28 | feature-flag-api | Adds `feature_flags` and `feature_flag_shares` (JSONB), `/api/v1/features`, a core Jackson dependency; workspace delete refused while a flag uses it |
| 2026-12-29 | role-api | Adds `roles` and `role_grants` (cascade from roles and environments), core role model, `/api/v1/roles` and `/api/v1/responsibilities`; environment delete cascades grants; 256KB codec limit pinned |
| 2026-12-29 | enable-jwt-auth | Adds io.featurix.security JWT filter chain, open actuator health, mock IdP and API service in compose, Dockerfile; every /api/v1 route needs a bearer token; no schema change |
| 2026-12-30 | user-access-control | Adds users and user_role_assignments, feature_flags.environment_id, /api/v1/users, stored-role authorization in io.featurix.security and pure rules in core access |
| 2026-12-30 | workspace-teams | Adds workspace_team_assignments (changeset 018), team routes, workspace write gate managers, FlagUpdateGuardFilter and BufferedJsonBody; removes FlagUpdateAccessManager |
| 2026-12-30 | workspace-teams (correction) | Removes WorkspaceEditAccessManager, AccessRules.workspaceEdit and AccessAuthorizer.workspaceEdit; every workspace write and team write uses WorkspaceWriteAccessManager (AccessRules.workspaceWrite); no WORKSPACE/edit matchers in SecurityConfiguration |
