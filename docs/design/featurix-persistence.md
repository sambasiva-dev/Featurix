# featurix-persistence — R2DBC entities, repositories, and Liquibase migrations

Path: `server/featurix-persistence`. Depends on no other Featurix module. No business rules.

## Interfaces

| Item | Notes |
| :-- | :-- |
| `EnvironmentEntity` | R2DBC row for `environments`; `version` is `@Version` |
| `EnvironmentRepository` | `ReactiveCrudRepository`; `findAllByOrderByNameAsc()`, `removeById`, `deleteByIdAndVersion`; `lockAllByIdIn` (`FOR KEY SHARE`, for workflow saves) |
| `WorkflowEntity` | R2DBC row for `workflows`; `version` is `@Version` |
| `WorkflowStepRow` | Flat projection: one step joined with its workflow and its environment's current name. The name is joined on read and not stored on the step |
| `WorkflowRepository` | `ReactiveCrudRepository`; `JOINED_SELECT` joins `workflows` and `workflow_steps` only, behind `findAllWithSteps()` and `findWithSteps()`; `findNamesUsingEnvironment()`, `deleteSteps` (`@Modifying`), `removeById`, `deleteByIdAndVersion` |
| `WorkflowStepWriter` | One multi-row `INSERT` for all steps of a workflow, named binds, positions `0..n-1` in sequence order |
| `WorkflowStepForeignKey` | Recognises the one failure an environment delete can hit: SQLSTATE 23503 on `fk_workflow_steps_environment` (`isViolatedBy`) |

## Persistence

| Table | Notes |
| :-- | :-- |
| `environments` | Unique constraint `ux_environments_name` |
| `workflows` | Unique expression index `ux_workflows_name_lower` on `lower(name COLLATE "C")`; CHECK `ck_workflows_name` (5 to 35 characters, name pattern); CHECK `ck_workflows_description` (at least one non-space character); `version` default 1 |
| `workflow_steps` | Primary key `(workflow_id, position)`; unique `(workflow_id, environment_id)`; FK to `workflows` `ON DELETE CASCADE`; FK to `environments` `NO ACTION`; index `ix_workflow_steps_environment`. No CHECK on the sequence count, gap-free positions or a minimum of two steps: the service writes them |

Changelog: `db/changelog/db.changelog-master.yaml` includes `001-create-environments.yaml` (changesets
`001-create-environments` and `002-seed-environments`: Dev, Test, Stage, Production), both with rollbacks. It also includes `002-create-workflows.yaml` (changeset `003-create-workflows`; the rollback drops `workflow_steps`, then `workflows`; checked by reading only, no test).

## Flow and decisions

- `save` inserts at version 0 (stored as 1); otherwise it updates with a version check and raises
  `OptimisticLockingFailureException` on mismatch. Rejected: hand-written conditional SQL (more code to maintain).
- `delete(entity)` ignores `@Version`, and `deleteById` takes none: use `deleteByIdAndVersion` for a checked delete.
- Name uniqueness is enforced by the database; `featurix-api` translates the error. Rejected: read before write
  (races).
- `id` has no database default; manual SQL inserts must supply it. Seed ids are fixed UUIDv7 literals. Changeset
  002 was edited in place before release, so databases that ran the earlier version must be recreated.
- Workflow reads are one joined statement over `workflows` and `workflow_steps`, ordered by `lower(name COLLATE "C")`, then position. Names are not in that statement: the service reads them from `environments` with one more query, so a rename writes no workflow row.
- Workflow steps are deleted by one `@Modifying` query and written by `WorkflowStepWriter` in one multi-row insert with named binds. There is no step entity, because the table has a composite key.
- The database CHECKs mirror `WorkflowRules` as a backstop for any writer; the Java rules stay the source. `WorkflowStepForeignKey` reads the SQLSTATE and constraint name from the driver error, so only that foreign key is recognised.
