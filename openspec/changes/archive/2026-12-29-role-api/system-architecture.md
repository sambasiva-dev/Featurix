# Living Architecture Specification — role-api (structural impact of this change only)

> Status: delivered. Everything this change adds is live and drawn solid; it was verified against the code under `server/` (changelog `005-create-roles.yaml`, `RoleService`, both controllers, the repositories, the core `role` package and `application.yml`). Source: `design.md` of this change, corrected where the built code differs (see the end of section 6).

## 1. System Context (C1)

The system boundary and actors do not change. The existing unauthenticated API client gains role management, which is defined and recorded but not enforced.

```mermaid
flowchart LR
    Client([API client]) -->|"manages environments, workflows, workspaces and feature flags over HTTP, unauthenticated"| Featurix["Featurix platform"]
    Client -->|"defines roles and per-environment responsibilities over HTTP, recorded only, not enforced"| Featurix
    Featurix -.->|"PLANNED: enforcement of roles needs JWT and user assignment, a later change"| Enforce(["Access enforcement - PLANNED"])
```

## 2. Containers (C2)

No new container, datastore or protocol. Two new endpoint families are served by the existing `featurix-api` process, and one Liquibase file is added to the existing changelog.

```mermaid
flowchart LR
    Client([API client]) -->|"HTTP /api/v1/roles and /api/v1/responsibilities, port 8080"| Api
    Client -->|"HTTP existing /api/v1 endpoints"| Api
    subgraph Jvm ["featurix-api process"]
        Api["featurix-api<br/>Spring WebFlux REST API"]
        Persistence["featurix-persistence<br/>R2DBC repositories + Liquibase changelog"]
        Core["featurix-core<br/>Domain models"]
        Api --> Persistence
        Api --> Core
    end
    Persistence -->|"R2DBC, request paths"| Db[("PostgreSQL 16")]
    Api -->|"JDBC, Liquibase at startup only; changelog 005-create-roles"| Db
```

## 3. Components (C3)

Only the role slice and its single touch on existing code are shown. All nodes are live.

```mermaid
flowchart TD
    subgraph ApiModule ["featurix-api"]
        RCtrl["RoleController<br/>/api/v1/roles: CRUD, grant add and remove"]
        RespCtrl["ResponsibilityController<br/>/api/v1/responsibilities, static read-only list"]
        RSvc["RoleService<br/>TransactionalOperator, lock order, retry, Admin rules"]
        RMapper["RoleMapper and role models<br/>RoleRequest, RoleResponse, GrantResponse, GrantEnvironmentResponse, ResponsibilityResponse"]
        Advice["ApiExceptionHandler<br/>extended with role mappings"]
        ESvc["EnvironmentService<br/>unchanged"]
    end
    subgraph PersistenceModule ["featurix-persistence"]
        RRepo["RoleRepository, RoleEntity, RoleGrantRow<br/>joined reads, lockById, row-count deletes"]
        RWriter["RoleGrantWriter, RoleGrantInsert<br/>ON CONFLICT DO NOTHING, rows affected"]
        RFk["RoleGrantForeignKey<br/>recognises environment failure on a grant insert"]
        ERepo["EnvironmentRepository<br/>existing, adds lockAll"]
        Changelog["005-create-roles.yaml<br/>changesets 010 to 014"]
    end
    subgraph CoreModule ["featurix-core"]
        RDomain["Responsibility, Role, RoleGrant, RoleRules<br/>implication, effective grants, Admin id, default views"]
        RErrs["Role exceptions<br/>incl. Admin protection and unknown responsibility"]
    end
    RCtrl --> RSvc
    RCtrl --> RMapper
    RespCtrl --> RDomain
    RSvc --> RRepo
    RSvc --> RWriter
    RSvc -->|"lockAllByIdIn, lockAll before a grant write"| ERepo
    RSvc -->|"recognises environment failure only"| RFk
    RSvc --> RDomain
    RSvc --> RErrs
    RMapper --> RDomain
    Advice --> RErrs
    ESvc --> ERepo
```

`EnvironmentService` has no new dependency and no changed code: the environment delete removes grants through the database foreign key, not through a service call. `Changelog` is not linked, as in the living C3 diagram.

## 4. Data Model (C4)

Two new tables. `environments` is unchanged.

