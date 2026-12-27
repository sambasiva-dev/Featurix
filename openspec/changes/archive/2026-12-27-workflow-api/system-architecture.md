# Living Architecture Specification

> Authoritative structural map of this system. Refresh the diagrams to match the repo as it now
> stands. Every diagram MUST be valid and actually render -- check bracket, quote, fence, and
> subgraph balance. Draw what EXISTS as live; draw planned components dashed and labelled PLANNED.
> Structural only: functional behavior belongs in the product specification.

## 1. System Context (C1)

```mermaid
flowchart LR
    Client([API client]) -->|"manages environments and workflows over HTTP, unauthenticated"| Featurix["Featurix platform<br/>environment and workflow management live"]
    Engineer([Engineering team]) -.->|"PLANNED: defines and promotes features"| Featurix
    Auditor([Auditor]) -.->|"PLANNED: reviews change history"| Featurix
    App([Application using feature decisions]) -.->|"PLANNED: requests feature decisions"| Featurix
```

## 2. Containers (C2)

`featurix-core` and `featurix-persistence` are libraries inside the `featurix-api` process.

```mermaid
flowchart LR
    Client([API client]) -->|"HTTP /api/v1/environments and /api/v1/workflows, port 8080"| Api
    subgraph Jvm ["featurix-api process"]
        Api["featurix-api<br/>Spring WebFlux REST API"]
        Persistence["featurix-persistence<br/>R2DBC repositories + Liquibase changelog"]
        Core["featurix-core<br/>Domain models"]
        Api --> Persistence
        Api --> Core
    end
    Persistence -->|"R2DBC, request paths"| Db[("PostgreSQL 16")]
    Api -->|"JDBC, Liquibase at startup only"| Db

    Team([Team member]) -.-> Dashboard["featurix-dashboard<br/>Vue 3 + Vite - PLANNED"]
    Dashboard -.->|"REST /api/v1 - PLANNED"| Api
    App([Application under management]) -.-> Starter["featurix-spring-boot-starter<br/>Auto-configuration + AOP SDK - PLANNED"]
    Starter -.->|"evaluates via - PLANNED"| Core

    classDef planned stroke-dasharray:5 5,stroke:#888,fill:#fafafa;
    class Dashboard,Starter planned;
```

## 3. Components (C3)

```mermaid
flowchart TD
    subgraph ApiModule ["featurix-api"]
        App["FeaturixApiApplication<br/>Clock bean"]
        Ctrl["EnvironmentController"]
        Svc["EnvironmentService"]
        Mapper["EnvironmentMapper<br/>MapStruct"]
        Models["EnvironmentRequest, EnvironmentResponse"]
        WCtrl["WorkflowController"]
        WSvc["WorkflowService<br/>TransactionalOperator boundary"]
        WMapper["WorkflowMapper<br/>MapStruct"]
        WModels["WorkflowRequest, WorkflowResponse, WorkflowStepResponse"]
        IfMatch["IfMatchHeader, ETag<br/>HTTP helpers"]
        Helpers["Identifiers, Timestamps<br/>shared helpers"]
        Advice["ApiExceptionHandler<br/>thin dispatcher"]
        Fields["FieldErrors, InputErrors, ProblemFactory, FieldError"]
        Json["WebJsonConfiguration"]
    end
    subgraph PersistenceModule ["featurix-persistence"]
        Repo["EnvironmentRepository<br/>incl. lockAllByIdIn"]
        Entity["EnvironmentEntity"]
        WRepo["WorkflowRepository"]
        WWriter["WorkflowStepWriter<br/>one multi-row insert"]
        WFk["WorkflowStepForeignKey<br/>recognises in-use failure"]
        WEntity["WorkflowEntity, WorkflowStepRow"]
        Changelog["Liquibase changelog<br/>001 environments, 002 workflows"]
    end
    subgraph CoreModule ["featurix-core"]
        Domain["Environment record"]
        Errors["FeaturixDomainException and subtypes<br/>incl. EnvironmentInUseException"]
        WDomain["Workflow and WorkflowStep records<br/>workflow exceptions"]
        WRules["WorkflowRules<br/>name, description and sequence limits"]
        Engine["Evaluation engine - PLANNED"]
    end
    Ctrl --> Svc
    Ctrl --> Mapper
    Ctrl --> Models
    Ctrl --> IfMatch
    WCtrl --> WSvc
    WCtrl --> WMapper
    WCtrl --> WModels
    WCtrl --> IfMatch
    App -->|"provides Clock"| Svc
    App -->|"provides Clock"| WSvc
    Svc --> Repo
    Svc --> Mapper
    Svc --> Errors
    Svc --> IfMatch
    Svc --> Helpers
    Svc -->|"namesUsingEnvironment when a delete is refused"| WSvc
    Svc -->|"recognises in-use failure only"| WFk
    WSvc -->|"lockAllByIdIn before each save; joined names on read"| Repo
    WSvc --> WRepo
    WSvc --> WWriter
    WSvc --> Helpers
    WSvc --> Errors
    WSvc --> IfMatch
    WMapper --> WDomain
    WMapper --> WModels
    WModels --> WRules
    WDomain --> WRules
    Mapper --> Entity
    Mapper --> Domain
    Repo --> Entity
    WRepo --> WEntity
    Advice --> Errors
    Advice --> Fields
    Json -->|"strict JSON codecs"| Ctrl
    Json -->|"strict JSON codecs"| WCtrl
    Svc -.->|"PLANNED"| Engine

    classDef planned stroke-dasharray:5 5,stroke:#888,fill:#fafafa;
    class Engine planned;
```

