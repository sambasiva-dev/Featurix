# System Architecture: user-access-control

> Structural impact of this change only. The living ledger (`docs/design.md` and `docs/design/*`) carries the merged map. Everything drawn solid exists in code; nothing here is planned except what is labelled PLANNED. Artifact Plan: `system-architecture` is **Include**; Review Depth is `escalated` (auth, persistence, public contract, production configuration), as the proposal already states, so no plan amendment is needed.

## 1. System Context (C1)

Stored roles now decide who may write; the identity provider still only proves who the caller is. The boundary and external systems are unchanged.

```mermaid
flowchart LR
    Client([API client]) -->|"reads, and writes allowed by stored roles, HTTP, bearer token"| Featurix["Featurix platform"]
    Admin([Administrator or bootstrap token]) -->|"manages users, assignments, roles, environments, workflows"| Featurix
    Client -->|"obtains a token, OAuth2 client credentials"| Idp(["Identity provider<br/>real provider not yet chosen, mock in dev and test"])
    Featurix -->|"fetches signing keys, JWKS over HTTP"| Idp
```

## 2. Containers (C2)

No new container, broker or datastore. The API process gains an authorization layer inside `featurix-api`, and PostgreSQL gains two tables and a flag column.

```mermaid
flowchart LR
    Client([API client]) -->|"HTTP /api/v1, bearer token"| Api
    subgraph Jvm ["featurix-api process"]
        Api["featurix-api<br/>WebFlux API, security chain, access managers, create-guard filter"]
        Persistence["featurix-persistence<br/>R2DBC repositories, Liquibase 001 to 007"]
        Core["featurix-core<br/>domain models, pure access rules"]
        Api --> Persistence
        Api --> Core
    end
    Api -->|"JWKS over HTTP, cached"| Idp["Identity provider<br/>mock in dev and test"]
    Persistence -->|"R2DBC: one access query per guarded request"| Db[("PostgreSQL 16<br/>users, user_role_assignments, feature_flags.environment_id")]
    Api -->|"JDBC, Liquibase at startup only"| Db
```

## 3. Components (C3)

```mermaid
flowchart TD
    subgraph ApiSec ["featurix-api io.featurix.security"]
        Chain["SecurityConfiguration<br/>chain rules, filter registration"]
        AdminMgr["AdministrationAccessManager"]
        UserMgr["UserReadAccessManager"]
        FlagMgr["FlagUpdateAccessManager"]
        Guard["FlagCreateGuardFilter<br/>POST /features only, 256 KB buffer"]
        Auth["AccessAuthorizer<br/>bootstrap check, identity claim, loadProfile"]
        Denial["Denial, ProblemAccessDeniedHandler, FailureReason<br/>NOT_AN_ADMINISTRATOR, USER_NOT_REGISTERED, MISSING_GRANT"]
        Fail["AccessCheckFailedException, AccessCheckFailureHandler<br/>500 problem+json, fail closed"]
        Props["SecurityProperties<br/>identityClaim required, bootstrapRole"]
    end
    subgraph ApiUser ["featurix-api io.featurix.user"]
        UCtl["UserController<br/>/api/v1/users"]
        USvc["UserService<br/>TransactionalOperator, row locks"]
    end
    subgraph Pers ["featurix-persistence"]
        URepo["UserRepository<br/>findAccessRows(identity)"]
        UWriter["UserWriter, AssignmentWriter, AssignmentForeignKey"]
        FRepo["FeatureFlagRepository<br/>findEnvironmentIdById, environment join, name lists"]
        FEnvFk["FeatureFlagEnvironmentForeignKey"]
    end
    subgraph CoreM ["featurix-core"]
        Rules["AccessRules, AccessProfile, AccessDecision, DenialReason<br/>io.featurix.core.access"]
        UDom["User, UserAssignment, UserRules, user exceptions<br/>io.featurix.core.user"]
        FFlag["FeatureFlag environmentId<br/>UnknownFeatureFlagEnvironmentException, FeatureFlagEnvironmentChangeException"]
        EnvIn["EnvironmentInUseException<br/>workflow and flag names"]
    end
    Chain --> AdminMgr
    Chain --> UserMgr
    Chain --> FlagMgr
    Chain --> Guard
    AdminMgr --> Auth
    UserMgr --> Auth
    FlagMgr --> Auth
    Guard --> Auth
    Auth -->|"only caller"| URepo
    Auth -->|"flag update only"| FRepo
    Auth --> Rules
    AdminMgr --> Denial
    UserMgr --> Denial
    FlagMgr --> Denial
    Guard --> Denial
    AdminMgr --> Fail
    Props --> Auth
    UCtl --> USvc
    USvc --> URepo
    USvc --> UWriter
    USvc --> UDom
    Chain -->|"authorised requests"| UCtl
```

