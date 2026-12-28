# Living Architecture Specification: change `workspace-api`

> Structural impact of this change only, read from the code as built. Live means it exists in code. Nothing in this
> change is PLANNED. The living ledger is `docs/design.md` and `docs/design/`; this file is the per-change record merged
> into it. The test suite was not run by the author of this file (no shell was available), so test results are not
> claimed here.

## 1. System Context (C1)

Delta: workspaces become a third managed resource on the same unauthenticated HTTP API. No new external actor. The
engineer, auditor and application actors stay PLANNED as before; feature toggles, which workspaces only prepare for,
stay PLANNED.

## 2. Containers (C2)

Delta: no new container. `featurix-api` gains the `/api/v1/workspaces` endpoints. PostgreSQL gains the `workspaces`
table, a foreign key from it to `workflows`, a CHECK on the Global name, and a guard trigger.

Module dependencies after the change (`server/`): `featurix-api` depends on `featurix-core` and `featurix-persistence`;
`featurix-persistence` depends on `featurix-core` at test scope only (the migration tests compare seeded ids with core
constants); `featurix-core` depends on nothing Featurix. The graph is acyclic.

## 3. Components (C3)

Delta. Every node here exists in code.

```mermaid
flowchart TD
    subgraph ApiModule ["featurix-api"]
        WSpCtrl["WorkspaceController"]
        WSpSvc["WorkspaceService<br/>precedence, transaction, retry, Global rule"]
        WSpMapper["WorkspaceMapper<br/>MapStruct"]
        WSvc["WorkflowService<br/>delete asks WorkspaceService for names"]
    end
    subgraph PersistenceModule ["featurix-persistence"]
        WsRepo["WorkspaceRepository<br/>joined reads, row-count deletes"]
        WsFk["WorkspaceDefaultWorkflowForeignKey"]
        WRepo["WorkflowRepository<br/>lockById"]
        FkShared["ForeignKeyViolation<br/>shared check"]
    end
    subgraph CoreModule ["featurix-core"]
        WsRules["WorkspaceRules<br/>limits, GLOBAL_ID, reserved name"]
        WsDomain["Workspace, DefaultWorkflow<br/>workspace exceptions"]
        InUse["WorkflowInUseException"]
    end
    Db[("PostgreSQL<br/>workspaces, guard trigger, CHECKs")]
    WSpCtrl --> WSpSvc
    WSpCtrl --> WSpMapper
    WSpMapper --> WsDomain
    WSpSvc -->|"lockById, then save"| WRepo
    WSpSvc --> WsRepo
    WSpSvc --> WsRules
    WSpSvc --> WsDomain
    WSvc -->|"namesUsingWorkflow when delete refused"| WSpSvc
    WSvc -->|"recognises default-workflow failure"| WsFk
    WSvc --> InUse
    WsFk --> FkShared
    WsRepo -->|"R2DBC"| Db
    WRepo -->|"R2DBC"| Db
```

No PLANNED component is added by this change.

## 4. Data Model (C4)

Delta: one table, and one new edge from `workflows`.

```mermaid
erDiagram
    WORKFLOWS ||--o{ WORKSPACES : "default of, delete refused while referenced"
    WORKSPACES {
        uuid id PK "Global has a fixed id"
        varchar name "5 to 35 characters, unique ignoring case, Global reserved"
        varchar description "max 255, not blank"
        uuid default_workflow_id FK "not null, NO ACTION, indexed"
        bigint version "not null, default 1"
        timestamptz created_at "not null"
        timestamptz updated_at "not null"
    }
```

The Global guard (CHECK `ck_workspaces_global_name` and trigger `trg_workspaces_guard_global`) is a database object and is
not drawn in the ER diagram. Seeds: `Standard Release` and `Global`, both at version 1 with timestamp
`2026-12-28T00:00:00Z`.

## 5. Inventories

### Persistence

| Entity / table | Owner component | Notes |
| :-- | :-- | :-- |
| `workspaces` | featurix-persistence (`WorkspaceEntity`, `WorkspaceRepository`) | Live, new. FK `fk_workspaces_default_workflow` NO ACTION; unique `ux_workspaces_name_lower`; CHECKs `ck_workspaces_name`, `ck_workspaces_description`, `ck_workspaces_global_name`; trigger `trg_workspaces_guard_global` |
| `Standard Release` workflow and its four steps | Liquibase changeset `005-seed-standard-release-workflow` | Live, seed. Steps reference the seeded Dev, Test, Stage and Production environments |
| `Global` workspace row | Liquibase changeset `006-seed-global-workspace` | Live, seed. Default workflow is `Standard Release` |
| `environments` (seeded four rows) | unchanged | Now referenced through `workflow_steps`, so the existing environment delete guard refuses them |

