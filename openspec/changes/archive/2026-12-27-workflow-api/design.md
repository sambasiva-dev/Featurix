# Design

## Context

See `proposal.md` for motivation and `specs/workflows/spec.md`, `specs/environments/spec.md` for behaviour.

What exists today (`server/`):

- `featurix-core` / `featurix-persistence` / `featurix-api`, with one feature, `io.featurix.environment`.
- `EnvironmentService` uses no transactions. Every write is one statement, guarded by `@Version` on `save` and by `removeById` / `deleteByIdAndVersion` for deletes. A zero-row delete is followed by an existence check (404 or 412).
- `ApiExceptionHandler` maps any unexpected exception, including a foreign-key violation, to 500. Its validation messages, not-found, conflict and 412 texts are specific to environments.
- Liquibase changesets `001-create-environments` and `002-seed-environments`; PostgreSQL 16; default READ COMMITTED isolation.

This change adds the first multi-row write and the first relationship between two resources.

## Goals / Non-Goals

**Goals:**

- A workflow and its steps are written atomically, with one version covering both.
- Referential integrity between steps and environments is guaranteed by the database, under concurrency, with no 5xx from the delete/save collision.
- Follow the environment feature's layering, error and concurrency conventions.

**Non-Goals:**

- No change to environment create, read or update behaviour.
- No generic CRUD base class, no store interface with one implementation, no global transaction policy.
- No paging, caching, events or audit.

## Decisions

### Decision: Explicit reactive transaction with `TransactionalOperator`
- **Choice:** `WorkflowService` receives Spring's auto-configured `TransactionalOperator` and wraps the whole create and update pipeline in `transactional(...)`. Retry for an update without `If-Match` sits outside the transaction, so each attempt is a new transaction. Delete stays one statement (steps go by `ON DELETE CASCADE`) and needs no transaction.
- **Rationale:** the boundary and the retry order are visible in code, and unit tests can pass a mock that returns its argument. Any error or cancellation rolls back, so a workflow is saved completely or not at all.
- **Alternatives considered:** `@Transactional` (needs a class proxy, which a `final` service like the existing ones cannot have, and hides the retry/transaction order); one data-modifying CTE that writes parent and steps (atomic without a transaction, but cannot lock-then-validate environments and is hard to maintain); steps as a `uuid[]` column (no foreign key, so no database integrity).

### Decision: The workflow row is always written, and written first
- **Choice:** every update calls `save` on the `WorkflowEntity` (new `updatedAt`, current `version`), even when only the sequence changed, then deletes the old steps and inserts the new ones in one batch statement. Order inside the transaction: read row (404), check `If-Match` (412), lock environments (400, with the sequence checks), `save` the row (409 duplicate name, or optimistic failure), delete the old steps, insert the new steps in one statement (`WorkflowStepWriter`).
- **Rationale:** Spring Data R2DBC updates the row and increments `@Version` on every `save`, so a steps-only change gets a new `ETag` with no extra mechanism. The row update takes the row lock before any step is touched; a second writer waits, then matches zero rows, fails with `OptimisticLockingFailureException` and rolls back. As with environments, `If-Match` then gives 412 (404 if the row is gone), and no `If-Match` retries up to 10 times then returns 409.
- **Alternatives considered:** updating only changed rows (steps-only edits would keep the old `ETag`); a separate version on steps (two versions, one `ETag`); `SELECT ... FOR UPDATE` on the workflow (a second locking style beside `@Version`).

### Decision: Lock referenced environments while saving
- **Choice:** inside the transaction, `EnvironmentRepository.lockAllByIdIn(ids)` runs `SELECT * FROM environments WHERE id IN (:ids) ORDER BY id FOR KEY SHARE`. The returned rows are both the existence check (a missing id gives 400 on `environmentIds[i]`) and the step names for the response.
- **Rationale:** the lock is held until commit and conflicts with `DELETE`, which gives exactly the two outcomes the spec allows:
  - Delete commits or holds the row first: the lock query waits, the row is not returned, the save gets 400.
  - Save locks first: the delete waits, then its foreign-key check sees the committed steps and fails, giving 409.
