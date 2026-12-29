# featurix-persistence — R2DBC entities, repositories, and Liquibase migrations

Path: `server/featurix-persistence`. Main sources depend on no other Featurix module; `featurix-core` is a test-scope dependency only (the migration tests compare seeded ids with the core constants). No business rules in code; the database objects below mirror core rules as a backstop.

## Interfaces

| Item | Notes |
| :-- | :-- |
| `EnvironmentEntity` | R2DBC row for `environments`; `version` is `@Version` |
| `EnvironmentRepository` | `ReactiveCrudRepository`; `findAllByOrderByNameAsc()`, `removeById`, `deleteByIdAndVersion`; `lockAllByIdIn` (`FOR KEY SHARE`, for workflow saves) |
| `WorkflowEntity` | R2DBC row for `workflows`; `version` is `@Version` |
| `WorkflowStepRow` | Flat projection: one step joined with its workflow and its environment's current name. The name is joined on read and not stored on the step |
| `WorkflowRepository` | `ReactiveCrudRepository`; `JOINED_SELECT` joins `workflows`, `workflow_steps` and `environments`, behind `findAllWithSteps()` and `findWithSteps()`; `lockById` (`FOR KEY SHARE`, for workspace saves); `findNamesUsingEnvironment()`, `deleteSteps` (`@Modifying`), `removeById`, `deleteByIdAndVersion` |
| `WorkflowStepWriter` | One multi-row `INSERT` for all steps of a workflow, named binds, positions `0..n-1` in sequence order |
| `WorkflowStepForeignKey` | Recognises the one failure an environment delete can hit: SQLSTATE 23503 on `fk_workflow_steps_environment` (`isViolatedBy`) |
| `ForeignKeyViolation` | Shared check (`isViolationOf(failure, constraint)`): SQLSTATE 23503 and the constraint name in the driver message. Lives in `io.featurix.workflow.repository`; the workspace and feature flag recognisers use it too |
| `WorkspaceEntity` | R2DBC row for `workspaces`; `version` is `@Version`; version 0 marks a new row |
| `WorkspaceRow` | Flat projection: one workspace joined with its default workflow's current name |
| `WorkspaceRepository` | `ReactiveCrudRepository`; `JOINED_SELECT` joins `workspaces` and `workflows`, behind `findAllJoined()` (ordered by `lower(name COLLATE "C")`) and `findJoinedById()`; `findNamesUsingWorkflow()`, `findByNameLower` (ignores letter case, uses `ux_workspaces_name_lower`), `lockAllByIdIn` (`FOR NO KEY UPDATE`, ascending id, for feature flag writes), `removeById` and `deleteByIdAndVersion` (row-count deletes) |
| `WorkspaceDefaultWorkflowForeignKey` | Recognises the one failure a workflow delete can hit because a workspace uses it: SQLSTATE 23503 on `fk_workspaces_default_workflow` (`isViolatedBy`) |
| `FeatureFlagEntity` | R2DBC row for `feature_flags`; `version` is `@Version`; `value` is the driver's `io.r2dbc.postgresql.codec.Json` (written with `Json.of(text)`, read with `asString()`). Shares are not in this entity |
| `FeatureFlagRow` | Flat projection: one flag joined with one share (`shared_workspace_id`, `share_position`); empty share columns when the flag has none |
| `VisibleFlag` | One row per (holding flag, target whose view holds the name): `id`, `workspace_id`, `visible_workspace_id` |
| `FeatureFlagRepository` | `ReactiveCrudRepository`; `findVisibleNameHolders` (visible-name query, excludes the flag being written), `findNamesUsingWorkspace` (ordered by `name COLLATE "C"`), `findFlagsUsingWorkspace` (one statement, flat rows), `findFlagRowsById` |
| `FeatureFlagShareWriter` | Replaces one flag's share rows: `DELETE`, then one multi-row `INSERT` with positions `0..n-1` in submitted order, in the caller's transaction |
| `FeatureFlagWorkspaceForeignKey` | Recognises a workspace delete refused by a flag: SQLSTATE 23503 on `fk_feature_flags_workspace` or `fk_feature_flag_shares_workspace` (`isViolatedBy`) |
| `RoleEntity` | R2DBC row for `roles`; `version` is `@Version`; version 0 marks a new row |
| `RoleGrantRow` | Flat projection: one role left-joined with one grant and its environment's current name; grant columns empty when the role holds none |
| `RoleRepository` | `ReactiveCrudRepository`; `JOINED_SELECT` (roles, `role_grants`, `environments`) behind `findAllJoined()` (ordered by `lower(name COLLATE "C")`, id) and `findJoinedById()` (both `Flux<RoleGrantRow>`); `lockById` (`FOR NO KEY UPDATE`); `removeById`, `deleteByIdAndVersion` |
| `RoleGrantWriter`, `RoleGrantInsert` | `DatabaseClient` component: `insertAll` (create, one multi-row insert of `RoleGrantInsert(responsibility, environmentId)`), `insert` (`ON CONFLICT DO NOTHING`) and `delete`, each returning rows affected. No grant entity: composite key. The default-view list comes from core, so persistence holds no rule |
| `EnvironmentRepository.lockAll()` | `SELECT * FROM environments ORDER BY id FOR KEY SHARE`; create-role takes it before inserting default grants |
| `RoleGrantForeignKey` | Recognises a grant insert that lost its environment: SQLSTATE 23503 on `fk_role_grants_environment` (`isViolatedBy`, through `ForeignKeyViolation`); the service maps it to 404 as a backstop to the lock |

