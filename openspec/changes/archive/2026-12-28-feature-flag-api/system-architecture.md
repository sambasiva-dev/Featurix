# System architecture: feature-flag-api

Structural impact of this change, as built on 2026-12-28. Functional rules are in `docs/spec/feature-flags.md` (BR-35 to BR-54) and are not restated here. Decisions cite `design.md` by its D or F identifier. Test evidence is cited from `test-status.md` and `mutation-results.md`.

Invocation note: `openspec instructions system-architecture --change "feature-flag-api" --json` could not be run, because this session has no shell. The template is `openspec/schemas/sdlc-workflow/templates/design-living.md`, and the artifact's instruction text was followed from `schema.yaml`.

Verification basis: the code under `server/` was read directly. The full suite result recorded in `test-status.md` is 643 tests, 0 failures, 0 errors, 0 skipped. No performance figure has been measured (see section 7).

## 1. System Context (C1)

One new client capability. An API client can now define, list, retrieve and update feature flags over HTTP. No external system is added. The API stays unauthenticated, as for the other features; this is the accepted risk recorded in the proposal.

```mermaid
flowchart LR
    Client([API client]) -->|"feature flags over HTTP, unauthenticated"| Featurix["Featurix platform<br/>feature flags live"]
```

## 2. Containers (C2)

No new container and no new process. The change touches three existing containers.

| Container | Change |
| :-- | :-- |
| `featurix-api` process | New `/api/v1/features` endpoints; the workspace delete gains a 409 refusal. |
| PostgreSQL 16 | Two new tables, a new foreign key from each to `workspaces` (NO ACTION), and changesets 008 and 009. |
| Maven modules | `featurix-core` gains a compile dependency on Jackson 3 (`tools.jackson.core:jackson-databind`), the version the API codecs already use. No new module. |

## 3. Components (C3)

Live components added by this change. Dependencies point at the callee.

```mermaid
flowchart TD
    subgraph ApiModule ["featurix-api"]
        FCtrl["FeatureFlagController<br/>/api/v1/features"]
        FSvc["FeatureFlagService<br/>locks, checks, retry, TransactionalOperator"]
        FMapper["FeatureFlagMapper<br/>MapStruct"]
        FModels["FeatureFlagRequest, FeatureFlagResponse, StoredFeatureFlag"]
        WSvc["WorkspaceService.delete<br/>refusal path"]
    end
    subgraph PersistenceModule ["featurix-persistence"]
        FRepo["FeatureFlagRepository<br/>visible-name query, list and row reads"]
        FEnt["FeatureFlagEntity<br/>value held as driver Json"]
        FRow["FeatureFlagRow, VisibleFlag"]
        FShare["FeatureFlagShareWriter<br/>DELETE then INSERT"]
        FFk["FeatureFlagWorkspaceForeignKey<br/>owner and share refusal"]
        WsRepo["WorkspaceRepository<br/>findByNameLower, lockAllByIdIn"]
        FkShared["ForeignKeyViolation<br/>lives in workflow.repository"]
    end
    subgraph CoreModule ["featurix-core"]
        FFlag["FeatureFlag record"]
        FVal["FeatureFlagValue, FeatureFlagType<br/>per-type rules, compact JSON"]
        FCron["UnixCronExpression"]
        FRules["FeatureFlagRules<br/>name, description, share limits"]
        FErr["Feature flag exceptions<br/>incl. FeatureFlagNameClashException"]
        WInUse["WorkspaceInUseException<br/>carries flag names"]
    end
    FCtrl --> FSvc
    FCtrl --> FMapper
    FCtrl --> FModels
    FMapper --> FRow
    FSvc --> FRepo
    FSvc --> FShare
    FSvc --> WsRepo
    FSvc --> FEnt
    FSvc --> FFlag
    FSvc --> FVal
    FSvc --> FRules
    FSvc --> FErr
    WSvc -->|"namesUsingWorkspace after a refused delete"| FSvc
    WSvc -->|"recognises refusal only"| FFk
    WSvc --> WInUse
    FFk --> FkShared
    FRepo --> FEnt
    FRepo --> FRow
    FVal --> FRules
    FVal --> FCron
    FFlag --> FRules
```

Notes on the diagram:

- `FeatureFlagService` builds the `FeatureFlagEntity` with the driver's `Json` type. The driver type therefore reaches `featurix-api` (see section 5, Known gaps).
- No component is PLANNED in this change. Evaluation remains PLANNED in `docs/design/featurix-core.md`.
- `WorkspaceService` → `FeatureFlagService` is the only new feature-to-feature dependency. It runs in the delete refusal only, and there is no cycle.

## 4. Data Model (C4)