## 4. Data Model (C4)

```mermaid
erDiagram
    USERS {
        uuid id PK "UUIDv7 from the application"
        varchar identity UK "max 255, CHECK ck_users_identity not blank, exact match, ux_users_identity"
        timestamptz created_at "not null"
        timestamptz updated_at "not null"
    }
    USER_ROLE_ASSIGNMENTS {
        uuid user_id PK, FK "cascade from users"
        uuid role_id PK, FK "cascade from roles, indexed"
        uuid environment_id PK, FK "cascade from environments, indexed"
    }
    USERS ||--o{ USER_ROLE_ASSIGNMENTS : "assigned, deleted with user"
    ROLES ||--o{ USER_ROLE_ASSIGNMENTS : "held as, deleted with role"
    ENVIRONMENTS ||--o{ USER_ROLE_ASSIGNMENTS : "scoped to, deleted with environment"
    FEATURE_FLAGS {
        uuid id PK
        uuid environment_id FK "NEW: not null, NO ACTION, ix_feature_flags_environment"
        varchar name "unique with workspace_id and environment_id: ux_feature_flags_workspace_env_name"
    }
    ENVIRONMENTS ||--o{ FEATURE_FLAGS : "flag lives in, delete refused while used"
```

## 5. Inventories

### Persistence
| Entity / table | Owner component | Notes |
| :-- | :-- | :-- |
| `users` (NEW) | featurix-persistence `io.featurix.user` | Changeset `015-create-users` in `006-create-users.yaml`. No `version` column, no ETag. Rollback 016 then 015 drops every user and assignment |
| `user_role_assignments` (NEW) | featurix-persistence `io.featurix.user` | Changeset `016-create-user-role-assignments`. PK of all three columns; three FKs `ON DELETE CASCADE`; indexes on `role_id` and `environment_id` |
| `feature_flags` (CHANGED) | featurix-persistence `io.featurix.featureflag` | Changeset `017-place-feature-flags-in-environments` in `007-feature-flag-environment.yaml`: `environment_id` NOT NULL, FK `fk_feature_flags_environment` `NO ACTION`, index; key `ux_feature_flags_workspace_name` REMOVED, replaced by `ux_feature_flags_workspace_env_name`. Existing flags placed in seeded `Dev`; atomic, halts with nothing changed if flags exist and `Dev` is absent |

### Interfaces
| Interface / endpoint | Method | Contract | Status |
| :-- | :-- | :-- | :-- |
| `/api/v1/users` | POST | Administrator only; 201 `Location`, no `ETag`; 400, 409 duplicate identity | live (new) |
| `/api/v1/users`, `/api/v1/users/{userId}`, `/api/v1/users/{userId}/assignments` | GET | Administrator or `Manage-Workspace` on any environment, else 403 (before 404); no paging | live (new) |
| `/api/v1/users/{userId}` | DELETE | Administrator only; 204, assignments cascade | live (new) |
| `/api/v1/users/{userId}/assignments/{roleId}/environments/{environmentId}` | PUT, DELETE | Administrator only; 200 user body, idempotent; 404 unknown user, role or environment | live (new) |
| `/api/v1/features` | POST | `environmentId` required; non-administrator needs `Manage-Flag` on it, checked by `FlagCreateGuardFilter` before body binding; 400 `UNKNOWN_ENVIRONMENT`; 403 | live (changed, BREAKING) |
| `/api/v1/features/{id}` | PUT | `environmentId` required, immutable (400 `ENVIRONMENT_IMMUTABLE`); `Edit-Flag` or `Manage-Flag` on the flag's environment, else 403 | live (changed, BREAKING) |
| `/api/v1/roles/**`, `/environments/**`, `/workflows/**` | POST, PUT, DELETE | Administrator only (was: roles needed `featurix-admin`, others any token); 403 problem+json | live (changed, BREAKING) |
| `/api/v1/environments/{id}` | DELETE | 409 also when flags use the environment, naming `NAME (Workspace)` | live (changed) |
| `/api/v1/workspaces/{id}` | DELETE | 409 text now names flags as `NAME (Environment)` | live (changed) |
| `/api/v1/workspaces` writes | POST, PUT, DELETE | Unchanged: any valid token (gated later by `workspace-teams`) | live |