## Persistence

| Table | Notes |
| :-- | :-- |
| `environments` | Unique constraint `ux_environments_name` |
| `workflows` | Unique expression index `ux_workflows_name_lower` on `lower(name COLLATE "C")`; CHECK `ck_workflows_name` (5 to 35 characters, name pattern); CHECK `ck_workflows_description` (at least one non-space character); `version` default 1 |
| `workflow_steps` | Primary key `(workflow_id, position)`; unique `(workflow_id, environment_id)`; FK to `workflows` `ON DELETE CASCADE`; FK to `environments` `NO ACTION`; index `ix_workflow_steps_environment`. No CHECK on the sequence count, gap-free positions or a minimum of two steps: the service writes them |
| `workspaces` | Primary key; FK `fk_workspaces_default_workflow` to `workflows` `NO ACTION` (not deferrable), index `ix_workspaces_default_workflow`; unique expression index `ux_workspaces_name_lower` on `lower(name COLLATE "C")`; CHECKs `ck_workspaces_name`, `ck_workspaces_description` and `ck_workspaces_global_name` (`Global` exact for the Global id, `global` reserved in any ASCII case for every other row); `BEFORE UPDATE OR DELETE` trigger `trg_workspaces_guard_global` (SQLSTATE 23001 for a delete of Global or a change of its id); `version` default 1 |
| `feature_flags` | Primary key; FK `fk_feature_flags_workspace` to `workspaces` `NO ACTION`; `UNIQUE (workspace_id, name)` as `ux_feature_flags_workspace_name` (owned duplicates only); CHECKs `ck_feature_flags_name`, `ck_feature_flags_description`, `ck_feature_flags_type` (seven type names) and `ck_feature_flags_value` (`jsonb_typeof` is `object`); `value` is `jsonb`; `version` default 1 |
| `feature_flag_shares` | Primary key `(feature_flag_id, position)`; `UNIQUE (feature_flag_id, workspace_id)` as `ux_feature_flag_shares_flag_workspace`; FK `fk_feature_flag_shares_flag` to `feature_flags` `ON DELETE CASCADE`; FK `fk_feature_flag_shares_workspace` to `workspaces` `NO ACTION`; index `ix_feature_flag_shares_workspace`; CHECKs `ck_feature_flag_shares_position` (zero or more) and `ck_feature_flag_shares_not_global` (Global id refused) |
| `roles` | Primary key `pk_roles`; unique expression index `ux_roles_name_lower` on `lower(name COLLATE "C")`; CHECKs `ck_roles_name` (3 to 35, `^[A-Za-z0-9-]+$`) and `ck_roles_description` (not blank); `BEFORE UPDATE OR DELETE` trigger `trg_roles_guard_admin` (SQLSTATE 23001 for a delete of Admin, a change of its id, or a name other than exactly `Admin`); `version` default 1 |
| `role_grants` | Primary key `pk_role_grants (role_id, responsibility, environment_id)`; `fk_role_grants_role` to `roles` `ON DELETE CASCADE`; `fk_role_grants_environment` to `environments` `ON DELETE CASCADE`; index `ix_role_grants_environment`; CHECK `ck_role_grants_responsibility` (eight names). No trigger, by design: it would block the environment cascade |