```mermaid
erDiagram
    WORKSPACES {
        uuid id PK "UUIDv7 from the application, no default"
    }
    FEATURE_FLAGS {
        uuid id PK "UUIDv7 from the application, no default"
        uuid workspace_id FK "not null, NO ACTION; owner"
        varchar name "not null, UNIQUE with workspace_id, CHECK ck_feature_flags_name"
        varchar description "not null, CHECK ck_feature_flags_description"
        varchar type "not null, CHECK ck_feature_flags_type, seven names"
        jsonb value "not null, CHECK ck_feature_flags_value, object only"
        boolean status "not null, default false"
        bigint version "not null, default 1"
        timestamptz created_at "not null"
        timestamptz updated_at "not null"
    }
    FEATURE_FLAG_SHARES {
        uuid feature_flag_id PK, FK "cascade from feature_flags"
        integer position PK "not null, CHECK ck_feature_flag_shares_position, zero or more"
        uuid workspace_id FK "not null, NO ACTION, UNIQUE with feature_flag_id, CHECK not Global"
    }
    WORKSPACES ||--o{ FEATURE_FLAGS : "owns, delete refused while referenced"
    WORKSPACES ||--o{ FEATURE_FLAG_SHARES : "shared into, delete refused while referenced"
    FEATURE_FLAGS ||--o{ FEATURE_FLAG_SHARES : "shared as, cascade from flag"
```

Storage facts as built (`004-create-feature-flags.yaml`):

- **Owned-name key.** `ux_feature_flags_workspace_name` is `UNIQUE (workspace_id, name)`. It is the database backstop for owned duplicates (D3). It is not a key over shared-in flags.
- **Shared-in clash.** No database key covers it. `FEATURE_FLAG_SHARES` has no column that names the owner, so the owner-not-in-list rule, the 50-entry cap and the visible-name rule are service checks (D5, D3, D9).
- **Join table.** `feature_flag_shares` is the join table. Its primary key `(feature_flag_id, position)` keeps the submitted order. `ux_feature_flag_shares_flag_workspace` refuses a repeat. `ix_feature_flag_shares_workspace` serves the shared-in lookup and the workspace foreign-key check.
- **Delete refusal.** Both foreign keys to `workspaces` are NO ACTION. The database therefore refuses a workspace delete while the workspace owns a flag or has a flag shared into it (D6).
- **Rollback.** Changeset 009 drops `feature_flag_shares`, then 008 drops `feature_flags`. Rollback deletes every flag and share (migration plan, D5).

## 5. Inventories

### Persistence

| Entity / table | Owner component | Notes |
| :-- | :-- | :-- |
| `feature_flags` | `featurix-persistence`: `FeatureFlagEntity`, `FeatureFlagRepository` | New. `@Version` on `version`; `value` is `jsonb`. Changeset 008. |
| `feature_flag_shares` | `featurix-persistence`: `FeatureFlagShareWriter` (no entity) | New join table, composite key, no `@Version`. Changeset 009. Written as DELETE then INSERT (section 6). |
| `workspaces` | existing `featurix-persistence` `WorkspaceRepository` | Unchanged schema. Gains two inbound NO ACTION foreign keys, and `findByNameLower` and `lockAllByIdIn` in the repository. |

### Interfaces

| Interface / endpoint | Method | Contract | Status |
| :-- | :-- | :-- | :-- |
| `/api/v1/features` | POST | 201 with `Location`, `ETag` `"1"`; 400, 409 (name clash, duplicate) | live, new |
| `/api/v1/features` | GET | 200 array ordered by name; `workspaceName` filter, default Global; 400 (`INVALID`, empty name); 404 (`UNKNOWN_WORKSPACE`, unknown name); no paging | live, new |
| `/api/v1/features/{featureId}` | GET | 200 with `ETag`; 400, 404 | live, new |
| `/api/v1/features/{featureId}` | PUT | Optional `If-Match`; 200 with `ETag` (incremented); 400, 404, 409, 412 | live, new |
| `/api/v1/features/{featureId}` | DELETE | 405 | live, new; deliberately not offered (`FeatureFlagDeleteIT`, contract test) |
| `/api/v1/workspaces/{workspaceId}` | DELETE | Adds 409 `workspace-in-use` while the workspace owns or has a flag shared into it; the detail names every such flag; a concurrent race retries 10 times, then a generic 409 `Concurrent update conflict` | live, changed |

Field-level codes in `errors[]` introduced here: `SHARED_WITH_OWNER`, `GLOBAL_NOT_SHAREABLE`, `DUPLICATE` and `INVALID_LENGTH` on `sharedWorkspaces`, and `UNKNOWN_WORKSPACE`. Empty `workspaceName` uses `INVALID`, which is an open item (section 5, Known gaps).