## 4. Data Model (C4)

Three application tables: `environments`, `workflows` and `workflow_steps`. Liquibase also keeps its own bookkeeping
tables (`databasechangelog`, `databasechangeloglock`).

```mermaid
erDiagram
    ENVIRONMENTS {
        uuid id PK "UUIDv7 from the application, no default"
        varchar name UK "max 36, not null, case-sensitive"
        varchar description "max 500, nullable"
        bigint version "not null, default 1"
        timestamptz created_at "not null"
        timestamptz updated_at "not null"
    }
    WORKFLOWS {
        uuid id PK "UUIDv7 from the application, no default"
        varchar name "5 to 35 characters, name pattern (ck_workflows_name), unique ignoring case via lower(name COLLATE C) index"
        varchar description "max 255, not null, at least one non-space character (ck_workflows_description)"
        bigint version "not null, default 1"
        timestamptz created_at "not null"
        timestamptz updated_at "not null"
    }
    WORKFLOW_STEPS {
        uuid workflow_id PK, FK "cascade from workflows"
        integer position PK "not null, check position >= 0"
        uuid environment_id FK "not null, NO ACTION, unique with workflow_id"
    }
    WORKFLOWS ||--o{ WORKFLOW_STEPS : "ordered steps, deleted with workflow"
    ENVIRONMENTS ||--o{ WORKFLOW_STEPS : "used by, delete refused while referenced"
```

## 5. Inventories

### Persistence

| Object | Columns and constraints | Status |
| :-- | :-- | :-- |
| `environments` | `id` uuid PK (no default); `name` varchar(36) not null, unique `ux_environments_name`, case-sensitive; `description` varchar(500) nullable; `version` bigint default 1; `created_at`, `updated_at` timestamptz not null | live (changesets `001-create-environments`, `002-seed-environments`) |
| `workflows` | `id` uuid PK (no default); `name` varchar(35) not null, CHECK `ck_workflows_name` (5 to 35 characters, name pattern), expression unique index `ux_workflows_name_lower` on `lower(name COLLATE "C")`; `description` varchar(255) not null, CHECK `ck_workflows_description` (at least one non-space character); `version` bigint default 1; `created_at`, `updated_at` timestamptz not null | live (changeset `003-create-workflows`) |
| `workflow_steps` | `workflow_id` uuid not null, FK `fk_workflow_steps_workflow` to `workflows` `ON DELETE CASCADE`; `position` integer not null, check `position >= 0`, PK `(workflow_id, position)`; `environment_id` uuid not null, FK `fk_workflow_steps_environment` to `environments` `NO ACTION`, unique `(workflow_id, environment_id)`, index `ix_workflow_steps_environment` | live (changeset `003-create-workflows`) |
| `WorkflowStepRow` (Java read projection, not a table) | `workflow_id`, `name`, `description`, `created_at`, `updated_at`, `version`, `position`, `environment_id`, `environment_name` (joined from `environments` on read, never stored on the step) | live |
| `WorkflowStepWriter` (Java writer, not a table) | One multi-row `INSERT` per workflow save, named binds, positions `0..n-1` in sequence order | live |
| `WorkflowStepForeignKey` (Java recogniser, not a table) | Recognises SQLSTATE 23503 on `fk_workflow_steps_environment` for an environment delete; other failures are not recognised | live |
| `databasechangelog`, `databasechangeloglock` | Liquibase bookkeeping | live |