```mermaid
erDiagram
    ROLES {
        uuid id PK "UUIDv7 from the application, no default; six seeded roles have pinned ids; Admin has a fixed id"
        varchar name "3 to 35 characters, not null, CHECK ck_roles_name (A-Z a-z 0-9 hyphen), unique ignoring case via lower(name COLLATE C) index"
        varchar description "max 255, not null, CHECK ck_roles_description (not blank)"
        bigint version "not null, default 1"
        timestamptz created_at "not null"
        timestamptz updated_at "not null"
    }
    ROLE_GRANTS {
        uuid role_id PK, FK "cascade from roles"
        varchar responsibility PK "max 32, CHECK ck_role_grants_responsibility (eight names)"
        uuid environment_id PK, FK "cascade from environments, indexed"
    }
    ENVIRONMENTS {
        uuid id PK "unchanged"
    }
    ROLES ||--o{ ROLE_GRANTS : "holds explicit grants, deleted with role"
    ENVIRONMENTS ||--o{ ROLE_GRANTS : "granted on, grants deleted with environment"
```

## 5. Inventories

### Persistence
| Entity / table | Owner component | Notes |
| :-- | :-- | :-- |
| `roles` (changeset `010-create-roles`) | featurix-persistence | `@Version` entity (`RoleEntity`); unique index `ux_roles_name_lower`; CHECKs `ck_roles_name`, `ck_roles_description`; seeded by `012` with six roles at version 1 and timestamp `2026-12-29T00:00:00Z`; `BEFORE UPDATE OR DELETE` trigger `trg_roles_guard_admin` (`014`, SQLSTATE 23001) guards the Admin row (delete, id change, name other than exactly `Admin`) |
| `role_grants` (changeset `011-create-role-grants`) | featurix-persistence | Composite primary key `pk_role_grants (role_id, responsibility, environment_id)`; `fk_role_grants_role` and `fk_role_grants_environment`, both `ON DELETE CASCADE`; index `ix_role_grants_environment`; CHECK of the eight names; no entity (written by `RoleGrantWriter`); seeded by `013` (96 default views and 39 further grants) |
| `environments` | featurix-persistence | Unchanged table. Gains an inbound cascade foreign key; `EnvironmentRepository` gains `lockAll()` (`FOR KEY SHARE`, ascending id) |

### Interfaces
| Interface / endpoint | Method | Contract | Status |
| :-- | :-- | :-- | :-- |
| `/api/v1/responsibilities` | GET | 200 array of `{name, implies}`, eight entries; other methods 405 | live |
| `/api/v1/roles` | GET | 200 array ordered by name ignoring case, unpaged | live |
| `/api/v1/roles` | POST | 201, `Location`, `ETag "1"`; 400, 409; body `{name, description}` only | live |
| `/api/v1/roles/{roleId}` | GET | 200 with `ETag`; 400, 404 | live |
| `/api/v1/roles/{roleId}` | PUT | Optional `If-Match`; 200; 400, 404, 409 (Admin name, duplicate, concurrent update), 412 | live |
| `/api/v1/roles/{roleId}` | DELETE | Optional `If-Match`; 204; 400, 404, 409 (Admin), 412 | live |
| `/api/v1/roles/{roleId}/grants/{responsibility}/environments/{environmentId}` | PUT | No body; optional `If-Match`; 200 role body; idempotent; 400, 404 (role, responsibility or environment), 412 | live |
| `/api/v1/roles/{roleId}/grants/{responsibility}/environments/{environmentId}` | DELETE | Optional `If-Match`; 200 role body; idempotent; 400, 404, 409 (Admin), 412 | live |
| `/api/v1/environments/{environmentId}` | DELETE | Existing responses unchanged; now also removes the environment's grants by cascade | live |

### Messaging
| Channel / topic | Direction | Payload | Consumer |
| :-- | :-- | :-- | :-- |
| None | n/a | n/a | n/a |

## 6. Cross-Cutting Decisions