### Messaging

None. Unchanged.

## 6. Cross-Cutting Decisions

| Decision | Choice | Decided by |
| :-- | :-- | :-- |
| Name uniqueness (F1) | A workspace sees a flag it owns or has shared into it. Within each view a stored name appears once. Owned duplicates are refused by the composite key `(workspace_id, name)`. Shared-in clashes are refused by a service check under the workspace row locks. | feature-flag-api (design.md, D3 Name uniqueness: visible-name rule) |
| Owned-name database key | `UNIQUE (workspace_id, name)` as `ux_feature_flags_workspace_name`. The key is over owned rows only, so sharing takes no part in it. Rejected: a visibility table (copies membership and must be kept in sync); a database key over shares (needs a second table or a trigger). | feature-flag-api (design.md, D3, D5) |
| Shared-in clash check | Service check, one visible-name query per write, run after the locks and excluding the flag being written. Rejected: a check with no locks (two writers pass it); `SERIALIZABLE` (rejected for workspaces too). | feature-flag-api (design.md, D3, D4) |
| Concurrency and lock sets (D4) | Workspace rows `FOR NO KEY UPDATE`, in ascending id, taken before any check. Then the flag row is re-read and guarded by its version. Shares are written last. Lock order across the database: workspace rows ascending, then the flag row, then share rows. No path takes a flag row first. Rejected: `FOR UPDATE` on the flag row first; an advisory lock keyed by name. | feature-flag-api (design.md, D4) |
| Share write | `DELETE` of the flag's share rows, then one multi-row `INSERT`, in the caller's transaction, after the flag `save`. Not one statement: PostgreSQL checks a primary or unique key of the inserted rows against the table as it stood before the statement, so re-inserting a position or workspace the same statement deletes would fail (`FeatureFlagShareWriter`). A create with no shares writes no rows. | feature-flag-api (design.md, D5, D7 step 10) |
| JSONB storage codec (D2) | `FeatureFlagEntity.value` is the driver's `io.r2dbc.postgresql.codec.Json`, written with `Json.of(text)` from core's compact JSON, and read with `asString()`. There is no custom converter. Stored values are not re-validated on read. The binding is gated by `PIT-JSON-01`, which passed. Rejected: a `String` field with `CAST(:value AS jsonb)` (derived `save` cannot use it, and the update path needs `@Version`); a global `Converter` for `String` (affects every `String` column); a `text` column (the spec requires JSONB); a hand-written JSON parser. | feature-flag-api (design.md, D2) |
| Jackson 3 in core | `featurix-core` gains `jackson-databind` as a compile dependency, to hold one JSON model for every type rule (`FeatureFlagValue.of`). Rejected: typed records parsed in the mapper (splits validation across modules). | feature-flag-api (design.md, D2) |
| Cron validation | Hand-written `UnixCronExpression` in core, five fields, no new library. Rejected: `cron-utils` (a new dependency for this grammar); Spring's `CronExpression` (Spring is forbidden in core, and it takes six fields). | feature-flag-api (design.md, D10) |
| Workspace delete refusal (D6) | `DELETE` as before. On SQLSTATE 23503 for either flag constraint, `FeatureFlagService.namesUsingWorkspace` names the blocking flags (ordered by name). If none is found, the delete repeats: first attempt plus 10 retries, then a generic 409. Rejected: a usage check before delete (a write can commit in between); `WorkspaceService` reading flag tables directly. | feature-flag-api (design.md, D6, F4) |
| Update and If-Match (D7, F2, F3) | A malformed `If-Match` gives 412 before any lookup. Without `If-Match`, a stale version repeats the attempt, up to 10 retries, then 409 `Concurrent update conflict`. Each attempt is its own transaction. | feature-flag-api (design.md, D7) |
| Filter query (D8) | One statement: flags whose id is in the union of owned and shared-in flags for the workspace, left-joined to all their shares, ordered by `name COLLATE "C"`, then position. The mapper groups the flat rows by flag. Rejected: two statements (kept as a fallback if the joined plan is poor). | feature-flag-api (design.md, D8) |
| Authentication | None. Feature flag endpoints are unauthenticated, as for environments, workflows and workspaces. Accepted by the user; authentication is deferred. | feature-flag-api (proposal.md, accepted risk) |

## 7. Non-Functional Telemetry

No measured figure exists for this change. Every value below is a PROPOSED target, not an observed result. The performance-test artifact is authored but has not been run (its section 4 is `_pending_`).