Changelog: `db/changelog/db.changelog-master.yaml` includes `001-create-environments.yaml` and `002-create-workflows.yaml`. Both have rollbacks; the workflow rollback drops `workflow_steps` before `workflows`. The rollback is checked by reading only. The database does not enforce the sequence count (2 to 10), the minimum of 2 steps or gap-free positions; the service writes them.

Removed by this change: nothing from the schema. Restored after review: the join from workflow reads to `environments` is back, so `WorkflowStepRow` carries `environment_name` again, read in the same statement and never stored on the step. The `If-Match` parser moved from a private method in `EnvironmentService` to `io.featurix.http.IfMatchHeader`, with no behaviour change. Removed in the review round: `WorkflowRepository.insertStep` (steps are written by `WorkflowStepWriter`), and the environment feature's direct dependency on workflow persistence (`EnvironmentService` now depends on `WorkflowService`).

### Interfaces

| Interface | Method | Contract | Status |
| :-- | :-- | :-- | :-- |
| `/api/v1/environments` | GET, POST | unchanged | live |
| `/api/v1/environments/{environmentId}` | GET, PUT | unchanged | live |
| `/api/v1/environments/{environmentId}` | DELETE | 204; **409 new**: in use by a workflow, detail names the workflows; 400, 404, 412 unchanged | live |
| `/api/v1/workflows` | GET | 200 array ordered by name, no paging | live |
| `/api/v1/workflows` | POST | 201 with `Location`, `ETag`; 400 (name 5 to 35 characters, description up to 255, 2 to 10 environment identifiers), 409 | live |
| `/api/v1/workflows/{workflowId}` | GET | 200 with `ETag`; 400, 404 | live |
| `/api/v1/workflows/{workflowId}` | PUT | optional `If-Match`; 200 with new `ETag`; 400 (same limits as create), 404, 409, 412 | live |
| `/api/v1/workflows/{workflowId}` | DELETE | optional `If-Match`; 204; 400, 404, 412 | live |

Contract document: `docs/api/featurix.openapi.yaml` (contains the workflow paths and the environment 409). Authentication: none.

### Messaging

None. No broker, queue, event or outbound call exists, and none is added by this change.

## 6. Cross-Cutting Decisions

