# featurix-persistence — R2DBC entities, repositories, and Liquibase migrations

Path: `server/featurix-persistence`. Depends on no other Featurix module. No business rules.

## Interfaces

| Item | Notes |
| :-- | :-- |
| `EnvironmentEntity` | R2DBC row for `environments`; `version` is `@Version` |
| `EnvironmentRepository` | `ReactiveCrudRepository`; `findAllByOrderByNameAsc()`, `removeById`, `deleteByIdAndVersion` |

## Persistence

| Table | Notes |
| :-- | :-- |
| `environments` | Unique constraint `ux_environments_name` |

Changelog: `db/changelog/db.changelog-master.yaml` includes `001-create-environments.yaml` (changesets
`001-create-environments` and `002-seed-environments`: Dev, Test, Stage, Production), both with rollbacks.

## Flow and decisions

- `save` inserts at version 0 (stored as 1); otherwise it updates with a version check and raises
  `OptimisticLockingFailureException` on mismatch. Rejected: hand-written conditional SQL (more code to maintain).
- `delete(entity)` ignores `@Version`, and `deleteById` takes none: use `deleteByIdAndVersion` for a checked delete.
- Name uniqueness is enforced by the database; `featurix-api` translates the error. Rejected: read before write
  (races).
- `id` has no database default; manual SQL inserts must supply it. Seed ids are fixed UUIDv7 literals. Changeset
  002 was edited in place before release, so databases that ran the earlier version must be recreated.