| Decision | Choice | Decided by |
| :-- | :-- | :-- |
| Implication logic | `Responsibility` enum and `Role.effectiveGrants()` in `featurix-core`, framework-free; only explicit grants are stored; implications are direct and flat | role-api (design.md, Responsibilities and implication logic) |
| Role name uniqueness | Unique index on `lower(name COLLATE "C")` plus an ASCII CHECK, so the comparison is exact; no read-before-write | role-api (design.md, Case-insensitive name uniqueness) |
| Grant cascade | Both foreign keys of `role_grants` are `ON DELETE CASCADE`; environment delete code is unchanged. A delete refused by `fk_workflow_steps_environment` aborts the statement, so no grant is removed | role-api (design.md, Environment delete cascades; Role delete cascades) |
| Grant-versus-environment-delete lock order | Grant add: role row `FOR NO KEY UPDATE`, then the environment row `FOR KEY SHARE` (`lockAllByIdIn`; create-role takes `lockAll`, ascending id), then the grant row. Environment delete takes the environment row, then cascades to grant rows. Role delete takes the role row, then grant rows. No path takes grant rows first, so there is no wait cycle: reasoned from lock modes, not measured. `RoleEnvironmentCollisionIT` asserts the allowed outcomes (delete 204 with add 200 or 404, no dangling grant); it does not prove deadlock freedom. The delete either waits and cascades the new grant away, or commits first and the add returns 404; a violation of `fk_role_grants_environment` is also mapped to 404 | role-api (design.md, Race ends in 404 or a clean cascade) |
| Role version | Grant add and remove write through rows affected: zero rows is a no-op that leaves `ETag` and `updatedAt`; one row saves the locked role through `@Version`. The version tracks the explicit `grants` array, not only `effectiveGrants` | role-api (design.md, The role version moves only when the stored grant rows change) |
| Admin protection | Service enforces the spec's error order; trigger `trg_roles_guard_admin` backs the `roles` row only (not mapped; a database refusal would reach the 500 handler). Admin id `fb7de667-1ce0-42a8-9cf3-1f6b48bde174` is written in four places that must stay equal: core `RoleRules.ADMIN_ID`, changesets `012`, `013`, `014`; `RoleMigrationIT` checks them | role-api (design.md, Admin is protected) |
| Seeding | Pinned ids of the four seeded environments, set-based `INSERT ... SELECT`, `HALT` precondition; never a lookup by name | role-api (design.md, Seeding references environments by pinned id) |
| Grant storage and reads | No grant entity; `RoleGrantWriter` over `DatabaseClient`; one joined statement reads role, grants and current environment names, so a rename writes no role row | role-api (design.md, Grants have no entity) |
| Unknown responsibility | Path bound as text and parsed in the service: 404, case-sensitive | role-api (design.md, Unknown responsibility is a 404) |
| Request size | `spring.codec.max-in-memory-size: 256KB` in `application.yml` (equals the framework default; global). An oversize body returns 413 `application/problem+json` through the existing handlers; no extra mapping was needed (observed 2026-12-29, `RoleErrorIT` asserts a 4xx problem) | role-api (design.md, 256 KB limit) |
| Seed-mutating test reset | `SeededMutationIT` subclasses restore the seed before every test through `SeedReset.restore`: Liquibase `dropAll` then `update` while the pooled R2DBC connections stay open | role-api (test harness) |
| Auth | Unchanged: none. Roles are defined and recorded, nothing enforces them | role-api (proposal.md, No enforcement) |
| Known gap: no trigger on `role_grants` | A trigger would block the specified environment cascade, so refusing the loss of Admin grants is service-only; a direct SQL writer can delete an Admin grant. Pinned by `RoleDatabaseRulesIT.databaseAllowsDeletingAnAdminGrant` | role-api (design.md, Admin is protected; Risks) |

Differences from design.md found while verifying against the code: (1) the 256 KB status is now known, 413 problem+json, and no handler was added; (2) the foreign key recogniser is a class, `RoleGrantForeignKey`, in `featurix-persistence`; (3) `RoleGrantInsert` is the record passed to `RoleGrantWriter.insertAll`, and the writer methods return `Mono<Long>`; (4) `RoleGrant` carries `environmentName` as well as the id; (5) the role response models are `RoleResponse`, `GrantResponse`, `GrantEnvironmentResponse` and `ResponsibilityResponse`. None changes a decision.

## 7. Non-Functional Telemetry

No performance test is in this change (proposal Artifact Plan: low-volume administration, no latency target). No latency or throughput figure exists and none is claimed. Lock-order deadlock freedom is reasoned, not measured.

| Metric | Value | Target or Observed | Build / host | Date |
| :-- | :-- | :-- | :-- | :-- |
| Seeded data size | Six roles, 135 seeded grant rows | Observed by design (counts from changesets 012 and 013), not measured at runtime | n/a | 2026-12-29 |
| Role list latency | not measured | none set | n/a | 2026-12-29 |

## 8. Architecture Change Log

| Change | Date | Structural impact |
| :-- | :-- | :-- |
| role-api | 2026-12-29 | `roles` and `role_grants` (grants cascade from roles and environments), core role model, `/api/v1/roles` and `/api/v1/responsibilities`; environment delete cascades grants; 256KB codec limit pinned |