### Messaging
| Channel / topic | Direction | Payload | Consumer |
| :-- | :-- | :-- | :-- |
| none | n/a | n/a | n/a |

## 6. Cross-Cutting Decisions

| Decision | Choice | Decided by |
| :-- | :-- | :-- |
| Authorization source | Stored roles, assignments and grants decide writes. Bootstrap role value in the configured roles claim acts as Admin always, with no query. Admin is the fixed role id `RoleRules.ADMIN_ID` and is organization-wide. Replaces the `featurix-admin` authority constant | user-access-control (design.md, One AccessAuthorizer; Effective rights and the administrator) |
| Where rules live | Pure rules in core (`AccessRules`); one SQL row query in persistence; `AccessAuthorizer` (concrete) plus three thin managers and one filter in api. Rejected: method security, an authorizer interface, rules in SQL | user-access-control (design.md, One AccessAuthorizer) |
| Per-request lookup | One indexed statement per guarded write or user read; no cache; `AccessAuthorizer.loadProfile` is the only call site, so a cache can wrap it later. Latency not measured | user-access-control (design.md, Per-request lookup) |
| Fail closed | Every manager and the filter end in `defaultIfEmpty(deny)`; a lookup error is a 500 problem+json via `AccessCheckFailureHandler`, never an allow. Basis: Spring Security 7.2.1 allows a manager that returns empty | user-access-control (design.md, Every manager and the filter fail closed; Spike results) |
| Create guard | `FlagCreateGuardFilter` buffers a non-administrator's body (256 KB), reads `environmentId` only, replays the bytes; administrators are never buffered. Rejected: `@RequestBody Mono<JsonNode>` (codec rejects `text/plain` with 400 first) | user-access-control (design.md Q27) |
| Check order | 401, then 403, then validation or 404; a non-administrator learns nothing of existence | user-access-control (design.md, Goals) |
| Denial reasons | `NOT_AN_ADMINISTRATOR`, `USER_NOT_REGISTERED`, `MISSING_GRANT`, carried in an exchange attribute (`Denial`) to `ProblemAccessDeniedHandler`; logs carry request id, method, path, reason, never token or identity | user-access-control (design.md, Denial reasons and logging) |
| Identity mapping | `featurix.security.identity-claim` required, no default, start-up fails without it; exact, case-sensitive match against `users.identity`. `featurix.security.bootstrap-role` default `featurix-admin` | user-access-control (design.md, Configuration and start-up validation; proposal Q14) |
| Assignment concurrency | User row `FOR NO KEY UPDATE`, role then environment `FOR KEY SHARE`, `INSERT ... ON CONFLICT DO NOTHING`; parents never locked after assignment rows. Reasoned, not measured | user-access-control (design.md, Concurrency of assignment writes) |
| Flag environment | Immutable after create; uniqueness per workspace and environment; environment delete refused by FK `NO ACTION` and mapped to 409 | user-access-control (design.md, Flag environment inside the existing flag flow; Data model) |
| Users API has no ETag | No `version` column; `If-Match` not read | user-access-control (design.md, API surface for users) |
| Open items | Real IdP claim shape unconfirmed; TLS undecided; expected user count unknown; caching and assignment audit deferred (Q17) | proposal.md; config.yaml |

## 7. Non-Functional Telemetry

| Metric | Value | Target or Observed | Build / host | Date |
| :-- | :-- | :-- | :-- | :-- |
| Java tests after user-access-control (251 core, 89 persistence, 366 API unit, 458 API integration) | 1,164 run, 0 failed | Observed (figures from tasks.md 12.4; `./mvnw verify` result reported by the apply session) | 0.1.0-SNAPSHOT, local, Testcontainers `postgres:16-alpine` | 2026-12-30 |
| Access lookup cost per guarded write or user read | one indexed statement (reasoned from the query plan shape) | TARGET, not measured; performance-test sets the baseline | none | 2026-12-30 |
| Guarded write latency with the lookup, p95 | _pending_ | TARGET, no value agreed; not run | none | 2026-12-30 |
| Registered users | unknown | TARGET (sizing open question 1; user list is unpaged) | none | 2026-12-30 |

## 8. Architecture Change Log

| Change | Date | Structural impact |
| :-- | :-- | :-- |
| user-access-control | 2026-12-30 | Adds `users` and `user_role_assignments`, `feature_flags.environment_id`, `/api/v1/users`, an authorization layer in `io.featurix.security` and pure rules in core `io.featurix.core.access` |
