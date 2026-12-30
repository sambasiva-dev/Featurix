# System Architecture: workspace-teams

> Structural impact of this change only, as built. The merged, living map is `docs/design.md` and `docs/design/`. Solid boxes exist in code; nothing in this change is left PLANNED except what is marked so. Where the build departs from `design.md` of this change, this file describes what was built (see "Departures from design.md").

Artifact Plan: `system-architecture` is **Include**; Review Depth `escalated` (auth, persistence schema, public contract). No trigger beyond those the proposal named was found.

## 1. System Context (C1)

No new actor, external system or boundary. The one edge that changes is the text on the administrator and client edges: workspace writes are now gated, and a workspace carries a team.

```mermaid
flowchart LR
    Client([API client]) -->|"reads everything, writes flags and teams where a stored grant allows, bearer token required"| Featurix["Featurix platform"]
    Admin([Administrator or bootstrap token]) -->|"registers users, assigns roles, writes environments, workflows, workspaces and workspace teams"| Featurix
    Client -->|"obtains a token, OAuth2 client credentials"| Idp(["Identity provider<br/>real provider not yet chosen, mock in dev and test"])
    Featurix -->|"fetches signing keys, JWKS over HTTP"| Idp
```

## 2. Containers (C2)

No container, port, protocol or datastore is added. One table is added to the existing PostgreSQL 16 database and one Liquibase changeset (018) runs at start-up. The API process gains a second request-body guard filter and two chain managers; they run inside `featurix-api`.

```mermaid
flowchart LR
    Client([API client]) -->|"HTTP /api/v1/**, port 8080, bearer token required; now including /workspaces/{id}/team"| Api
    subgraph Jvm ["featurix-api process"]
        Api["featurix-api<br/>security chain, access managers, flag-create and flag-update guard filters, team API"]
        Persistence["featurix-persistence<br/>R2DBC repositories + Liquibase changelog 001 to 008"]
        Core["featurix-core<br/>domain models, access rules, team rules"]
        Api --> Persistence
        Api --> Core
    end
    Persistence -->|"R2DBC, one access statement per guarded request, direct plus team rows"| Db[("PostgreSQL 16<br/>+ workspace_team_assignments")]
    Api -->|"JDBC, Liquibase at startup only"| Db
```

## 3. Components (C3)

Only the components this change adds, changes or removes. `UserReadAccessManager` is reused unchanged in behaviour for the team `GET`.

```mermaid
flowchart TD
    Req([Request with bearer token]) --> Chain["SecurityConfiguration<br/>SecurityWebFilterChain, MODIFIED"]
    subgraph Security ["io.featurix.security"]
        Chain -->|"POST, DELETE workspaces, and unmapped write methods under workspaces"| WsWrite["WorkspaceWriteAccessManager<br/>NEW"]
        Chain -->|"PUT workspace, every non-GET team route"| WsEdit["WorkspaceEditAccessManager<br/>NEW"]
        Chain -->|"GET users, GET team"| UserRead["UserReadAccessManager<br/>reused"]
        Chain -->|"writes on roles, users, environments, workflows"| AdminMgr["AdministrationAccessManager<br/>unchanged"]
        Chain -->|"after AUTHORIZATION: POST features"| CreateF["FlagCreateGuardFilter<br/>MODIFIED, reads workspaceId too"]
        Chain -->|"after AUTHORIZATION: PUT features by id"| UpdateF["FlagUpdateGuardFilter<br/>NEW, replaces FlagUpdateAccessManager"]
        CreateF --> Buf["BufferedJsonBody<br/>NEW, shared buffering, parse, replay"]
        UpdateF --> Buf
        WsWrite --> Auth["AccessAuthorizer<br/>MODIFIED"]
        WsEdit --> Auth
        UserRead --> Auth
        AdminMgr --> Auth
        CreateF --> Auth
        UpdateF --> Auth
    end
    Auth -->|"loadProfile, the only caller of findAccessRows"| URepo["UserRepository<br/>findAccessRows now UNION ALL direct and team; lockSharedById NEW"]
    Auth -->|"placement(flagId): environment and owner"| FRepo["FeatureFlagRepository<br/>findPlacementById NEW, FlagPlacement NEW"]
    Auth -->|"profile to decision"| Rules["AccessRules, AccessProfile<br/>MODIFIED, featurix-core"]
    CreateF -->|"AccessRules.flagWrite, no authorizer call"| Rules
    UpdateF -->|"flagWriteSomewhere, flagWrite, permitsThroughTeam, flagUpdateTarget"| Rules
    Chain -->|"allowed team routes"| TeamCtl["WorkspaceTeamController<br/>NEW"]
    subgraph TeamApi ["io.featurix.team in featurix-api"]
        TeamCtl --> TeamSvc["WorkspaceTeamService<br/>NEW, TransactionalOperator, lock order"]
        TeamCtl --> TeamMap["TeamMapper, TeamResponse, TeamAssignmentResponse, TeamUserResponse<br/>NEW"]
    end
    TeamSvc -->|"requireAssignable"| TeamRules["TeamRules, TeamAssignment, WorkspaceTeam, AdminNotAssignableToTeamException<br/>NEW, featurix-core"]
    TeamSvc --> TeamRepo["TeamRepository<br/>NEW, one joined read"]
    TeamSvc --> TeamWriter["TeamAssignmentWriter<br/>NEW, INSERT ON CONFLICT DO NOTHING, DELETE"]
    TeamSvc -->|"FOR KEY SHARE locks, workspace then user then role then environment"| ParentRepos["WorkspaceRepository.lockSharedById NEW<br/>UserRepository.lockSharedById NEW<br/>RoleRepository.lockSharedById<br/>EnvironmentRepository.lockAllByIdIn"]
    TeamSvc -->|"23503 backstop to 404"| TeamFk["TeamAssignmentForeignKey<br/>NEW, on ForeignKeyViolation"]
    TeamRepo --> TeamTbl[("workspace_team_assignments<br/>NEW")]
    TeamWriter --> TeamTbl
    URepo --> TeamTbl
```