- **Alternatives considered:** check existence without a lock and translate the FK violation on insert (needs the failing index recovered from a database error); `SERIALIZABLE` isolation (adds serialization failures and retries everywhere); an application lock (fails with more than one instance).
- **Consequence:** `ux_environments_name` makes `name` a key column in PostgreSQL, so an environment rename also waits for an in-flight workflow save. It is a short wait, not an error.
- **Deadlock reasoning:** environment rename and delete lock one environment row and hold nothing else while waiting for it. A save that keeps environment E in its sequence locks E before touching any step row. A save that removes E from its sequence does not lock E, so a delete of E may wait on the old step row, but that save never waits on E. No cycle exists.

### Decision: Database constraints for integrity, ordering and name uniqueness
- **Choice:** tables `workflows` and `workflow_steps` (see Data & Contracts).
  - `PRIMARY KEY (workflow_id, position)` gives ordering.
  - `UNIQUE (workflow_id, environment_id)` gives no repeated environment.
  - The step-to-environment foreign key uses the default `NO ACTION`, not deferrable.
  - Unique index `ux_workflows_name_lower` on `lower(name COLLATE "C")`; lists order by the same expression.
  - CHECK `ck_workflows_name`: length 5 to 35 and the name pattern, the same rules as `WorkflowRules`.
  - CHECK `ck_workflows_description`: at least one non-space character (`description ~ '[^[:space:]]'`).
- **Rationale:** the database holds these rules even against a bug or a concurrent request. `name` is ASCII only, so `lower` under the `C` collation is exact and locale independent, and the name is stored as sent. `NO ACTION` reports SQLSTATE 23503 consistently; newer PostgreSQL versions report `RESTRICT` with a different code. The two CHECKs repeat the `WorkflowRules` name and description rules, so a writer other than the API is refused too.
- **Alternatives considered:** `citext` (needs an extension); a stored lower-case column (duplicate data); a check-before-insert for names (races); CHECK constraints without the API rules (a refused write would then surface as a 500 instead of a 400 with a field message).
- **Not enforced by the database:** the sequence count of 2 to 10, the minimum of 2 steps, and gap-free positions. The service validates the sequence against `WorkflowRules` and always writes the full sequence, positions `0..n-1`, in one batch insert. The database enforces position `>= 0`, no repeated environment, and the name and description CHECKs.
- **Consequence:** Java `String.isBlank()` (API and `Workflow`) and PostgreSQL's `[:space:]` class may disagree on some Unicode whitespace. The API check runs first, so a description the API accepts but the database refuses would surface as a 500. Not tested; see Risks.

### Decision: Refuse environment deletion by translating the foreign-key violation
- **Choice:** `EnvironmentService.delete` keeps its single delete statement. Only a failure that `WorkflowStepForeignKey.isViolatedBy` recognises is translated: a `DataIntegrityViolationException` whose driver error has SQLSTATE 23503 and names `fk_workflow_steps_environment`. For that failure the service asks `WorkflowService.namesUsingEnvironment`, ordered by name, and raises `EnvironmentInUseException` (409, `detail` lists every name). Any other failure is not translated and reaches the generic 500 handler. If the list is empty (released in between), the delete repeats at most 10 times, then `ConcurrentEnvironmentUpdateException` (409). The environment feature reads no workflow storage: it depends on `WorkflowService`, and imports only the recogniser from persistence.
- **Rationale:** race free with no transaction and no pre-check. The `If-Match` precedence comes for free: with a stale tag `deleteByIdAndVersion` matches no row, so no foreign key is checked and the existing path returns 412. An unknown id still returns 404. Recognising the constraint by name stops an unrelated integrity failure from being reported as an in-use refusal. The check relies on the driver message quoting the constraint name, which PostgreSQL does; `EnvironmentInUseIT` runs this against a real database, and `EnvironmentDeleteSliceTest` covers the mapping with a stubbed error.
- **Alternatives considered:** query for usage before deleting (a save can commit in between, giving 500 unless the violation is translated anyway, and it needs its own `If-Match` handling); lock the environment and check in a transaction (more code for the same result); the environment service injecting the workflow repository directly (the earlier shape, rejected so the environment feature reads no workflow storage); matching any integrity failure (would report unrelated failures as in-use).

