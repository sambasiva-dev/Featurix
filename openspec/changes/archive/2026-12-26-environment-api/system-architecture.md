# System Architecture: environment-api

Structural impact of this change only. It creates the first live code: a Maven reactor, three modules, one
table and five endpoints.

## 1. System Context (C1)

```mermaid
flowchart LR
    Client([API client]) -->|"manages environments over HTTP, unauthenticated"| Featurix["Featurix platform<br/>environment management live"]
    Auditor([Auditor]) -.->|"PLANNED: reviews change history"| Featurix
    App([Application using feature decisions]) -.->|"PLANNED: requests feature decisions"| Featurix
```

## 2. Containers (C2)

```mermaid
flowchart LR
    Client([API client]) -->|"HTTP /api/v1/environments, port 8080"| Api
    subgraph Jvm ["featurix-api process"]
        Api["featurix-api<br/>Spring WebFlux"]
        Persistence["featurix-persistence<br/>library"]
        Core["featurix-core<br/>library"]
        Api --> Persistence
        Api --> Core
    end
    Persistence -->|"R2DBC, request paths"| Db[("PostgreSQL 16")]
    Api -->|"JDBC, Liquibase at startup only"| Db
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
        Advice["ApiExceptionHandler, ProblemFactory, FieldError"]
        Json["WebJsonConfiguration"]
    end
    subgraph PersistenceModule ["featurix-persistence"]
        Repo["EnvironmentRepository"]
        Entity["EnvironmentEntity"]
        Changelog["Liquibase changelog"]
    end
    subgraph CoreModule ["featurix-core"]
        Domain["Environment"]
        Errors["FeaturixDomainException and subtypes"]
    end
    Ctrl --> Svc
    Ctrl --> Mapper
    Ctrl --> Models
    App -->|"provides Clock"| Svc
    Svc --> Repo
    Svc --> Mapper
    Svc --> Errors
    Mapper --> Entity
    Mapper --> Domain
    Repo --> Entity
    Advice --> Errors
    Json -->|"strict JSON codecs"| Ctrl
```