Removed from the previous map: `FlagUpdateAccessManager`, `AccessAuthorizer.flagUpdate`, `FeatureFlagRepository.findEnvironmentIdById`, and the chain rule `PUT /api/v1/features/{id}`. `WorkspaceController`, `WorkspaceService`, `FeatureFlagService` and the `ETag` of a workspace are unchanged; `WorkspaceService.delete` still maps 23503 on the flag keys only, and the team cascade foreign key never raises 23503.

## 4. Data Model (C4)

```mermaid
erDiagram
    WORKSPACE_TEAM_ASSIGNMENTS {
        uuid workspace_id PK, FK "cascade from workspaces"
        uuid user_id PK, FK "cascade from users, indexed"
        uuid role_id PK, FK "cascade from roles, indexed; CHECK role_id is not the Admin id"
        uuid environment_id PK, FK "cascade from environments, indexed"
    }
    WORKSPACES ||--o{ WORKSPACE_TEAM_ASSIGNMENTS : "team of, deleted with workspace"
    USERS ||--o{ WORKSPACE_TEAM_ASSIGNMENTS : "member, deleted with user"
    ROLES ||--o{ WORKSPACE_TEAM_ASSIGNMENTS : "held as, deleted with role"
    ENVIRONMENTS ||--o{ WORKSPACE_TEAM_ASSIGNMENTS : "scoped to, deleted with environment"
```

The team has no row, no id, no name: a workspace's team is the set of its rows, and a workspace with none has an empty team. No existing table changes and no data migration runs.

## 5. Inventories

### Persistence

