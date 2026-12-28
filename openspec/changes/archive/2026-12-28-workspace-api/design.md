# Design

## Context

See `proposal.md` for motivation and `specs/workspaces/spec.md`, `specs/workflows/spec.md` for behaviour. The proposal's
Artifact Plan fixes Review Depth at `escalated`; the risks this design finds (schema migration with seeded data, a new
cross-resource delete race, ETag concurrency) are all ones the plan already anticipated, so no plan amendment is needed.

What exists today (`server/`, read from the code, not assumed):

- Features `environment` and `workflow` across `featurix-core`, `featurix-persistence` and `featurix-api`.
- Liquibase: file `001-create-environments.yaml` (changesets `001-create-environments`, `002-seed-environments` with four
  fixed UUIDs) and `002-create-workflows.yaml` (changeset `003-create-workflows`). File and changeset numbers differ on
  purpose. The master file includes both files in order.
- `WorkflowService` writes a workflow and its steps in one `TransactionalOperator` transaction, locks the referenced
  environments with `EnvironmentRepository.lockAllByIdIn` (`... ORDER BY id FOR KEY SHARE`), retries an update without
  `If-Match` up to 10 times on `OptimisticLockingFailureException` (each attempt its own transaction), and treats a
  zero-row delete as 404 or 412 through `missingOrStale`.
- `EnvironmentService.delete` issues one `DELETE`; a foreign-key violation recognised by
  `WorkflowStepForeignKey.isViolatedBy` (SQLSTATE 23503 plus the constraint name in the driver message) is turned into
  `EnvironmentInUseException` using `WorkflowService.namesUsingEnvironment`. An empty name list means the user went away
  in between: the delete is repeated up to 10 times, then `ConcurrentEnvironmentUpdateException` (409).
- `workflows` has a unique index `ux_workflows_name_lower` on `lower(name COLLATE "C")`, CHECKs `ck_workflows_name` and
  `ck_workflows_description`, and `WorkflowRules` in core is the single source of the limits.
- `ApiExceptionHandler` is a dispatcher; field rules live in `FieldErrors` and `InputErrors`; `ProblemFactory` takes a
  resource label. Test fixtures (`AbstractApiIT.clearAll`, `EnvironmentRepositoryIT`) currently delete every row of every
  table, including the seeded environments.

I could not run `openspec instructions design --change workspace-api --json` (no shell was available to this
subagent); I followed `openspec/schemas/sdlc-workflow/schema.yaml` (artifact `design`) and its `templates/design.md`
directly.

## Goals / Non-Goals

**Goals:**

- A workspace can never point at a missing workflow, whatever the interleaving of workspace saves and workflow deletes
  (including writers other than the API), and no interleaving yields a 5xx.
- The Global workspace cannot be renamed, deleted, duplicated or imitated from any writer, not only through the API.
- Mirror the workflow feature's layering, transaction, retry, error and ETag conventions, so a reader of one feature can
  read the other.

**Non-Goals:**

- No feature toggles, no dashboard, no auth, no paging.
- No generic CRUD base class, no repository or service interface with one implementation, no shared "named resource"
  rules abstraction.
- No change to workflow create, read or update behaviour, nor to environment behaviour (the seeded environments become
  in use through the existing foreign key and guard).

## Decisions

### Decision: Package and module placement
- **Choice:** one new feature package `workspace` in each module, matching the existing feature-by-package layout.
  - `featurix-core`, `io.featurix.core.workspace`: records `Workspace` and `DefaultWorkflow(UUID id, String name)`;
    `WorkspaceRules` (name 5 to 35, name pattern, description at most 255, `GLOBAL_ID`, `GLOBAL_NAME`,
    `isGlobal(UUID)`, `isReservedName(String)`); exceptions `WorkspaceNotFoundException`,
    `DuplicateWorkspaceNameException`, `ConcurrentWorkspaceUpdateException`, `ReservedWorkspaceNameException`,
    `GlobalWorkspaceNameLockedException`, `GlobalWorkspaceDeletionException`, `UnknownDefaultWorkflowException`, all
    extending `FeaturixDomainException`. `io.featurix.core.workflow` gains `WorkflowInUseException(UUID, List<String>
    workspaceNames)`, beside `EnvironmentInUseException` in `core.environment`.
  - `featurix-persistence`: `io.featurix.workspace.entity` (`WorkspaceEntity`, `WorkspaceRow` joined projection),
    `io.featurix.workspace.repository` (`WorkspaceRepository`, `WorkspaceDefaultWorkflowForeignKey`). Changed:
    `WorkflowRepository` gains `lockById`.
  - `featurix-api`: `io.featurix.workspace` (`WorkspaceController`, `WorkspaceMapper` MapStruct),
    `io.featurix.workspace.service.WorkspaceService`, `io.featurix.workspace.model` (`WorkspaceRequest`,
    `WorkspaceResponse`, `DefaultWorkflowResponse`). Changed: `WorkflowService.delete`, `ApiExceptionHandler`,
    `ProblemFactory`, `FieldErrors`, `InputErrors`.