## 4. Data Model (C4)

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
```

## 5. Inventories

### Persistence

| Entity / table | Owner component | Notes |
| :-- | :-- | :-- |
| `environments` (added) | featurix-persistence | Unique constraint `ux_environments_name`. Changeset `001-create-environments`, rollback drops the table |
| Seed rows (added) | featurix-persistence | Changeset `002-seed-environments`: Dev, Test, Stage, Production; fixed UUIDv7 literals, version 1, `2026-12-26T00:00:00Z`. Rollback deletes by id. Edited in place before release: local databases that ran the earlier version must be recreated (checksum) |

### Interfaces

| Interface / endpoint | Method | Contract | Status |
| :-- | :-- | :-- | :-- |
| `/api/v1/environments` | GET | 200 array ordered by name | Live |
| `/api/v1/environments` | POST | 201 with `Location`, `ETag`; 400, 409 | Live |
| `/api/v1/environments/{environmentId}` | GET | 200 with `ETag`; 400, 404 | Live |
| `/api/v1/environments/{environmentId}` | PUT | Optional `If-Match`; 200 with `ETag`; 400, 404, 409, 412 | Live |
| `/api/v1/environments/{environmentId}` | DELETE | Optional `If-Match`; 204; 400, 404, 412 | Live |

A malformed `If-Match` is rejected with 412 before any lookup, so it returns 412 even for an unknown id.

### Messaging

None added or removed.

## 6. Cross-Cutting Decisions

Decisions revised or added during implementation. `design.md` records the concurrency, identifier, Liquibase and
stack-trace choices as built.

| Decision | Choice | Alternatives rejected | Decided by |
| :-- | :-- | :-- | :-- |
| Environment ids | UUIDv7 from `java-uuid-generator` 5.2.1 in `EnvironmentService`; no database default, manual SQL inserts supply `id` | PostgreSQL 18 `uuidv7()` (database upgrade), `pg_uuidv7` extension, hand-written SQL function, Java 26 `UUID.ofEpochMillis` (not in Java 25), random `UUID.randomUUID()` (not time-ordered) | User-approved change to environment-api |
| Optimistic concurrency | `@Version` on the entity; update is read, check `If-Match`, `save`; deletes are `removeById` / `deleteByIdAndVersion`. Lost race: 412 or 404 with `If-Match`, else up to 10 retries, then `ConcurrentEnvironmentUpdateException` -> 409 | Hand-written conditional SQL (earlier implementation: more persistence code); `delete(entity)` (ignores `@Version`) | User-approved change to environment-api |
| Duplicate-name translation | `EnvironmentService` maps `DuplicateKeyException` only | Translation in persistence of any `DataIntegrityViolationException`: mislabels other violations | User-approved change to environment-api |
| Timestamp precision | Service truncates to microseconds | Untruncated `Instant`: write response can differ from later reads | User-approved change to environment-api |
| Record mapping | MapStruct 1.7.0 interface, Spring component, unmapped target fails the build; processor configured in `featurix-api` | Hand-written static mapper (earlier implementation): field copies maintained by hand | User-approved change to environment-api |
| Liquibase wiring | Boot auto-configuration with `spring.liquibase.url/user/password` | Hand-written `SpringLiquibase` and `DataSource` beans: duplicates what Boot provides | environment-api apply |
| Stack-trace suppression | `spring.web.error.include-stacktrace: never` | `server.error.include-stacktrace`: removed in Boot 4 | environment-api apply |
| Framework status errors | `ResponseStatusException` keeps its status (404, 405, 406) as problem+json | Letting the catch-all handle them: turns client errors into 500 | environment-api apply |
| Scalar coercion | Non-text values for text fields fail with `INVALID_FORMAT` | Jackson default coercion: silently stores a number or boolean as text | environment-api apply |
| `spring-boot:run` from the root | Root POM skips it; `featurix-api` enables it | Running without `-am`: needs sibling modules installed first. No skip: the goal also runs on non-runnable modules | environment-api apply |
| Resolved stack | Spring Boot 4.2.1, Java release 25, Jackson 3, PostgreSQL 16 | Not a choice between options; records the resolved versions | environment-api apply |

## 7. Non-Functional Telemetry

| Metric | Value | Target or Observed | Build / host | Date |
| :-- | :-- | :-- | :-- | :-- |
| Java tests (49 unit, 47 integration) | 96 run, 0 failed, 0 skipped | Observed, from surefire and failsafe reports | 0.1.0-SNAPSHOT, local | 2026-12-26 |
| Playwright end-to-end | 12 of 12 passed | Observed, as reported by the apply session; not re-checked | local | 2026-12-26 |
| Java tests after UUIDv7 (50 unit, 47 integration) | 97 run, 0 failed, 0 skipped | Observed, from surefire and failsafe reports | 0.1.0-SNAPSHOT, local | 2026-12-26 |
| Playwright end-to-end after UUIDv7 | 12 of 12 passed on a fresh PostgreSQL 16 | Observed, as reported by the apply session; not re-checked | local | 2026-12-26 |
| Java tests after `@Version` (8 core, 12 persistence, 43 API unit, 31 API integration) | 94 run, 0 failed, 0 skipped | Observed, from surefire and failsafe reports | 0.1.0-SNAPSHOT, local | 2026-12-26 |
| Playwright end-to-end after `@Version` | 12 of 12 passed | Observed, as reported by the apply session; not re-checked | local | 2026-12-26 |
| Java tests after concurrent-update 409 (8 core, 12 persistence, 45 API unit, 31 API integration) | 96 run, 0 failed, 0 skipped | Observed, as reported by the apply session (API unit count matches surefire reports) | 0.1.0-SNAPSHOT, local | 2026-12-26 |
| Final pre-archive Java tests | 96 run, 0 failed, 0 skipped | Observed, as reported by the apply session | 0.1.0-SNAPSHOT, local | 2026-12-26 |
| Final pre-archive Playwright end-to-end | 12 of 12 passed | Observed, as reported by the apply session; not re-checked | local | 2026-12-26 |
| Environment count | tens to low hundreds | TARGET (sizing assumption, unmeasured) | none | 2026-12-26 |
| Request rate | a few per minute | TARGET (sizing assumption, unmeasured) | none | 2026-12-26 |
| Latency | no SLO; not measured | Pending | none | 2026-12-26 |

## 8. Architecture Change Log

| Change | Date | Structural impact |
| :-- | :-- | :-- |
| environment-api | 2026-12-26 | First live modules (core, persistence, api), `environments` table, five `/api/v1/environments` endpoints |