Removed: nothing.

### Interfaces

| Endpoint | Method | Contract | Status |
| :-- | :-- | :-- | :-- |
| `/api/v1/workspaces` | GET | 200 array ordered by name ignoring case, no paging | live |
| `/api/v1/workspaces` | POST | 201 with `Location`, `ETag`; 400 (incl. `UNKNOWN_WORKFLOW`), 409 (reserved name, duplicate) | live |
| `/api/v1/workspaces/{workspaceId}` | GET | 200 with `ETag`; 400, 404 | live |
| `/api/v1/workspaces/{workspaceId}` | PUT | Optional `If-Match`; 200 with `ETag`; 400, 404, 409, 412 | live |
| `/api/v1/workspaces/{workspaceId}` | DELETE | Optional `If-Match`; 204; 400, 404, 409 (Global), 412 | live |
| `/api/v1/workflows/{workflowId}` | DELETE | Changed: adds 409 `workflow-in-use` and 409 concurrent update conflict | live |

Removed: nothing. The workflow DELETE row is updated in place: the endpoint is still live with a wider response set, so
no superseded row goes to history.

### Messaging

None.

## 6. Cross-Cutting Decisions

| Decision | Choice | Decided by |
| :-- | :-- | :-- |
| Default workflow reference | `NOT NULL` FK, `ON DELETE NO ACTION`. Rejected: `RESTRICT` (SQLSTATE 23001 would miss the 23503 recogniser), `SET NULL`, a default-workflow fallback, `CASCADE` | workspace-api design.md, Table `workspaces` and the foreign key |
| Global identity | Fixed UUID `01a2b0c4-5b00-7001-9c42-2b6e8d14f0a7` in core, CHECK, seed and trigger; name `Global`, reserved ignoring ASCII case. Rejected: an `is_global` column, application-only protection | workspace-api design.md, Global is a fixed UUID, guarded in the database |
| Lock order | Workflow row before workspace row wherever both are taken. The default workflow is locked `FOR KEY SHARE` in the workspace save; workflow delete reacts to the foreign key. Rejected: a usage check before delete, `SERIALIZABLE`, table or advisory locks | workspace-api design.md, Workspace save locks its default workflow; Deadlock reasoning |
| Retry | Workspace update without `If-Match`: up to 10 retries after the first attempt, 11 transactions, then 409. Workflow delete on a released blocker: same bound | workspace-api design.md, Error precedence; tasks 5.6 and 6.1 |
| Error precedence | Order of checks inside one transaction: body, `If-Match` shape, find, stale tag, default workflow, Global name, reserved name, save | workspace-api design.md, Error precedence |
| Rule source | `WorkspaceRules` in core holds its own copies of the five workflow limits, on purpose. Rejected: a shared base or reading `WorkflowRules` | workspace-api design.md, Package and module placement |
| Migration halts | Changeset 005 halts before any change if a workflow named `Standard Release` (any case) exists or a seeded environment is missing | workspace-api design.md, Changelog 003 |
| Test reset | `TRUNCATE workspaces, workflows, environments CASCADE`, the only reset that bypasses the Global trigger; test support only | workspace-api design.md, Test fixtures |

## 7. Non-Functional Telemetry

No figure was measured for this change, so no row was appended. The proposal excludes the performance test. The
concurrency behaviour is reasoned from lock modes and is pending confirmation by the concurrency integration tests
(workspace save against workflow delete in both orders, and a mixed-operations run). Those have not been run by this
artifact.

## 8. Architecture Change Log

Row for `docs/history/design-change-log.md`, not written by this artifact because that file is under `docs/history/`:

`workspace-api: adds the workspaces table (FK to workflows, guarded Global row) and seeds Standard Release; workflow delete now refused while in use.`

## Review notes (beyond the template)

### Layering check (`openspec/standards.md`, Structure and layering)

- `featurix-core`: the only non-JDK import in its main sources is `org.jspecify` (in `Environment.java`; the workspace
  package has none). No Spring, WebFlux, persistence or Featurix import. Holds (checked by grep on the main sources).
- `featurix-persistence`: no `io.featurix.core`, `io.featurix.api` or starter import in its main sources. Its only
  business-looking code is the SQL in changesets, which is the conflict noted below.