- **Rationale:** `standards.md` requires packages organised by business feature, core free of Spring and persistence, and
  persistence free of business rules. The Global and reserved-name predicates are business rules, so they sit in
  `WorkspaceRules` (core) and the SQL only stores them (see the schema decision). Services stay concrete classes, as for
  workflows.
- **Alternatives considered:**
  - Put workspace code in the `workflow` packages (couples two features that only share one reference).
  - A `WorkspaceStore` interface or a base `NamedResourceRules` class shared with `WorkflowRules` (a second
    implementation does not exist; identical values today are a coincidence, not one rule, so a shared class would make a
    workflow rule change silently change workspaces).
  - `WorkspaceRules` reading `WorkflowRules` constants (same hidden coupling). Chosen instead: copy the five constants,
    with Javadoc saying they are deliberately independent; the CHECK constraints repeat them per table anyway.

### Decision: Table `workspaces` and the foreign key to `workflows`
- **Choice:** columns `id uuid PK`, `name varchar(35) NOT NULL`, `description varchar(255) NOT NULL`,
  `default_workflow_id uuid NOT NULL`, `version bigint NOT NULL DEFAULT 1`, `created_at`, `updated_at timestamptz
  NOT NULL`. Foreign key `fk_workspaces_default_workflow` to `workflows(id)` with `ON DELETE NO ACTION` (not
  deferrable), index `ix_workspaces_default_workflow` on `default_workflow_id`, unique index `ux_workspaces_name_lower` on
  `lower(name COLLATE "C")`, CHECKs `ck_workspaces_name` and `ck_workspaces_description` identical in form to the
  workflow ones, and `ck_workspaces_global_name` (next decision).
- **Rationale:** `NOT NULL` plus a foreign key makes a dangling or missing default impossible from any writer. The index
  serves the in-use lookup and the FK check on a workflow delete. Lower-casing under `C` is exact because names are
  ASCII. I chose `NO ACTION` rather than `ON DELETE RESTRICT` because PostgreSQL reports a RESTRICT violation as SQLSTATE
  23001 (`restrict_violation`) but a NO ACTION violation as 23503, the code the existing recogniser and the archived
  `workflow-api` design rely on. For a non-deferrable constraint in READ COMMITTED both refuse the delete in the same
  statement, so nothing is lost.
- **Alternatives considered:** `ON DELETE RESTRICT` (different SQLSTATE, a second recogniser shape); `ON DELETE SET NULL`
  or a default-workflow fallback (violates "required", hides data loss); a nullable column with an application check
  (races); `ON DELETE CASCADE` (a workflow delete would silently delete workspaces).

### Decision: Global is a fixed UUID, guarded in the database
- **Choice:** no `is_global` column. The Global workspace has a fixed identifier, `GLOBAL_ID =
  01a2b0c4-5b00-7001-9c42-2b6e8d14f0a7` (pinned value, UUIDv7 form like the seeded environments; pinned forever once
  released), and `GLOBAL_NAME = "Global"`. The database enforces it with two objects:
  1. CHECK `ck_workspaces_global_name`: `CASE WHEN id = '<GLOBAL_ID>'::uuid THEN name COLLATE "C" = 'Global' ELSE
     lower(name COLLATE "C") <> 'global' END`. This makes the name `Global` exact for the Global row and reserved,
     ignoring case, for every other row, on insert and on update, by any writer.
  2. Trigger `trg_workspaces_guard_global` (`BEFORE UPDATE OR DELETE`, `FOR EACH ROW`) calling function
     `guard_global_workspace()`, which raises SQLSTATE 23001 when `OLD.id = GLOBAL_ID` and the operation is a delete or
     changes `id`. A CHECK cannot block a delete, hence the trigger.
  The API never relies on these for its answers: `WorkspaceService` decides first (see precedence), so a violation of
  either object means a non-API writer or a bug, and is deliberately not mapped (it reaches the 500 handler, which logs it
  with the request id).