| Metric | Value | Target or Observed | Build / host | Date |
| :-- | :-- | :-- | :-- | :-- |
| Feature flag list, 200 rows, filtered, p95 | _pending_ | TARGET < 150 ms (PROPOSED, not agreed) | not run | 2026-12-28 |
| Feature flag create, p95 | _pending_ | TARGET < 100 ms (PROPOSED, not agreed) | not run | 2026-12-28 |
| Feature flag update with share add (contended target), p95 | _pending_ | TARGET < 250 ms (PROPOSED, not agreed) | not run | 2026-12-28 |

## 8. Architecture Change Log

| Change | Date | Structural impact |
| :-- | :-- | :-- |
| feature-flag-api | 2026-12-28 | Adds `feature_flags` and `feature_flag_shares` (JSONB value, composite key, NO ACTION foreign keys to workspaces), `/api/v1/features`, a core Jackson 3 dependency, and a workspace delete refusal. |

## Known gaps

Each gap is open as built. None is hidden by the verification result.

1. **Unpaged list (performance-test).** `GET /api/v1/features` returns every visible flag with no paging. The performance-test artifact measures 200 rows only. Volumes of 1,000 and 10,000 flags are not measured. A keyset-paging change is recommended as a follow-up, and it needs the owner's approval because it changes the spec.
2. **256 KB body limit, location unconfirmed (S92, HTTP-42).** The spec says request bodies are limited to 256 KB. Searching `server/featurix-api/src/main` for a size limit (`max-in-memory`, `maxInMemorySize`, a codec setting) found none. `HTTP-42` asserts only that a body of about 300 KB gets a 4xx. The limit's location is not confirmed.
3. **R2DBC JSONB codec depends on the spike (D2, PIT-JSON-01).** The binding uses the driver's `Json` type directly, with no custom codec. The gate `PIT-JSON-01` passed. If the driver changes its `Json` handling, `FeatureFlagValueJsonIT` is the detector. The recorded fallback is a `String` field with custom insert and update statements, which would be a change of its own. The driver type also crosses into `featurix-api`, because `FeatureFlagService` builds the entity. This does not breach the standards, but it is recorded for review.
4. **Missing shared-in database backstop (PIT-KEY-01).** No database constraint refuses a shared-in clash. `FeatureFlagKeyIT` pins this gap as designed. A SQL writer that bypasses the service can break visible-name uniqueness. Race protection rests on the D4 locks, which are proved by `RACE-01` to `RACE-10` (passing) and by mutations (a), (b) and (c) (see `mutation-results.md`).
5. **Lock order depends on sorted row locking.** `lockAllByIdIn` uses `ORDER BY id ... FOR NO KEY UPDATE`. The ascending lock order depends on the locks being taken in sorted order. The evidence is `RACE-09` and mutation (c). Those tests are not a guarantee.
6. **Empty `workspaceName` code (S9).** The code is `INVALID`, pending the owner's decision. `SVC-39` and `HTTP-49` are partial until it is decided.
7. **Mutation (d) not detected by FIT-UNIQ-10.** `mutation-results.md` shows that FIT-UNIQ-10 does not reach the visible-name query. `PIT-VIS-03` detects mutation (d). The test is kept, not weakened.
8. **Retry exhaustion is a mechanism-only test (S76, W9).** `SVC-20`, `WS-09` and `WS-10` use stubs. The real race is covered by `RACE-06` and `RACE-07`.
9. **Rolling deploy window.** An older instance that deletes a workspace owning a flag gets an unmapped 23503 and answers 500. The window is the old instances' lifetime after the first flag exists. Deploy as one cut-over, or accept the window (design Risks).
10. **Cross-feature import (existing debt).** `ForeignKeyViolation` now has three users, and it still lives in `io.featurix.workflow.repository`. Moving it is a separate change.
11. **Shared-in lock contention.** Every write that changes a workspace's view serialises on that workspace row. This is not measured (performance-test, section 4).

## Ledger conflicts not resolved

- **Identifier collision between artifacts.** `proposal.md` numbers its accepted choices `D1` to `D3` and its round-7 decisions `F2` to `F6`. `design.md` numbers its design decisions `D1` to `D10`, and its `D3` is name uniqueness, not the proposal's accepted choices. The ledger cites design numbers qualified by `design.md`. The DELETE 405 choice is cited as "proposal.md, accepted choices", with no number. Neither file was edited, because this artifact must not change the proposal or design.
- **The living ledger has no per-decision identifier scheme.** Its `Decided by` column names the change and the `design.md` section, so the decision IDs above are carried in those labels. A future decision-level ID scheme would need its own change.
- **S92 and S9 remain open** (see Known gaps 2 and 6). The ledger records them as open, not as resolved.