- `featurix-api`: calls core and persistence only. `WorkspaceService` calls `WorkflowRepository.lockById` (persistence)
  and `WorkflowService` calls `WorkspaceService.namesUsingWorkflow`, not the workspace table. No cycle between the two
  services. The controller's annotations show routes and `ETag` only; I did not read its body in full.
- Blocking or JDBC on request paths: I read `WorkspaceService` and `WorkspaceRepository` in full and found R2DBC and
  `Mono` / `Flux` only, no `.block()`. Other workspace files were not read for this.

### Conflict with the standards text (needs a decision, not resolved here)

`standards.md` says `featurix-persistence` MUST NOT contain business rules, and lists that as an automatic CRITICAL. The
Global protection is a business rule, and it lives in two database objects in changeset 004 and 007 (the CHECK and the
trigger), as well as in `WorkspaceRules`. The design chose the database objects as a backstop for any writer. The
existing `ck_workflows_name` and `ck_workflows_description` CHECKs are the same kind of object and were accepted under
workflow-api, so this is a precedent, not a new kind of rule. The choice is between: accepting database invariants as
data integrity and amending the standard to say so, or dropping the database Global objects and relying on the service
alone. This artifact records it and does not pick a side.

### Divergences from design.md

1. Retry count wording. Design.md says "retry up to 10 times". The code (`Retry.max(10)`, in both `WorkspaceService.update`
   and `WorkflowService.delete`) makes 11 attempts (one plus 10 retries). tasks.md says 11 transactions, which matches the
   code. The ledger records 11 attempts. No code change needed; the design wording was ambiguous.
2. `ForeignKeyViolation` location. Design.md allowed "`io.featurix.workflow.repository` or a shared package beside it".
   It was built in the workflow package and `WorkspaceDefaultWorkflowForeignKey` imports it. That is a cross-feature
   import inside persistence and is not a standards violation. Recommend moving it to a neutral package in a follow-up.
3. Lock-order wording. Design.md and tasks say "workflow row, then workspace row, the same order everywhere". Workspace
   delete and the Global guard take only the workspace row, so there is nothing to order. The ledger states the rule
   for paths that take two locks. No deadlock cycle is introduced, by reading the code.
4. Global identifier. Design.md calls `GLOBAL_ID` "proposed". The code, the changesets and the design value now agree on
   `01a2b0c4-5b00-7001-9c42-2b6e8d14f0a7`. The design wording is stale; the value is not changed.
5. Standard Release identifier. Design.md left it to implementation. Built as `01a2b0c4-5b00-7fd4-b857-804c0e29542d`.
   Consistent with the design; recorded in the ledger.

### Pre-existing ledger corrections made while editing

- `featurix-persistence.md`: the workflow read statement was described as joining `workflows` and `workflow_steps`
  only, and its names as read by a second query. `WorkflowRepository.JOINED_SELECT` joins `environments` too. Corrected.
- `featurix-persistence.md` says the module depends on no other Featurix module. True for main sources; its pom declares
  `featurix-core` at test scope. Recorded.

### Ledger files changed

- `docs/design.md` (index): C1 and C2 labels now include workspaces.
- `docs/design/components.md`: C3 diagram adds the workspace components, edges, and the `ForeignKeyViolation` share.
- `docs/design/data-model.md`: fourth table, the FK from `workflows`, and the guard objects.
- `docs/design/featurix-api.md`: interfaces table (five workspace endpoints; workflow DELETE row updated), flow notes,
  field codes, handler wiring, decisions.
- `docs/design/featurix-persistence.md`: interfaces, the `workspaces` table, changelog 003, decisions, and the corrected
  workflow read statement.
- `docs/design/featurix-core.md`: workspace records, rules, exceptions and `WorkflowInUseException`.
- `docs/design/platform.md`: auth and error-mapping rows updated; cross-cutting rows added for the workspace lock, lock
  order, Global guard, test reset and seeded data.

### Ledger files retired

None. No inventory row was removed by this change. Nothing was moved to `docs/history/`.

### Not done, and why

- The change-log row (section 8 above) was not written to `docs/history/design-change-log.md`, and `docs/history/` was not
  opened, per the ledger rule. The row text is above. `ledger-merge-check` will report a missing row until someone adds
  it.
- No code, test, commit or push. The `openspec instructions` command was not run (no shell); the template and the
  artifact instruction were read from `openspec/schemas/sdlc-workflow/` and `schema.yaml` directly.
- The test suite, the Mermaid rendering and the concurrency tests were not run. The diagrams were checked by reading
  bracket, quote and subgraph balance only.