- **Rationale:** the id is already a constant the code needs (`isGlobal(id)` needs no read, and the delete path can go
  straight to the right answer), seeds in this repository already use fixed ids, and the future feature-toggle foreign
  key to workspaces is unaffected. Two small SQL objects cover rename, imitation, delete and id change without a second
  column that would itself need protecting.
- **Alternatives considered:**
  - `is_global boolean` with a partial unique index (exactly one) plus a trigger making the flag immutable: one more
    column, mapping and invariant, and the code still needs the id or a read to know which row is Global.
  - Trigger only, no CHECK (the name reservation for other rows would need a second, larger trigger; the CHECK is
    declarative and visible in the schema).
  - A PostgreSQL `RULE ... DO INSTEAD NOTHING` for delete (silently ignores, so a caller sees "0 rows" and may report 404
    or 412 wrongly).
  - Application-only protection (a bug or a SQL client could rename or delete Global, and the spec says "can never").
- **Consequences:** the literal id appears in three places (core constant, changelog seed and CHECK, test support). A
  persistence IT asserts the seeded row's id equals `WorkspaceRules.GLOBAL_ID`. `TRUNCATE` is not a row delete, so it
  bypasses the trigger; that is an administrator action and is how test fixtures reset (see Risks). Unlike a
  `DELETE FROM workspaces`, Spring Data `deleteAll()` now fails, which is the guard working.
- **Reservation check in Java:** `isReservedName` is `"global".equalsIgnoreCase(name)` and runs only after the name has
  passed the ASCII-only pattern (the precedence puts the invalid body first), so Unicode case-folding quirks such as the
  Kelvin sign cannot reach it, and it agrees with `lower(name COLLATE "C")` in the database.

### Decision: Changelog `003-create-workspaces.yaml` with four changesets
- **Choice:** one new file, listed last in `db.changelog-master.yaml`, with changesets numbered on from the last one
  (`003-create-workflows`), so the file number (003) and the first changeset number (004) differ, as the comment in
  file 002 already records. Each is its own transaction:

  | Changeset | Does | Rollback |
  | :-- | :-- | :-- |
  | `004-create-workspaces` | table, FK, indexes, CHECKs | `dropTable workspaces` |
  | `005-seed-standard-release-workflow` | precondition (below), insert workflow `Standard Release` (fixed UUID, version 1, fixed timestamp, non-blank description) and four `workflow_steps` rows, positions 0 to 3, environment ids `01a2afa5-ac00-7000-9573-f3341b7b3b4e` (Dev), `...7001-a92d-4138eb8e064e` (Test), `...7002-b05d-01cc00614e28` (Stage), `...7003-84c3-8b15867ab5b4` (Production) | delete the workflow by fixed id (steps go by cascade) |
  | `006-seed-global-workspace` | insert Global (`GLOBAL_ID`, name `Global`, non-blank description, default workflow the seeded one, version 1, same fixed timestamp) | delete by fixed id |
  | `007-guard-global-workspace` | create function and trigger (`splitStatements: false` for the `$$` body) | drop trigger, drop function |

- **Rationale:** the guard trigger is created last so rolling back changesets in reverse order never has to fight it:
  006's rollback deletes the Global row while no trigger exists. Timestamps are fixed instants (not `now()`), so every
  database gets the same seed, as `002-seed-environments` does. Splitting table, seed and guard lets a failed or
  rolled-back step be reasoned about alone. `Standard Release` is inserted by id, with the existing `fk_workflow_steps_*`
  keys, `ck_workflows_name` and the unique index all applying to it, so it is "a workflow like any other" as the
  workflows spec requires.