| Entity / table | Owner component | Notes |
| :-- | :-- | :-- |
| `workspace_team_assignments` (NEW) | featurix-persistence, `io.featurix.team` | Changelog `008-create-workspace-team-assignments.yaml`, one changeset `018-create-workspace-team-assignments`, included last in `db.changelog-master.yaml`. Primary key `pk_workspace_team_assignments` over all four columns. FKs `fk_workspace_team_assignments_workspace`, `_user`, `_role`, `_environment`, all `ON DELETE CASCADE`. Indexes `ix_workspace_team_assignments_user`, `_role`, `_environment` (the key already leads with `workspace_id`). CHECK `ck_workspace_team_assignments_not_admin` (`role_id <> 'fb7de667-1ce0-42a8-9cf3-1f6b48bde174'`, the fixed `RoleRules.ADMIN_ID`; a fifth place that id is written). Rollback drops the table and every team assignment. No table removed |
| `UserRepository.findAccessRows` (CHANGED) | featurix-persistence | Still one statement and still the only access query. Now `UNION ALL`: the direct branch as before (`NULL::uuid AS workspace_id`) and a team branch (`users JOIN workspace_team_assignments LEFT JOIN role_grants` on the row's own role and environment). `AccessRow` gains a nullable `workspaceId`; the four-argument constructor remains. Exact `WHERE identity = :identity` kept |
| `FeatureFlagRepository.findPlacementById` (NEW), `FlagPlacement(environmentId, workspaceId)` (NEW) | featurix-persistence | `SELECT environment_id, workspace_id FROM feature_flags WHERE id = :id`; owner column only, the shares table is never read. **Removed:** `findEnvironmentIdById` |
| `lockSharedById` (NEW on `WorkspaceRepository` and `UserRepository`; existing on `RoleRepository`) | featurix-persistence | `FOR KEY SHARE`. The user variant is new in this change; `UserRepository.lockById` (`FOR NO KEY UPDATE`) is unchanged and still used by user-assignment writes |
| `TeamRepository`, `TeamRow`, `TeamAssignmentWriter`, `TeamAssignmentForeignKey` (NEW) | featurix-persistence, `io.featurix.team` | Joined read of one team ordered `lower(u.identity COLLATE "C")`, user id, `lower(r.name COLLATE "C")`, environment name; writer `INSERT ... ON CONFLICT DO NOTHING` and exact-row `DELETE`, each returning rows affected; recogniser of the four team FK names over the shared `ForeignKeyViolation` |

### Interfaces

| Interface / endpoint | Method | Contract | Status |
| :-- | :-- | :-- | :-- |
| `/api/v1/workspaces/{workspaceId}/team` | GET | 200 `{workspaceId, assignments[{user{id,identity}, role{id,name}, environment{id,name}}]}`, no `ETag`; 403 unless administrator or `Manage-Workspace` held directly on any environment (a team-only manager is refused); 404 unknown workspace; 400 malformed id | NEW, live |
| `/api/v1/workspaces/{workspaceId}/team` | POST, PUT, PATCH, DELETE | No handler: 405 for an administrator, 403 for everyone else (chain decides first) | NEW, live |
| `/api/v1/workspaces/{workspaceId}/team/assignments/{userId}/{roleId}/environments/{environmentId}` | PUT | 200 with the team body, idempotent; 403 unless administrator, direct `Manage-Workspace`, or `Manage-Workspace` through that workspace's team; 404 for an unknown workspace, user, role or environment (checked before the `Admin` rule); 409 `Admin`; 400 malformed id | NEW, live |
| same | DELETE | 200 with the team body, idempotent, no `Admin` check; 403, 404, 400 as above | NEW, live |
| `/api/v1/workspaces` | POST | 201 as before; **BREAKING** now 403 unless administrator or direct `Manage-Workspace` on any environment | CHANGED |
| `/api/v1/workspaces/{workspaceId}` | PUT | 200 as before; **BREAKING** now 403 unless the same rule, or `Manage-Workspace` through that workspace's team | CHANGED |
| `/api/v1/workspaces/{workspaceId}` | DELETE | 204 as before; **BREAKING** now 403 unless administrator or direct `Manage-Workspace` (a team grant does not count); 409 for flags only, never for the team | CHANGED |
| `/api/v1/features` | POST | Body unchanged; also allowed on `Manage-Flag` through the body's `workspaceId` team; missing or malformed `workspaceId` denies a team-only caller only | CHANGED |
| `/api/v1/features/{featureId}` | PUT | Body unchanged; allowed on `Edit-Flag` direct, or through the stored owner's team and, if the body names another workspace, that workspace's team too; a team-only caller's unusable body is 403, not 400 | CHANGED |
| `FlagUpdateAccessManager`, chain rule `PUT /api/v1/features/{id}` | n/a | Replaced by `FlagUpdateGuardFilter` | REMOVED |

### Messaging

| Channel / topic | Direction | Payload | Consumer |
| :-- | :-- | :-- | :-- |
| none | n/a | n/a | n/a |

## 6. Cross-Cutting Decisions

| Decision | Choice | Decided by |
| :-- | :-- | :-- |
| Team storage | One table keyed by workspace, no team row or id; cleanup by database cascade; `CHECK` keeps `Admin` out. Rejected: a `workspace_teams` table (second identity, data migration); `workspace_id` on `user_role_assignments` (every rule must filter it, one omission counts a team grant org-wide); application-level delete (non-atomic) | workspace-teams (design.md, One table keyed by workspace) |
| Team grants in the profile | `AccessProfile.teamAssignments` is a separate list; `isAdministrator`, `permits`, `permitsOnAnyEnvironment` and `mayReadUsers` read `assignments` only, so a team grant cannot count where it must not. One statement per request is kept (`UNION ALL`). Rejected: a second workspace-parameterised query; `workspaceId` on `AssignedRole` | workspace-teams (design.md, Team grants are a separate list) |
| Workspace gate | Two chain managers: `WorkspaceWriteAccessManager` (create, delete, unmapped write methods) and `WorkspaceEditAccessManager` (`PUT` workspace, every team write); team `GET` reuses `UserReadAccessManager`. Denial reasons stay `USER_NOT_REGISTERED` and `MISSING_GRANT`. Rejected: one manager with a mode; method security; default-deny for every unlisted write; an existence lookup in the manager | workspace-teams (design.md, Workspace writes and team routes) |
| Flag update guard | `FlagUpdateGuardFilter` (a `WebFilter` after `AUTHORIZATION`, `PUT /api/v1/features/{one segment}`) decides from the profile, then one `AccessAuthorizer.placement` read, and buffers the body only for a caller whose right is through the owner's team alone. Direct holders, administrators and bootstrap pass unbuffered. Fail closed: an unusable body or `workspaceId` is 403. Rejected: keep the manager and add a filter (two profile loads); check in `FeatureFlagService` (order broken); buffer every non-administrator | workspace-teams (design.md, Flag create and update learn the flag's workspace) |
| Shared buffering | Package-private `BufferedJsonBody` (content type, 256 KB `DataBufferUtils.join`, lenient parse, canonical-UUID field read, replay) used by both filters; no interface or registry | workspace-teams (design.md, same decision) |
| Owner move | A flag update that changes `workspaceId` needs the update right on the flag's environment in the target workspace too; the stored owner always decides, shares never do | workspace-teams (interview Round 3 Q8; design.md) |
| Team lock order | Add and remove, one transaction: `FOR KEY SHARE` on workspace, user, role, environment in that order (absent: 404), then `Admin` refusal (409), then the insert. Parent deletes take their own row lock and cascade. Reasoned from lock modes, not measured. Rejected: `NO KEY UPDATE` on the workspace (serialises flag writers); `SERIALIZABLE` | workspace-teams (design.md, lock order) |
| Read asymmetry | `GET /team` keeps the user-read rule, so a team-only manager is 403 on it but sees their own team in write responses. Accepted by the owner. Rejected: widening the read (a third, workspace-aware read manager) | workspace-teams (design.md, The read asymmetry, decided) |
| Route coverage | `RouteCoverageIT` no longer exempts workspace routes; classes are administrator-only, flag, workspace-write, workspace-edit, plus a list of guarded reads; an unclassified write mapping fails the build | workspace-teams (design.md, Route-coverage test) |