| Decision | Choice | Decided by |
| :-- | :-- | :-- |
| Transactions | Reactive `TransactionalOperator` wraps each workflow create and update. Each update attempt is its own transaction; the no-`If-Match` retry sits outside it. Delete is one statement, steps cascade. Any error or cancellation rolls back, so a workflow is saved whole or not at all | design.md, Explicit reactive transaction with TransactionalOperator |
| Save order | Lock the referenced environments, always save the workflow row (advancing `version`), delete the old steps, then insert the new steps in one multi-row statement (`WorkflowStepWriter`) | design.md, The workflow row is always written, and written first |
| Environment locking | Row-level `FOR KEY SHARE` on referenced environments (`lockAllByIdIn`, `ORDER BY id`), held to commit. Conflicts with delete; a rename also waits, because `name` is a key column of `ux_environments_name`. Rejected: `SERIALIZABLE`, an application lock, a check without lock | design.md, Lock referenced environments while saving |
| Deadlock freedom | No wait cycle. Environment rename and delete hold no other lock while waiting. A save never waits on an environment it removes. Guarded by a repeated concurrent integration test | design.md, Lock referenced environments while saving (deadlock reasoning) |
| Workflow integrity | Database enforces `PRIMARY KEY (workflow_id, position)`, `UNIQUE (workflow_id, environment_id)`, the FK to environments as `NO ACTION` (SQLSTATE 23503), and name uniqueness on `lower(name COLLATE "C")`. Not enforced by the database: the sequence count of 2 to 10, the minimum of 2 steps and gap-free positions; the service writes them. Name length and pattern, and a non-space description, are CHECKs (`ck_workflows_name`, `ck_workflows_description`) | design.md, Database constraints for integrity, ordering and name uniqueness |
| Environment delete while in use | One delete statement. A foreign-key violation that `WorkflowStepForeignKey.isViolatedBy` recognises (SQLSTATE 23503, constraint `fk_workflow_steps_environment`) is translated in `EnvironmentService` to `EnvironmentInUseException`, 409 `Environment in use`, detail listing the workflow names in name order from `WorkflowService.namesUsingEnvironment`. Other integrity failures reach the 500 handler; the environment feature reads no workflow storage. If no workflow is found, the delete repeats at most 10 times, then 409 `Concurrent update conflict`. Rejected: a pre-check (racy), a transaction with a lock (more code, same result), the environment service injecting workflow persistence (the earlier shape) | design.md, Refuse environment deletion by translating the foreign-key violation |
| Read consistency | The workflow body, its steps and their environment names come from one statement, so body, names and `ETag` share one snapshot. Names are not versioned and the `ETag` covers only the body and steps. A rename changes no workflow version or `updatedAt` (BR-15) | design.md, One joined query for workflow reads |
| Shared `If-Match` parsing | `io.featurix.http.IfMatchHeader`, which takes the caller's exception. A malformed value gives 412 before any lookup, even for an unknown id. `PreconditionFailedException(resource)` names only the resource in its 412 text. Rejected: copying the parser | design.md, Errors, exceptions and If-Match parsing |
| Error precedence (update) | Body validation 400, then unknown workflow 404, stale `If-Match` 412, unknown or repeated environment 400, duplicate name 409. A rejected update changes nothing | design.md, Validation split between Bean Validation and the service (Precedence on update) |
| Errors | Workflow exceptions extend `io.featurix.core.exception.FeaturixDomainException`. `FeaturixDomainException` and `PreconditionFailedException` live in `io.featurix.core.exception` (core). `WorkflowPreconditionFailedException` was removed; `PreconditionFailedException(resource)` covers workflows too. `DuplicateKeyException` is translated only around the workflow row save. Problem responses carry stable titles and no stack traces | design.md, Errors, exceptions and If-Match parsing |
| Sequence and name limits | One source, `io.featurix.core.workflow.WorkflowRules` (core): name 5 to 35 characters with the pattern, description up to 255, sequence two to ten. Request annotations, the `Workflow` record invariants and the database checks all use it | design.md, Validation split (single source) |
| API error mapping | `ApiExceptionHandler` only dispatches; `FieldErrors` and `InputErrors` hold the field rules; `ProblemFactory` takes the resource label. The request type, not the binding name, selects workflow or environment messages | design.md, API error mapping is split (review round) |
| Shared helpers | `io.featurix.http.ETag`, `io.featurix.common.Identifiers` (UUIDv7), `io.featurix.common.Timestamps.nowMicros(clock)`; both services and both controllers use them. Core exceptions are in `io.featurix.core.exception`; the helpers stay in `io.featurix.common` in featurix-api | design.md, Shared helpers |
| Environment update re-read | Each optimistic-concurrency retry re-reads the environment row (`Mono.defer`); kept after review, because a read-counting test requires it | design.md, Environment update re-reads on every retry (kept) |
| Authentication | None for workflows: no sign-in, no permission check, no default workflow | proposal.md, What Changes |
| Open point: rollback to the previous build | After this migration, the previous build's delete of an environment in use hits the new foreign key and returns 500 (`ApiExceptionHandler.java:252-257` maps unexpected errors to 500), not 409. Mitigation: the changeset rollback (drops both tables and every workflow), or delete the workflows first. This is a rollback risk | Open. design.md, Migration Plan; not tested |
| Open point: migration rollback untested | The rollback of `003-create-workflows` (`002-create-workflows.yaml`, lines 95-100) has no test. It was checked by reading only | Open. design.md, Migration Plan; tasks.md 1.1 |
| Open point: changeset count not asserted | `LiquibaseMigrationIT` asserts no changeset count, so an added or missing changeset would not fail the build. It asserts the environment column count and the seed rows only (`LiquibaseMigrationIT.java:64, 122, 132`) | Open. test-plan.md, Also required |
| Open point: zero-step workflow hidden from reads | Reads `INNER JOIN` `workflow_steps` (`WorkflowRepository.java:20-26`), so a workflow row with no steps is left out of the list, returns 404 on read, and still holds its name. The API cannot produce one, because validation requires 2 to 10 entries. Needs a decision: a database check, or a left join | Open. design.md, Database constraints (not DB-enforced) and One joined query |
| Code vs design: read order | `WorkflowRepository.java:34` orders `lower(w.name COLLATE "C"), w.id, s.position`. design.md (One joined query) now states the same order, with the identifier as tie-breaker. Aligned; no behaviour change | Closed |
| Oversized request body | design.md requires a 4xx for a body over 256 KB. The test asserts 400 to 499 only, so the exact status is not pinned (`WorkflowErrorIT`, test-plan.md) | Open, low risk |
| Open point: Java and database blank definitions | `Workflow` and the API use `String.isBlank()`; `ck_workflows_description` uses PostgreSQL `[:space:]`. The two may disagree on some Unicode whitespace. Not tested. A case the API accepts and the database refuses would surface as a 500 | Open. design.md, Database constraints (Consequence) and Risks |
| Open point: stale change artifacts | `test-plan.md` now names `tenStepSequenceIsAcceptedInOrder` and no `insertStep`. `interview.md` R4 still says "no maximum", kept as the historical answer given during the interview | Closed for test-plan.md; interview.md kept as a record |