- **Pre-existing data (not fresh systems only):** the Workflow API is already merged, so a database may already hold a
  workflow named `Standard Release` (any case), or may have lost a seeded environment (the API can delete environments no
  workflow uses). Changeset 005 therefore has two `preConditions` with `onFail: HALT` and a plain `onFailMessage`: no
  workflow has `lower(name COLLATE "C") = 'standard release'`, and all four fixed environment ids exist. The migration
  then stops before changing anything, telling the operator to rename the workflow or restore the environment.
  A renamed environment is fine (steps reference ids).
- **Alternatives considered:** one changeset for everything (rollback order and partial failure are harder to reason
  about, and the trigger would block the seed's own rollback); creating the trigger in 004 (then rollback of 006 needs
  `ALTER TABLE ... DISABLE TRIGGER`); `onFail: MARK_RAN` (Global could not get a default workflow, so the system would
  start with no Global workspace, breaking "exists from the start"); renaming a conflicting workflow automatically (data
  change the operator did not ask for); seeding with `now()` (different data per database).

### Decision: Workspace save locks its default workflow; workflow delete reacts to the foreign key
- **Choice:**
  - `WorkflowRepository.lockById(id)`: `SELECT * FROM workflows WHERE id = :id FOR KEY SHARE`, one workflow row, returned
    as `WorkflowEntity`. `WorkspaceService` calls it inside the workspace transaction, after the version checks and
    before the name checks. An empty result is `UnknownDefaultWorkflowException` (400, field `defaultWorkflowId`, code
    `UNKNOWN_WORKFLOW`). The returned entity also supplies `defaultWorkflow.name` for the create and update response.
  - `WorkflowService.delete` keeps its single `DELETE` (`removeById` or `deleteByIdAndVersion`). A failure that
    `WorkspaceDefaultWorkflowForeignKey.isViolatedBy` recognises (SQLSTATE 23503, message quoting
    `fk_workspaces_default_workflow`) is turned into the workspaces that block it, through
    `WorkspaceService.namesUsingWorkflow(workflowId)` (ordered by `lower(name COLLATE "C")`): a non-empty list raises
    `WorkflowInUseException` (409, detail lists every name); an empty list means the workspace was removed or moved in
    between (`ReleasedDuringDelete`, private to `WorkflowService`, like the environment one), and the delete is repeated
    at most 10 times, then `ConcurrentWorkflowUpdateException` (409, title `Concurrent update conflict`, no workspace
    named). Other failures are not translated.
  - The two recognisers share one body: extract `ForeignKeyViolation.isViolationOf(Throwable, String constraint)` in
    persistence now that there is a second caller; `WorkflowStepForeignKey.isViolatedBy` delegates to it, so existing
    call sites and tests do not change.
- **Rationale:** the two interleavings the spec allows fall out of the lock, exactly as for environments:
  - Delete commits first (or holds the row): the lock query waits, then returns no row, so the save is 400 and nothing is
    stored.
  - Save locks first: the `DELETE` needs a stronger row lock and waits; after the save commits, its foreign-key check
    sees the committed workspace and fails with 23503, so the delete is 409 naming it. If the workspace is moved away
    first, the retry deletes cleanly.
  The foreign key itself is the backstop: even a writer that skips the lock cannot leave a dangling default. A 23503 on the
  workspace side is unreachable from the service (the lock is held to commit) and is therefore not mapped, as the workflow
  save does not map `fk_workflow_steps_environment`. Stale `If-Match` and unknown id precedence come free: with a stale
  tag `deleteByIdAndVersion` matches no row, so no foreign key is checked and the existing `missingOrStale` path gives 412
  (404 if absent); in use is only reached when the tag matches.
- **Deadlock reasoning (reasoned, to be exercised by the concurrency ITs, not measured):** the workspace save locks one
  workflow row (shared) and then its own workspace row; the delete locks the workflow row (exclusive, taken first), then
  its cascaded step rows, then reads workspace rows through the foreign-key trigger with a shared lock. The workspace
  update takes only a no-key update lock on its row, which a shared lock does not block. Both orders are workflow first,
  workspace second, and nobody waits on a workspace row while holding the workflow lock needed by a waiter, so no cycle.
  A workflow update (rename, new steps) takes a no-key update lock on the workflow row, which does not conflict with the
  shared lock; at worst it waits briefly.