### Decision: One joined query for workflow reads
- **Choice:** list and get each run one statement joining `workflows`, `workflow_steps` and `environments`, ordered by `lower(name COLLATE "C")`, then workflow identifier, then step position (the identifier never breaks a tie, because the name index is unique), returning flat `WorkflowStepRow` projections (workflow columns, step position, environment identifier and the environment's current name) that the service groups by workflow id. No rows for an id means 404. The join is inner: the foreign key means every step has an environment, so no step is dropped.
- **Rationale:** one statement sees one snapshot, so the workflow body, its steps, the environment names and the `ETag` always belong to the same moment. Names are not versioned and are not stored with steps, so a rename shows up at the next read without writing any workflow: `ETag` and `updatedAt` stay unchanged by construction (BR-15).
- **Trade-off:** a rename committed while a read is running is seen by the read or not, as a whole. No response can mix an old name with a new one.
- **Alternatives considered:** separate queries for rows, steps and names (a concurrent update or rename can pair an old `ETag` with new steps or names, and list costs N+1); storing the environment name in the step (a rename would have to rewrite steps, so the step never stores the name); a second statement for names after the workflow read, as in the earlier review revision (dropped, because it can mix a snapshot of the body with a later snapshot of the names).

### Decision: Steps written in one batch statement (revised)
- **Choice:** `WorkflowRepository` declares `deleteSteps(workflowId)` as a `@Modifying @Query` method. `WorkflowStepWriter` (persistence) writes all steps of one workflow in one multi-row `INSERT` with named binds, one `(workflow_id, position, environment_id)` group per step, in sequence order. `WorkflowRepository.insertStep` was removed. There is no step entity.
- **Rationale:** the table has a composite key, and explicit SQL avoids relying on composite-id mapping in R2DBC. One statement per save, however many steps, and the sequence is capped at ten, so the statement stays small.
- **Alternatives considered:** a surrogate step id with `saveAll` (an identifier nothing reads); one multi-row insert with array parameters (not chosen: the writer binds one named value per column); one `insertStep` per step with `concatMap` (the earlier choice, one round trip per step).

### Decision: Validation split between Bean Validation and the service
- **Choice:** `WorkflowRequest(String name, String description, List<String> environmentIds)`.
  - Single source (review round): `io.featurix.core.workflow.WorkflowRules` (core) holds the name length 5 to 35, the name pattern, the description length at most 255, and the sequence bounds, two to ten. The request annotations, the `Workflow` record invariants and the database checks all use these rules. `Workflow` refuses to exist outside them: required values non-null, a valid name and description, two to ten steps, and no environment twice (`IllegalArgumentException`, `NullPointerException`). The ten-step cap replaces the earlier "no maximum" (see `interview.md` R4); `proposal.md` states two to ten.
  - `name`: `@NotBlank`, `@Size(min = WorkflowRules.NAME_MIN_LENGTH, max = WorkflowRules.NAME_MAX_LENGTH)`, `@Pattern(regexp = WorkflowRules.NAME_PATTERN)`.
  - `description`: `@NotBlank`, `@Size(max = WorkflowRules.DESCRIPTION_MAX_LENGTH)`, and a pattern rejecting U+0000 (PostgreSQL cannot store it and would return 500).
  - `environmentIds`: `@NotNull @Size(min = WorkflowRules.SEQUENCE_MIN, max = WorkflowRules.SEQUENCE_MAX)`; each element `@NotNull` and a strict 8-4-4-4-12 UUID pattern.
  - Repeats (compared as parsed UUIDs) and unknown ids are checked together in the service and raised as `InvalidWorkflowSequenceException` carrying `(index, code)` entries, one per index. A later occurrence is always `DUPLICATE`; a first occurrence with no environment is `UNKNOWN_ENVIRONMENT`. So an unknown id listed twice reports the first entry as unknown and the second as duplicate.
- **Rationale:** binding ids as strings yields an exact `environmentIds[i]` path for null and malformed entries and reports several at once. UUID binding would lose the index and stop at the first error.
- **Alternatives considered:** `List<UUID>` (above); a custom class-level validator for repeats (awkward indexed paths, and unknown ids need the database anyway).

Error codes:

| Condition | field | code |
| :-- | :-- | :-- |
| missing, null or blank | `name`, `description`, `environmentIds`, `environmentIds[i]` | `REQUIRED` |
| name length, or fewer than 2 or more than 10 entries | `name`, `environmentIds` | `INVALID_LENGTH` |
| description too long | `description` | `MAX_LENGTH` |
| name characters or edges, U+0000 | `name`, `description` | `INVALID_FORMAT` |
| entry not a UUID | `environmentIds[i]` | `INVALID_UUID` |
| repeated entry | `environmentIds[i]` | `DUPLICATE` |
| no such environment | `environmentIds[i]` | `UNKNOWN_ENVIRONMENT` |
| invalid path id | `workflowId` | `INVALID_UUID` |

Handler changes (done in the review round): `ApiExceptionHandler` only dispatches; the rules are in `FieldErrors` and `InputErrors` (see the API error mapping decision). Messages are chosen by request type. One field with several violations reports `REQUIRED`, then `INVALID_LENGTH`, then `INVALID_FORMAT`; a non-string array entry (for example a number) reports `environmentIds[i]`, so the Jackson path keeps array indexes; the invalid-UUID message names the right resource.

Precedence on update: body validation (400), missing workflow (404), stale `If-Match` (412), unknown or repeated environment (400), duplicate name (409).

Exception to this order, as for environments: a malformed `If-Match` is rejected when it is parsed, before any lookup, so update and delete return 412 even for an unknown workflow. A well-formed `If-Match` on a workflow that is missing, or is deleted while the update is in progress, returns 404.

### Decision: Errors, exceptions and `If-Match` parsing
- **Choice:**
  - Core `io.featurix.core.workflow`: `WorkflowNotFoundException`, `DuplicateWorkflowNameException`, `ConcurrentWorkflowUpdateException`, `InvalidWorkflowSequenceException`, extending `io.featurix.core.exception.FeaturixDomainException`. `WorkflowPreconditionFailedException` was removed in the review round.
  - Core `io.featurix.core.exception`: `FeaturixDomainException` (base class) and `PreconditionFailedException(resource)`, both moved from `io.featurix.environment` into this package. The resource label (`environment` or `workflow`) makes the 412 text name only that resource; `ApiExceptionHandler` passes it on through `resource()`.
  - Core `io.featurix.core.environment`: `EnvironmentInUseException(UUID, List<String> workflowNames)`.
  - `DuplicateKeyException` is translated only around the workflow row `save`, so a fault in step inserts is not reported as a name conflict.
  - The quoted-decimal `If-Match` parser moves out of `EnvironmentService` into a small shared class in `featurix-api`, with the caller supplying its exception. It now has two callers.
- **Alternatives considered:** a separate `WorkflowPreconditionFailedException` (the first shape; removed, because a resource label covers it without a second class); reusing `PreconditionFailedException` without a label (its text said "environment"); copying the parser.

### Decision: API error mapping is split (review round)
- **Choice:** `ApiExceptionHandler` only dispatches: each exception type maps to one response. Field rules live in `io.featurix.exception.FieldErrors` (bound bodies, method validation, invalid sequence entries) and `io.featurix.exception.InputErrors` (unreadable input, unknown properties, invalid path identifiers). Workflow or environment messages are chosen from the request type, the bound target (`WorkflowRequest`) or the method parameter type, never the binding name. `ProblemFactory` takes the resource label (`environment` or `workflow`) for not-found, name-conflict, concurrent-update and precondition responses. Titles, types and details are unchanged.
- **Rationale:** the first handler was one class of 534 lines, and it chose workflow messages from the binding name `workflowRequest`. A binding name changes silently when a parameter is renamed; the target type does not.
- **Alternatives considered:** one handler holding every field rule (the first shape); choosing by binding name (rejected above).

### Decision: Shared helpers
- **Choice:** `io.featurix.http.ETag.of(version)` formats the quoted `ETag` for both controllers. `io.featurix.common.Identifiers.newId()` creates UUIDv7 identifiers for both services. `io.featurix.common.Timestamps.nowMicros(clock)` reads the clock truncated to microseconds for both services. These three live in `featurix-api`, in `io.featurix.common`. The core exceptions are in `io.featurix.core.exception`, so no package spans two modules.
- **Rationale:** before the review round each controller had its own `quoteVersion`, and each service had its own identifier generator and `now()`. One definition keeps the format, precision and identifier version the same everywhere.
- **Alternatives considered:** private copies in each class (the earlier shape).

### Decision: Environment update re-reads on every retry (kept)
- **Choice:** `EnvironmentService.update` wraps the environment read in `Mono.defer`, so each optimistic-concurrency retry (no `If-Match`) reads the row again before it saves.
- **Rationale:** the review proposed removing the `Mono.defer` as redundant. `EnvironmentServiceTest.updateWithoutIfMatchRereadsAfterConcurrentChange` counts the reads and shows the retry needs the fresh read (tasks.md 9.11). The defer stays.
- **Alternatives considered:** removing the defer (proposed in review; rejected by that test).

## Structure

```mermaid
flowchart LR
    Client([HTTP client]) --> WC["WorkflowController"]
    Client --> EC["EnvironmentController"]
    WC --> WS["WorkflowService"]
    EC --> ES["EnvironmentService"]
    WS -->|"rows and steps"| WR["WorkflowRepository"]
    WS -->|"lockAllByIdIn; joined names on read"| ER["EnvironmentRepository"]
    ES --> ER
    ES -->|"namesUsingEnvironment"| WS
    ES -->|"foreign-key recogniser only"| WFK["WorkflowStepForeignKey"]
    WR --> DB[("PostgreSQL")]
    ER --> DB
```

| Module | Added | Changed |
| :-- | :-- | :-- |
| `featurix-core` | `io.featurix.core.workflow`: `Workflow`, `WorkflowStep` records, `WorkflowRules`, workflow exceptions; `io.featurix.core.exception`: `FeaturixDomainException`, `PreconditionFailedException(resource)` | `io.featurix.core.environment.EnvironmentInUseException`; the two `io.featurix.common` classes moved from `io.featurix.environment` |
| `featurix-persistence` | `io.featurix.workflow.entity`: `WorkflowEntity`, `WorkflowStepRow`; `io.featurix.workflow.repository`: `WorkflowRepository`, `WorkflowStepWriter`, `WorkflowStepForeignKey`; changelog `002-create-workflows.yaml` | `EnvironmentRepository.lockAllByIdIn`; changelog master |
| `featurix-api` | `io.featurix.workflow`: `WorkflowController`, `WorkflowMapper` (MapStruct); `io.featurix.workflow.service`: `WorkflowService`; `io.featurix.workflow.model`: records; `io.featurix.http`: `IfMatchHeader`, `ETag`; `io.featurix.common`: `Identifiers`, `Timestamps`; `io.featurix.exception`: `FieldErrors`, `InputErrors` | `EnvironmentService` (delete depends on `WorkflowService`), `ApiExceptionHandler` (now a dispatcher), `ProblemFactory` (resource label) |

Delete colliding with a save, when the save locks first:

```mermaid
sequenceDiagram
    participant S as Workflow save
    participant DB as PostgreSQL
    participant D as Environment delete
    S->>DB: BEGIN, lock environment rows FOR KEY SHARE
    D->>DB: DELETE environment
    Note over D,DB: delete waits for the row lock
    S->>DB: write workflow and steps, COMMIT
    DB-->>D: foreign key violation 23503
    D->>DB: read names of workflows using it, through WorkflowService
    Note over D: respond 409
```

## Data & Contracts

### Schema

One new changelog file, `002-create-workflows.yaml` (the second file, after `001-create-environments.yaml`), holding one changeset with id `003-create-workflows` (the third changeset, after `001-create-environments` and `002-seed-environments`). File and changeset numbers differ on purpose. Its rollback drops both tables.


`workflows`

| Column | Type | Constraints |
| :-- | :-- | :-- |
| `id` | `uuid` | primary key; UUIDv7 from the application |
| `name` | `varchar(35)` | not null; CHECK `ck_workflows_name` (5 to 35 characters, the name pattern); unique index `ux_workflows_name_lower` on `lower(name COLLATE "C")` (raw SQL change) |
| `description` | `varchar(255)` | not null; CHECK `ck_workflows_description` (at least one non-space character) |
| `version` | `bigint` | not null, default 1 |
| `created_at`, `updated_at` | `timestamptz` | not null, truncated to microseconds by the service |

`workflow_steps`

| Column | Type | Constraints |
| :-- | :-- | :-- |
| `workflow_id` | `uuid` | not null; FK `fk_workflow_steps_workflow` to `workflows` `ON DELETE CASCADE` |
| `position` | `integer` | not null, check `position >= 0`; primary key with `workflow_id` |
| `environment_id` | `uuid` | not null; FK `fk_workflow_steps_environment` to `environments`, `NO ACTION`; unique with `workflow_id`; index `ix_workflow_steps_environment` |

### HTTP

| Operation | Success | Errors |
| :-- | :-- | :-- |
| `GET /api/v1/workflows` | 200 array | |
| `POST /api/v1/workflows` | 201, `Location`, `ETag: "1"` | 400, 409 |
| `GET /api/v1/workflows/{workflowId}` | 200, `ETag` | 400, 404 |
| `PUT /api/v1/workflows/{workflowId}`, optional `If-Match` | 200, new `ETag` | 400, 404, 409, 412 |
| `DELETE /api/v1/workflows/{workflowId}`, optional `If-Match` | 204 | 400, 404, 412 |
| `DELETE /api/v1/environments/{environmentId}` | 204 (unchanged) | 404, 412, **409 new** |

Request: `{name, description, environmentIds: [uuid]}`. Response: `{id, name, description, steps: [{environmentId, name}], createdAt, updatedAt}`.

New 409 body: `title` `Environment in use`, `type` `https://featurix.io/problems/environment-in-use`, `detail` such as `The environment is used by these workflows: Hotfix path, Release path.`

`docs/api/featurix.openapi.yaml` currently describes environments only. Implementation must add the workflow paths, schemas and responses, add 409 to `deleteEnvironment` (the shared `Conflict` description covers only names and concurrent updates), and generalise the title and environment-specific shared descriptions.

## Risks / Trade-offs

- [Mocks cannot show locking, rollback or constraint behaviour] -> Integration tests on real PostgreSQL force both orderings of delete versus save with a held transaction, and assert rollback when a step insert fails.
- [An unforeseen database deadlock would surface as 500] -> None is reachable by the reasoning above; a repeated concurrent save/delete/rename integration test guards it.
- [A future foreign key to `environments` is not recognised by `WorkflowStepForeignKey`, so its failure would reach the 500 handler] -> The change adding that key must extend the recogniser and its test. Until then such a failure is a 500, never a false in-use list.
- [The WebFlux default buffers request bodies up to 256 KB, which once allowed several thousand sequence entries] -> The sequence is capped at ten, so a valid body is under one kilobyte. `WorkflowErrorIT.oversizedBodyIsA4xxAndStoresNothing` still checks that an oversized body is a 4xx.
- [Steps inserted one by one; list returns everything] -> Accepted for tens of workflows.
- [`@Size` counts UTF-16 units] -> A description with supplementary characters such as emoji reaches the limit early, as environment fields already do.
- [Java `isBlank` and PostgreSQL `[:space:]` may disagree on some Unicode whitespace] -> Not tested. Where the API accepts a description that the database refuses, the request reaches a 500. Add an integration test for such a character, or align the two definitions.
- [Existing tests delete environments or assert changelog contents] -> Test clean-up must remove workflows first; update migration assertions for the new changeset.

## Migration Plan

1. Deploy the new build; Liquibase creates the two empty tables at startup. No existing data changes, so no backfill.
2. Rollback: redeploying the previous build leaves the tables in place. Its environment delete would return 500 for an environment used by a workflow, because it does not know the foreign key. If rolling back for longer than a moment, run the changeset rollback (drops both tables and all workflows) or delete the workflows first.
