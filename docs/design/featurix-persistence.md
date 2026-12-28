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
| `ForeignKeyViolation` | Shared check (`isViolationOf(failure, constraint)`): SQLSTATE 23503 and the constraint name in the driver message. Lives in `io.featurix.workflow.repository`; the workspace recogniser uses it too |
| `WorkspaceEntity` | R2DBC row for `workspaces`; `version` is `@Version`; version 0 marks a new row |
| `WorkspaceRow` | Flat projection: one workspace joined with its default workflow's current name |
| `WorkspaceRepository` | `ReactiveCrudRepository`; `JOINED_SELECT` joins `workspaces` and `workflows`, behind `findAllJoined()` (ordered by `lower(name COLLATE "C")`) and `findJoinedById()`; `findNamesUsingWorkflow()`, `removeById` and `deleteByIdAndVersion` (row-count deletes) |
| `WorkspaceDefaultWorkflowForeignKey` | Recognises the one failure a workflow delete can hit because a workspace uses it: SQLSTATE 23503 on `fk_workspaces_default_workflow` (`isViolatedBy`) |

## Persistence

| Table | Notes |
| :-- | :-- |
| `environments` | Unique constraint `ux_environments_name` |
| `workflows` | Unique expression index `ux_workflows_name_lower` on `lower(name COLLATE "C")`; CHECK `ck_workflows_name` (5 to 35 characters, name pattern); CHECK `ck_workflows_description` (at least one non-space character); `version` default 1 |
| `workflow_steps` | Primary key `(workflow_id, position)`; unique `(workflow_id, environment_id)`; FK to `workflows` `ON DELETE CASCADE`; FK to `environments` `NO ACTION`; index `ix_workflow_steps_environment`. No CHECK on the sequence count, gap-free positions or a minimum of two steps: the service writes them |
| `workspaces` | Primary key; FK `fk_workspaces_default_workflow` to `workflows` `NO ACTION` (not deferrable), index `ix_workspaces_default_workflow`; unique expression index `ux_workspaces_name_lower` on `lower(name COLLATE "C")`; CHECKs `ck_workspaces_name`, `ck_workspaces_description` and `ck_workspaces_global_name` (`Global` exact for the Global id, `global` reserved in any ASCII case for every other row); `BEFORE UPDATE OR DELETE` trigger `trg_workspaces_guard_global` (SQLSTATE 23001 for a delete of Global or a change of its id); `version` default 1 |

Changelog: `db/changelog/db.changelog-master.yaml` includes `001-create-environments.yaml` (changesets
`001-create-environments` and `002-seed-environments`: Dev, Test, Stage, Production), both with rollbacks. It also includes `002-create-workflows.yaml` (changeset `003-create-workflows`; the rollback drops `workflow_steps`, then `workflows`; checked by reading only, no test). It also includes `003-create-workspaces.yaml`: changesets `004-create-workspaces` (table, FK, indexes, CHECKs), `005-seed-standard-release-workflow` (two `HALT` preconditions: no workflow named `Standard Release` in any case, and all four seeded environments present), `006-seed-global-workspace` and `007-guard-global-workspace` (function and trigger, created last). All four have rollbacks.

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