- **Alternatives considered:**
  - Check usage before deleting (a save commits in between, so the foreign-key violation must be translated anyway).
  - `SERIALIZABLE` isolation (serialization failures and retries everywhere).
  - Lock nothing in the save and map the insert's FK violation (needs the failing constraint recovered from a database
    error on the save path, and the violation aborts the transaction mid-pipeline).
  - A table lock or advisory lock (blocks unrelated saves; advisory locks are fragile across instances).
  - `WorkflowService` reading `WorkspaceRepository` directly (rejected, as for the environment guard, so the workspace
    feature alone reads its storage). The dependency graph has no cycle: `WorkspaceService` -> `WorkflowRepository` (lock
    and name) and `WorkflowService` -> `WorkspaceService.namesUsingWorkflow`; `WorkspaceService` does not depend on
    `WorkflowService`.

### Decision: Error precedence is the order of the checks inside one transaction
- **Choice:** Bean Validation on `WorkspaceRequest` runs first (field rules, missing, null or malformed
  `defaultWorkflowId`, unknown properties, unreadable body: 400). `If-Match` is parsed with `IfMatchHeader.parseVersion`
  at the start of update and delete, so a malformed tag is 412 even for an unknown workspace. Then:

  | Operation | Order inside `WorkspaceService` |
  | :-- | :-- |
  | create (one transaction) | lock workflow (400 `UNKNOWN_WORKFLOW`), reserved name via `WorkspaceRules.isReservedName` (409), `save` (`DuplicateKeyException` around the row save only becomes 409 duplicate) |
  | update (each attempt its own transaction) | `findById` (404), `If-Match` mismatch (412), lock workflow (400), Global name locked: `isGlobal(id) && !name.equals("Global")` (409), reserved name for another workspace: `!isGlobal(id) && isReservedName(name)` (409), `save` with the current version (duplicate name 409; lost race: 412 with `If-Match` or 404 if gone, retry up to 10 times without it, then `ConcurrentWorkspaceUpdateException` 409 `Concurrent update conflict`) |
  | delete | `isGlobal(id)`: `findById` (404), mismatch (412), then `GlobalWorkspaceDeletionException` (409), and no `DELETE` is ever issued for Global; otherwise one statement as `WorkflowService.delete`, zero rows to `missingOrStale` (404 or 412) |

- **Rationale:** each earlier fault in the spec's orders precedes the later ones in code, so the order is readable and the
  unit tests can pin it one case at a time. Updating Global with its own name, or a different case of another
  workspace's own name, passes both name checks and is decided by the unique index (`lower(name)` of the same row never
  conflicts with itself).
- **Alternatives considered:** letting the database CHECK and trigger produce the 409s (needs SQLSTATE and constraint
  parsing, and the CHECK would fire after the 409 for a duplicate and before the unknown-workflow 400, breaking the
  specified order); running the lock before the stale-tag check (would report 400 where the spec says 412).

### Decision: ETag, version and workflow renames
- **Choice:** `WorkspaceEntity` carries `@Version long version`; the create path uses version 0 as the "new" marker and
  stores 1, as workflows do; `ETag.of(version)` and `IfMatchHeader` are reused. The workspace row stores only
  `default_workflow_id`; reads join `workflows` and return the current workflow name in the same statement as the body, so
  a workflow rename writes nothing to `workspaces`.
- **Rationale:** the spec requires `ETag` and `updatedAt` unchanged by a workflow rename and an `If-Match` taken before
  the rename to still succeed; both hold by construction because the workspace row is untouched. The join is inner, safe
  because the column is `NOT NULL` with a foreign key. One statement gives one snapshot, so the body, version and name
  belong together.
- **Alternatives considered:** storing the workflow name in `workspaces` (a rename would have to rewrite workspaces and
  bump their versions, which the spec forbids); a second query for the name (can mix snapshots); a database view
  (a second place for the join, no need).
- **Detail:** the create and update response takes the name from the locked row, which the same transaction read. A rename
  committed a moment later shows at the next read, as the spec expects.