Role changelog (role-api): `005-create-roles.yaml`, included last in the master, with changesets `010-create-roles`, `011-create-role-grants`, `012-seed-roles` (`HALT` precondition: the four pinned environment ids present), `013-seed-role-grants` (135 rows, set-based) and `014-guard-admin-role`; rollback in reverse order (trigger first, so Admin can be removed). Seeded role ids are pinned and never regenerated; the Admin id `fb7de667-1ce0-42a8-9cf3-1f6b48bde174` is written in core `RoleRules.ADMIN_ID` and changesets 012, 013 and 014, and `RoleMigrationIT` compares them. The eight responsibility names appear in core and in `ck_role_grants_responsibility`; the same migration test class covers the migration. `RoleDatabaseRulesIT` (in `featurix-api`) pins that SQL can still delete an Admin grant, because no trigger guards `role_grants`.

Changelog: `db/changelog/db.changelog-master.yaml` includes `001-create-environments.yaml` (changesets
`001-create-environments` and `002-seed-environments`: Dev, Test, Stage, Production), both with rollbacks. It also includes `002-create-workflows.yaml` (changeset `003-create-workflows`; the rollback drops `workflow_steps`, then `workflows`; checked by reading only, no test). It also includes `003-create-workspaces.yaml`: changesets `004-create-workspaces` (table, FK, indexes, CHECKs), `005-seed-standard-release-workflow` (two `HALT` preconditions: no workflow named `Standard Release` in any case, and all four seeded environments present), `006-seed-global-workspace` and `007-guard-global-workspace` (function and trigger, created last). All four have rollbacks. It also includes `004-create-feature-flags.yaml`: changesets `008-create-feature-flags` (table, owner foreign key, unique owned-name key, CHECKs) and `009-create-feature-flag-shares` (join table, keys, foreign keys, CHECKs), both with rollbacks; rollback drops 009's table, then 008's, and deletes every flag and share.

## Flow and decisions

- `save` inserts at version 0 (stored as 1); otherwise it updates with a version check and raises
  `OptimisticLockingFailureException` on mismatch. Rejected: hand-written conditional SQL (more code to maintain).
- `delete(entity)` ignores `@Version`, and `deleteById` takes none: use `deleteByIdAndVersion` for a checked delete.
- Name uniqueness is enforced by the database; `featurix-api` translates the error. Rejected: read before write
  (races).
- `id` has no database default; manual SQL inserts must supply it. Seed ids are fixed UUIDv7 literals. Changeset
  002 was edited in place before release, so databases that ran the earlier version must be recreated.