## 7. Non-Functional Telemetry

| Metric | Value | Target or Observed | Build / host | Date |
| :-- | :-- | :-- | :-- | :-- |
| Java tests after workspace-teams (260 core, 101 persistence, 392 API unit, 494 API integration) | 1,247 run, 0 failed, 0 skipped | Observed (figures from workspace-teams tasks.md 12.5, reported by the apply session; not re-run here) | 0.1.0-SNAPSHOT, local, Testcontainers `postgres:16-alpine` | 2026-12-30 |
| Playwright end-to-end after the workspace gate (existing specs) | 84 of 84 passed default project, 69 of 69 passed fresh project | Observed (figures from tasks.md 12.4; the new `workspace-teams.spec.ts` is not part of that count) | local | 2026-12-30 |
| Access lookup per guarded request, now with team rows | one indexed statement, a second `UNION ALL` branch, rows bounded by assignments times eight responsibilities | TARGET (reasoned, not measured) | none | 2026-12-30 |
| Team-only flag update: body buffered up to 256 KB and parsed twice | not measured | Pending | none | 2026-12-30 |
| Workspace write or team route latency, p95 | _pending_ | TARGET, no value agreed; `performance-test.md` has scripts, not run | none | 2026-12-30 |
| Users per workspace team, number of workspaces (unpaged team read) | unknown | TARGET (sizing open question, owner Sambasiva Reddy) | none | 2026-12-30 |