### Decision: Request, response and error mapping
- **Choice:** `WorkspaceRequest(String name, String description, String defaultWorkflowId)`, same annotations as
  `WorkflowRequest` (limits from `WorkspaceRules`), `defaultWorkflowId` `@NotNull` plus the strict 8-4-4-4-12 UUID
  pattern, bound as a string so a malformed value is reported on `defaultWorkflowId` by the existing path. `defaultWorkflow`
  in a request is an unknown property, already rejected with its own `errors` entry by the strict codec and
  `InputErrors`. `WorkspaceResponse` has exactly `id, name, description, defaultWorkflow{id,name}, createdAt, updatedAt`;
  `WorkspaceMapper` is MapStruct with `unmappedTargetPolicy = ERROR`, mapping `Workspace` to the response (the version is
  an unmapped source property, not a target, so it never leaks). New problem types: `workspace-not-found`,
  `workspace-name-conflict`, `workspace-concurrent-update`, `workspace-name-reserved`, `workspace-name-locked`,
  `global-workspace-undeletable`, `workflow-in-use`; the 412 and 400 types are reused. `FieldErrors` treats a
  `WorkspaceRequest` like a `WorkflowRequest` for message limits (the five constants are equal today, chosen by request
  type, not binding name) and gains a `defaultWorkflowId` message branch and `UNKNOWN_WORKFLOW`; `InputErrors` maps the
  path variable `workspaceId` to `INVALID_UUID` as it does `workflowId`.
- **Rationale:** reuse of proven mechanics; the request size limit (256 KB) and strict JSON are configured globally, so
  nothing new is needed. **Alternatives considered:** `UUID` typed `defaultWorkflowId` (malformed value fails in the
  decoder and loses its exact field); exposing `defaultWorkflowId` in the response too (the spec says exactly the six
  properties).

## Structure

```
                 +--------------------+      +--------------------+
  HTTP --------> | WorkspaceController| ---> |  WorkspaceService  |
                 | (HTTP, ETag only)  |      | precedence, tx,    |
                 +--------------------+      | retry, Global rule |
                          |                  +---------+----------+
                 WorkspaceMapper                  |    |     \
                                   lock+name      |    |      \ namesUsingWorkflow
                                   (FOR KEY SHARE)|    |       \   (read by delete)
                                                  v    v        \
                 +--------------------+   +-----------------+    \
  HTTP --------> |  WorkflowController|-> |  WorkflowService|<----+
                 +--------------------+   +--+-----------+--+
                                             |           |   \__ ReleasedDuringDelete -> retry x10
                              lock envs      |           | 23503 fk_workspaces_default_workflow
                                             v           v
                                   EnvironmentRepository WorkflowRepository --+
                                                                              |
   WorkspaceRepository  <-- joined read (workspaces JOIN workflows)           |
          |                                                                   |
          +---------------------------+---------------------------------------+
                                      v
        PostgreSQL:  workspaces --default_workflow_id (NO ACTION)--> workflows --cascade--> workflow_steps
                     CHECK ck_workspaces_global_name, trigger trg_workspaces_guard_global    |
                                                       workflow_steps --NO ACTION--> environments (seeded, now in use)
```

Collision, when the workspace save locks first (a delete that commits first gives the save a 400 instead):

```
 Workspace save                 PostgreSQL                      Workflow delete
 BEGIN                              |
 lock workflow W FOR KEY SHARE ---->|
                                    |<---- DELETE W (waits for row lock)
 insert/update workspace -------->  |
 COMMIT (lock released) ----------->|
                                    |  FK check sees workspace -> 23503
                                    |----> WorkflowService: namesUsingWorkflow(W)
                                    |      names found: 409 workflow-in-use
                                    |      none found (moved/removed meanwhile): repeat DELETE, max 10, then 409
                                    |             Concurrent update conflict
```

Knock-ons outside the new feature:

- **Seeded environments are in use.** `Standard Release` references Dev, Test, Stage and Production, so the existing
  environment guard now refuses their deletion with 409 naming `Standard Release` (and any other workflow using them),
  with no code change in `EnvironmentService`. The `environments` spec describes them as seeded and the environment
  delete scenario for an in-use environment already holds, so no `environments` spec change is needed; the system
  architecture and OpenAPI notes should say it.