- Workflow reads are one joined statement over `workflows` and `workflow_steps`, ordered by `lower(name COLLATE "C")`, then position. The environment names come from the same statement (joined on `environments`), so a rename of an environment or a workflow writes no workflow row.
- Workflow steps are deleted by one `@Modifying` query and written by `WorkflowStepWriter` in one multi-row insert with named binds. There is no step entity, because the table has a composite key.
- The database CHECKs mirror `WorkflowRules` as a backstop for any writer; the Java rules stay the source. `WorkflowStepForeignKey` reads the SQLSTATE and constraint name from the driver error, so only that foreign key is recognised.
- `workspaces.default_workflow_id` is `NOT NULL` with `ON DELETE NO ACTION`. `RESTRICT` was rejected: PostgreSQL reports a RESTRICT violation as SQLSTATE 23001, which the 23503 recogniser does not match, so a workflow delete in use would fall through to the 500 handler.
- The Global identifier `01a2b0c4-5b00-7001-9c42-2b6e8d14f0a7` is written in four places: core `WorkspaceRules.GLOBAL_ID`, the changeset 004 CHECK, the changeset 006 seed and the changeset 007 trigger. All four must stay equal; it is never regenerated once released.
- Changeset 005 seeds `Standard Release` with id `01a2b0c4-5b00-7fd4-b857-804c0e29542d` and timestamp `2026-12-28T00:00:00Z`. It halts on a conflicting name rather than renaming it. Rollback order is 007, 006, 005, 004; the 005 rollback fails while a workspace still uses Standard Release, by design.
- `TRUNCATE` is the only reset that bypasses the Global trigger. It is used by test fixtures; no production path uses it.
- `ForeignKeyViolation` was extracted from `WorkflowStepForeignKey` so two recognisers share one body. It sits in the workflow package and the workspace package imports it from there; a neutral shared package would remove that cross-feature import.
- **Feature flag lock order (feature-flag-api, design.md, D4 Concurrency: lock sets, version guard, and the races):** a write locks the workspace rows it needs with `lockAllByIdIn` (`FOR NO KEY UPDATE`, ascending id) before any check. Across the database the order is: workspace rows ascending id, then the flag row (guarded by `@Version`), then share rows. No path takes a flag row first. Rejected: `FOR UPDATE` on the flag row first (serialises unrelated writers, and makes the delete's foreign-key check wait on flag rows); an advisory lock keyed by name (does not cover share targets or the delete). Evidence: RACE-01 to RACE-10 in `featurix-api`, and mutations (a) to (c).
- **Owned-name key (feature-flag-api, design.md, D3 Name uniqueness: visible-name rule, F1):** `UNIQUE (workspace_id, name)` refuses owned duplicates. It is a single-row fact a unique key can hold. A shared-in clash is a relation over shares and has no database key (PIT-KEY-01).
- **Share write (feature-flag-api, design.md, D5 Schema):** `FeatureFlagShareWriter` runs `DELETE` and then one multi-row `INSERT`, in the caller's transaction after the flag's `save`. It is two statements, not one: PostgreSQL checks primary and unique keys of the inserted rows against the table as it stood before the statement, so one statement that re-inserts a deleted position or workspace fails. A create with no shares writes no rows.
- **Value storage (feature-flag-api, design.md, D2 Value model and JSONB mapping):** `value` is `jsonb` through the driver's `Json` type. Writers use `Json.of(text)` on core's compact JSON; readers take `asString()`. There is no custom converter, and stored values are not re-validated on read. Rejected: a `String` field with `CAST(:value AS jsonb)` (derived `save` cannot use it, and the update path needs `@Version`); a global `Converter` for `String` (affects every `String` column); a `text` column (the spec requires JSONB).

### Known gaps

- **PIT-KEY-01 (no shared-in database backstop, by design):** `FeatureFlagKeyIT` pins it. A SQL writer that bypasses the service can break visible-name uniqueness. Protection rests on the D4 locks.
- **PIT-JSON-01 (the R2DBC `Json` binding is proved by one gate):** `FeatureFlagValueJsonIT` (PIT-JSON-01 to PIT-JSON-05) passed. A driver change to `Json` handling would be caught there. The recorded fallback is a `String` field with custom insert and update statements, which would be a change of its own.
- **The driver type crosses layers:** the persistence entity holds `io.r2dbc.postgresql.codec.Json`, and `featurix-api`'s `FeatureFlagService` builds it. This meets the layering rules, but it is recorded for review.
- **Lock order relies on sorted locking (RACE-09, mutation (c)):** `lockAllByIdIn` is `ORDER BY id ... FOR NO KEY UPDATE`, and the ascending order depends on the rows being locked in sorted order. `RACE-09` (`writersInOppositeLockOrdersNeverDeadlockOverFiftyIterations`) and mutation (c) are the evidence. They show the behaviour under test, not a guarantee.