## 8. Architecture Change Log

| Change | Date | Structural impact |
| :-- | :-- | :-- |
| workspace-teams | 2026-12-30 | Adds `workspace_team_assignments` (changeset 018), team routes, workspace write gate managers, `FlagUpdateGuardFilter` and `BufferedJsonBody`; removes `FlagUpdateAccessManager` |

## Departures from design.md

What was built differs from `design.md` in three places; the code is the reference.

- **`FlagUpdateAccessManager` and `AccessAuthorizer.flagUpdate` were replaced by `FlagUpdateGuardFilter` plus `AccessAuthorizer.placement`.** `placement(UUID)` wraps `FeatureFlagRepository.findPlacementById` and maps a repository error to `AccessCheckFailedException`; the filter calls `authorizer.profile(jwt)` (a public method, which `loadProfile` backs) and `authorizer.isBootstrap(jwt)` directly. The authorizer surface the update filter uses is `isBootstrap`, `profile` and `placement`; no update-specific decision method remains on `AccessAuthorizer`, and the update decision is taken in the filter through core `AccessRules`.
- **No `AccessAuthorizer.flagCreate` exists.** `FlagCreateGuardFilter` parses `environmentId` and `workspaceId` and calls `AccessRules.flagWrite(profile, MANAGE_FLAG, environment, workspace)` itself. `AccessAuthorizer.flagWrite(token, responsibility, environment)` (three arguments, direct only) remains and is not used by either filter.
- **The team-only branch of the update filter was built in one step.** Tasks 8.1 and 8.2 landed together: there was no interim fail-closed placeholder, so the team-only branch (owner-team check, buffering through `BufferedJsonBody`, `flagUpdateTarget`, replay) is real code.

Smaller differences: `UserRepository.lockSharedById` (`FOR KEY SHARE`) was added for the team write path, where design.md reused user locking; `TeamRepository`, the writer and `TeamRow` are `@Component`s over `DatabaseClient` in the persistence module's `io.featurix.team`, while `WorkspaceTeamService` in the API depends on them directly; a UUID in the update or create body is accepted only in canonical dashed text (the 32-hex form is read as unusable).

## Known gaps and residual risks

- **Residual deadlock risk, as stated in design.md.** Two deletes whose cascades reach the same `workspace_team_assignments` rows in different orders (a user delete against a role delete, for example) could in principle deadlock; PostgreSQL would abort one with 40P01 and the client would see a 500. The spec constrains only add-versus-delete collisions. It is stated, not claimed impossible, and not tested: `WorkspaceTeamCollisionIT` asserts allowed outcomes for add against a parent delete (latch-raced, 10 rounds per parent) and does not show deadlock freedom. The blocked-lock variant of that test was not written.
- **Check-to-write window on flag update.** The owner is read once; a concurrent move by another caller between the placement read and this caller's write is the same "request past its check may finish" window as stage 1. Not mitigated; `If-Match` still detects a changed flag.
- **Team-only manager sees their own team's identities** in team write responses while `GET /team` is 403. Accepted by the owner.
- **Privilege escalation inside a team is possible by design:** a team-only manager can assign any non-`Admin` role to anyone in their own workspace's team. `Admin` is blocked in the service and by the database CHECK.
- **Buffering on the update path** (team-only callers, up to 256 KB). Buffer release is argued from code and tested for the main outcomes; the pooled-allocator leak check (`WST-B-04`) and the full release-count matrix were not written.
- **Cost not measured.** Team rows are loaded for every non-bootstrap profile load, including routes that cannot use them; no cache (stage 1 Q17); performance scripts exist but have not been run.
- **Rolling deploy:** the gate and the table ship together; an older instance would serve open workspace writes and ignore team rows, so deploy without a rolling overlap. Roll the image back before rolling the changeset back.
- **Carried over, unchanged:** real identity provider and claim shape, and transport security, both open (owner Sambasiva Reddy).