- **Test fixtures.** `AbstractApiIT.clearAll` and `EnvironmentRepositoryIT` call `deleteAll()`, which now fails (foreign
  keys, and the Global trigger). The fixture must reset with `TRUNCATE workspaces, workflows, environments CASCADE`
  (bypasses the row trigger) and, for scenarios that start from "a freshly initialized system", re-apply the seed (a
  dedicated IT class on a fresh container, or Liquibase `update` after `dropAll`). Choice left to `test-plan.md`.
- **Living ledgers** (written by the `system-architecture` and `business-specification` artifacts, not here): data model
  (`workspaces`, the new FK), components, `featurix-api`, `featurix-persistence`, `featurix-core`, and
  `docs/api/featurix.openapi.yaml` (new endpoints, 409 on workflow delete, `UNKNOWN_WORKFLOW`).

## Data & Contracts

### Schema (`003-create-workspaces.yaml`, changesets 004 to 007)

```
workspaces
  id                   uuid         PK pk_workspaces
  name                 varchar(35)  NOT NULL
  description          varchar(255) NOT NULL
  default_workflow_id  uuid         NOT NULL, FK fk_workspaces_default_workflow -> workflows(id) ON DELETE NO ACTION
  version              bigint       NOT NULL DEFAULT 1
  created_at           timestamptz  NOT NULL
  updated_at           timestamptz  NOT NULL
  UNIQUE INDEX ux_workspaces_name_lower ON (lower(name COLLATE "C"))
  INDEX ix_workspaces_default_workflow ON (default_workflow_id)
  CHECK ck_workspaces_name        char_length(name) BETWEEN 5 AND 35
                                  AND name ~ '^[A-Za-z0-9]([A-Za-z0-9 -]*[A-Za-z0-9])?$'
  CHECK ck_workspaces_description description ~ '[^[:space:]]'
  CHECK ck_workspaces_global_name CASE WHEN id = '<GLOBAL_ID>'::uuid THEN name COLLATE "C" = 'Global'
                                      ELSE lower(name COLLATE "C") <> 'global' END
  TRIGGER trg_workspaces_guard_global BEFORE UPDATE OR DELETE FOR EACH ROW -> guard_global_workspace()
```

Seeds: workflow `Standard Release` (fixed UUID chosen at implementation in the same UUIDv7 form, pinned forever; steps as
in the changeset table); workspace `Global` (`GLOBAL_ID`). Both with version 1 and one fixed timestamp.

### Endpoints

| Endpoint | Success | Errors |
| :-- | :-- | :-- |
| `GET /api/v1/workspaces` | 200 array ordered by `lower(name)`, no paging | |
| `POST /api/v1/workspaces` | 201, `Location`, `ETag: "1"`, body | 400 (fields, `UNKNOWN_WORKFLOW`, unreadable, unknown property, wrong content type, over 256 KB), 409 (reserved, duplicate) |
| `GET /api/v1/workspaces/{workspaceId}` | 200, `ETag` | 400 (path not a UUID), 404 |
| `PUT /api/v1/workspaces/{workspaceId}` | 200, new `ETag`; optional `If-Match` | 400, 404, 409 (name locked, reserved, duplicate, `Concurrent update conflict`), 412 |
| `DELETE /api/v1/workspaces/{workspaceId}` | 204; optional `If-Match` | 400, 404, 409 (Global), 412 |
| `DELETE /api/v1/workflows/{workflowId}` (changed) | 204 | adds 409 `workflow-in-use` (detail names every workspace) and 409 `Concurrent update conflict` (no name) |

Request: `{"name": "Payments team", "description": "Payments toggles", "defaultWorkflowId": "<uuid>"}`. Response:

```
{"id": "<uuid>", "name": "Payments team", "description": "Payments toggles",
 "defaultWorkflow": {"id": "<uuid>", "name": "Standard Release"},
 "createdAt": "2026-12-27T10:15:30.123456Z", "updatedAt": "2026-12-27T10:15:30.123456Z"}
```

### Field error codes (added to the existing set)

| Condition | field | code |
| :-- | :-- | :-- |
| missing or null | `defaultWorkflowId` | `REQUIRED` |
| not a UUID | `defaultWorkflowId` | `INVALID_UUID` |
| well-formed, no such workflow | `defaultWorkflowId` | `UNKNOWN_WORKFLOW` |
| name and description rules | `name`, `description` | as for workflows (`REQUIRED`, `INVALID_LENGTH`, `MAX_LENGTH`, `INVALID_FORMAT`) |
| `defaultWorkflow` or any other extra property | that property | `UNKNOWN_PROPERTY` |
| invalid path id | `workspaceId` | `INVALID_UUID` |

