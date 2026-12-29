# featurix-core — evaluation engine and domain models

Path: `server/featurix-core`. No Spring or Reactor dependency. Compile dependencies: JSpecify, and Jackson 3 (`tools.jackson.core:jackson-databind`), added by feature-flag-api for the feature flag value model (design.md, D2).

| Item | Status |
| :-- | :-- |
| `io.featurix.core.environment.Environment` record (includes `version`) | live |
| `io.featurix.core.exception.FeaturixDomainException` (base class) and `io.featurix.core.exception.PreconditionFailedException(resource)`; the 412 text names only that resource | live |
| `io.featurix.core.environment`: `EnvironmentNotFoundException`, `DuplicateEnvironmentNameException`, `ConcurrentEnvironmentUpdateException` | live |
| `io.featurix.core.environment.EnvironmentInUseException` (carries the names of the blocking workflows) | live |
| `io.featurix.core.workflow.Workflow` and `WorkflowStep` records (`Workflow` refuses values outside `WorkflowRules`), `WorkflowSequenceIssue` | live |
| `io.featurix.core.workflow.WorkflowRules`: name 5 to 35 characters and pattern, description up to 255, sequence two to ten; the only source of these limits | live |
| `io.featurix.core.workflow`: `WorkflowNotFoundException`, `DuplicateWorkflowNameException`, `ConcurrentWorkflowUpdateException`, `InvalidWorkflowSequenceException`. All extend `io.featurix.core.exception.FeaturixDomainException` | live |
| `io.featurix.core.workspace.Workspace` and `DefaultWorkflow` records (`Workspace` refuses a name or description that breaks `WorkspaceRules` and any null required value; the reserved name and Global are decided by the service, not the record) | live |
| `io.featurix.core.workspace.WorkspaceRules`: name 5 to 35 characters and ASCII pattern (`\A` and `\z` anchors), description up to 255 and not blank, NUL refused; `GLOBAL_ID` (fixed UUID, pinned once released), `GLOBAL_NAME` `Global`, `isGlobal(id)`, `isReservedName(name)` (ASCII case-insensitive). Its five limits are copied from `WorkflowRules` on purpose, so the two sets can diverge | live |
| `io.featurix.core.workspace`: `WorkspaceNotFoundException`, `DuplicateWorkspaceNameException`, `ConcurrentWorkspaceUpdateException`, `ReservedWorkspaceNameException`, `GlobalWorkspaceNameLockedException`, `GlobalWorkspaceDeletionException`, `UnknownDefaultWorkflowException`. All extend `FeaturixDomainException` | live |
| `io.featurix.core.workflow.WorkflowInUseException` (carries the names of the workspaces that use the workflow as default) | live |
| `io.featurix.core.workspace.WorkspaceInUseException(workspaceId, flagNames)` (carries the names of the feature flags that block a workspace delete; strings only) | live |
| `io.featurix.core.featureflag.FeatureFlag` record (uppercases the name with `Locale.ROOT`; refuses values outside `FeatureFlagRules`), `FeatureFlagType` (seven types), `FeatureFlagValue` (per-type validation and normalisation of a Jackson `JsonNode`; compact `toJson()`) | live |
| `io.featurix.core.featureflag.FeatureFlagRules`: name 3 to 64 characters and pattern, description up to 255, `MAX_SHARED_WORKSPACES` 50; the only source of these limits | live |
| `io.featurix.core.featureflag.UnixCronExpression`: five fields, hand-written; ranges start at or before end; steps at least 1; day of week 0 to 7 | live |
| `io.featurix.core.featureflag`: `FeatureFlagNotFoundException`, `DuplicateFeatureFlagNameException`, `ConcurrentFeatureFlagUpdateException`, `FeatureFlagSharingException` (codes `SHARED_WITH_OWNER`, `DUPLICATE`, `GLOBAL_NOT_SHAREABLE`), `FeatureFlagNameClashException`, `UnknownFeatureFlagWorkspaceException`, `FeatureFlagValidationException`; `FieldViolation` record. All exceptions extend `FeaturixDomainException` | live |
| `io.featurix.core.role.Responsibility` enum (eight constants in ascending name order, each with `wireName()`; `implies()` is direct and flat: `Manage-Flag` implies `Edit-Flag` and `View-Flag`, `Manage-Workspace` implies `View-Workspace`; `fromName` is exact and case-sensitive and returns an `Optional`) | live |
| `io.featurix.core.role.Role` and `RoleGrant(responsibility, environmentId, environmentName)` records (`Role` refuses a name or description that breaks `RoleRules`, sorts `grants`, and `effectiveGrants()` adds the one-step implied grants without duplicates, ordered by responsibility name ignoring case, environment name, environment id) | live |
| `io.featurix.core.role.RoleRules`: name 3 to 35 characters and pattern `\A[A-Za-z0-9-]+\z`, description up to 255, not blank, NUL refused; `ADMIN_ID` (`fb7de667-1ce0-42a8-9cf3-1f6b48bde174`, fixed once released and repeated in changesets 012, 013, 014), `ADMIN_NAME`, `isAdmin(id)`, `DEFAULT_RESPONSIBILITIES` (the four views). Limits are copied from the workspace rules on purpose | live |
| `io.featurix.core.role` exceptions: `RoleNotFoundException`, `UnknownResponsibilityException`, `DuplicateRoleNameException`, `AdminRoleNameLockedException`, `AdminRoleDeletionException`, `AdminRoleGrantRemovalException`, `ConcurrentRoleUpdateException`. All extend `FeaturixDomainException` | live |
| Evaluation engine | planned |

## Decisions

- **Feature flag value model (feature-flag-api, design.md, D2 Value model and JSONB mapping):** core validates the value once, in `FeatureFlagValue`, and returns the compact JSON that persistence stores. Rejected: typed records per type with parsing in the mapper (validation split across modules); a hand-written JSON parser.
- **Feature flag rules live only in core (feature-flag-api, design.md, D1 Module placement and packages):** `FeatureFlagRules` is the only source of name, description and share limits. Persistence repeats the name and description rules only as database CHECKs, as a backstop.
- **Cron validation (feature-flag-api, design.md, D10 Cron validation):** hand-written `UnixCronExpression`. Rejected: `cron-utils` (a new dependency for this grammar); Spring's `CronExpression` (Spring is forbidden in core, and it takes six fields). Open for confirmation: the `a/n` step form (a start followed by a step, to the field's maximum) is the design's reading of the spec, flagged as S7 in `design.md`.