## 7. Non-Functional Telemetry

| Metric | Value | Target or Observed | Build / host | Date |
| :-- | :-- | :-- | :-- | :-- |
| Workflow endpoints: latency and throughput | No measurement taken for this change | Neither recorded. The proposal's sub-second p95 on local hardware is a target, not stated here as a figure | n/a | 2026-12-27 |

## 8. Architecture Change Log

| Change | Date | Structural impact |
| :-- | :-- | :-- |
| workflow-api | 2026-12-27 | New workflow feature in all three modules. New tables `workflows` and `workflow_steps`, with a foreign key from steps to `environments` (changeset `003-create-workflows`). New `/api/v1/workflows` interface (5 operations). Shared `If-Match` parser in `io.featurix.http`. Environment delete returns 409 while a workflow uses the environment. No new container, external system or messaging |
| workflow-api (revision) | 2026-12-27 | Workflow reads join `workflows` and `workflow_steps` only; environment names come from a second read (`findAllById`). `FeaturixDomainException` and `PreconditionFailedException` moved to `io.featurix.core.exception` (core). No new container, interface or table |
| workflow-api (review fixes) | 2026-12-27 | Limits in `WorkflowRules` (two to ten steps); name and description CHECK constraints; one batch step insert; environment delete asks `WorkflowService` and recognises only the workflow step foreign key; `PreconditionFailedException` takes a resource label; error mapping split into `FieldErrors` and `InputErrors`; shared helpers `ETag`, `Identifiers`, `Timestamps` |
| workflow-api (join restored) | 2026-12-27 | Workflow reads join `environments` again, so each step carries its current name from the same statement; the second names read is removed. No new container, interface or table |