### Non-field problems (`application/problem+json`: `title`, `status`, `detail`, `instance`)

| Situation | Status | Title | Detail (stable text) |
| :-- | :-- | :-- | :-- |
| create or rename to `global` in any case | 409 | Reserved workspace name | The name Global is reserved. |
| rename Global | 409 | Global workspace name locked | The name of the Global workspace cannot be changed. |
| delete Global | 409 | Global workspace cannot be deleted | The Global workspace cannot be deleted. |
| duplicate name | 409 | Workspace name conflict | A workspace with the same name already exists. |
| workflow in use | 409 | Workflow in use | The workflow is the default workflow of these workspaces: A, B. |
| retries exhausted (workspace update, workflow delete) | 409 | Concurrent update conflict | resource-specific, names no workspace |
| stale or malformed `If-Match` | 412 | Precondition failed | names only the workspace |

## Risks / Trade-offs

- [Migration cannot seed on a database that already has a `Standard Release` workflow or lacks a seeded environment] ->
  `HALT` precondition with a message that tells the operator what to rename or restore; nothing is changed before the
  halt; fresh databases are unaffected. This is a startup failure by design, noted in the migration plan.
- [A lock held by a long workspace transaction delays a workflow delete] -> the transaction is short (a lock, one write);
  the delete waits and then gets 409 or succeeds; no timeouts are added. Not measured; stated as a target-free expectation.
- [Deadlock between a workspace save, a workflow delete and a workflow update] -> same lock order in every path (workflow
  row, then workspace row) as reasoned above; the concurrency ITs (collision both directions, hundreds of mixed
  operations as a smoke test) must show no 5xx. Pending until written and run.
- [Retry exhaustion on workflow delete is reachable only through repeated flapping] -> bounded at 10, then a retryable 409
  naming nothing, as the spec requires.
- [`isBlank()` in Java and `[:space:]` in PostgreSQL may disagree on some Unicode whitespace in `description`] -> the same
  accepted risk as workflows (an accepted description the database refuses would surface as a 500); not tested, not
  worsened.
- [The Global id literal is repeated in core, SQL and tests] -> a persistence IT compares them; the id is never
  regenerated.
- [Test fixtures need a reset that bypasses the guard (`TRUNCATE`)] -> confined to test support; production code has no
  such path.
- [Workspace names with `lower(name COLLATE "C")` assume ASCII names] -> the CHECK and API pattern enforce ASCII, same as
  workflows.
- [Trigger and CHECK are database objects outside JPA-style mapping, easy to forget when the table is changed later] ->
  recorded in the data-model ledger; the DB rules IT exercises them with raw SQL.

## Migration Plan

1. Deploy the new image. Liquibase runs at startup (JDBC) and applies 004 to 007 in order, each in its own transaction;
   a failure leaves earlier changesets applied and the next start resumes at the failed one.
2. If 005 halts, fix the data as its message says (rename the conflicting workflow, or recreate the missing seeded
   environment with its original id) and restart. The application does not start meanwhile.
3. After startup: `GET /api/v1/workspaces` returns `Global` with default workflow `Standard Release`;
   `GET /api/v1/workflows` includes `Standard Release` with four steps.

Rollback (Liquibase `rollback` of the last four changesets, in reverse order): 007 drops the trigger and function; 006
deletes Global by fixed id; 005 deletes `Standard Release` by fixed id (steps cascade; this fails if a user-created
workspace still uses it, in which case delete or move those workspaces first, which is the same rule the API enforces);
004 drops `workspaces`. Environments and user-created workflows are untouched. Rolling the application back to the
previous image without rolling back the schema is safe: the old code ignores `workspaces`, but its workflow delete and
environment delete would then hit the foreign key and return 500 for the seeded rows, so roll the schema back too.

## Open Questions

None that would change the specs, the approach or the task breakdown. Two points need no decision from the user but are
worth confirming at review: the fixed UUIDs (generated once at implementation and never changed; now pinned in core, migration 005/006 and tests), and the
startup `HALT` when a conflicting `Standard Release` workflow already exists.
