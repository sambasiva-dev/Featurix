# Design

## Context

Featurix has no application code, POMs, or Maven wrapper yet; `docs/design.md` marks every container PLANNED. See `proposal.md` for motivation and `specs/environments/spec.md` for behaviour. This change creates the first runnable slice: the Maven multi-module build, the Environment CRUD API under `/api/v1/environments` (matching `docs/api/featurix.openapi.yaml`), R2DBC persistence, Liquibase schema + seed, and the unit/integration test harness.

Constraints that shape the approach:

- **Module layout:** the user-confirmed layout places the three Maven modules under `server/` (`server/featurix-core`, `server/featurix-persistence`, `server/featurix-api`). The parent aggregator POM and Maven wrapper live at the repository root. `featurix-spring-boot-starter` and `featurix-dashboard` are deferred. `openspec/config.yaml` and `openspec/standards.md` use these `server/featurix-*` paths.
- **Standards:** package root `io.featurix`, feature packages inside each module, allowed call direction (api -> core and persistence; persistence -> core), no business rules in persistence, no Spring/WebFlux/persistence in core, Reactor non-blocking on request paths, constructor injection, records where they fit, SLF4J, typed exceptions mapped to RFC 7807.
- **Stack:** Java 25+, Spring Boot 4.2+, WebFlux, Spring Data R2DBC, Liquibase, PostgreSQL 16 (`docker-compose.yml` maps host port 5433 -> container 5432).
- **Auth deferred:** endpoints are unauthenticated; no Spring Security dependency is added in this change.
- **Concurrency in scope:** numeric version backing quoted-decimal `ETag` / optional `If-Match` with 412 on mismatch; propagated anywhere the client must reload.

## Goals / Non-Goals

**Goals:**

- A buildable, runnable `featurix-api` Spring Boot application backed by PostgreSQL, with Liquibase owning schema and seed data.
- Exact adherence to the Environment OpenAPI contract and the spec scenarios, including validation, malformed-request handling, RFC 7807 errors, ETag/If-Match, ordering, and seeded defaults.
- Clean layering so later features (features, pipelines, audit) extend the same module and package conventions.
- A repeatable test harness: JUnit 5 + Mockito unit tests (no infrastructure), Testcontainers + Spring Boot Test integration/contract tests tagged `@Tag("integration")`, wired so `mvn verify` runs both.

**Non-Goals:**

- No service/transport abstraction beyond what this change needs (no `EnvironmentStore` interface with one implementation, no generic CRUD base class).
- No authentication/authorization, audit records, events, caching, pagination, or ETag on list responses.
- No shared kernel beyond the environment domain record and typed exceptions; other features add their own.
- No dashboard, starter module, or `server/` refactor of unrelated paths.

## Decisions

### Decision: Parent aggregator at repo root, modules under `server/`
- **Choice:** root `pom.xml` (packaging `pom`, `<modules>` pointing to `server/featurix-core`, `server/featurix-persistence`, `server/featurix-api`), Maven wrapper (`mvnw`, `.mvn/wrapper`) at root. Spring Boot BOM via `spring-boot-starter-parent` or dependency management. Java release 25, compiler/reproducible build, surefire/failsafe config in parent.
- **Rationale:** matches the user's explicit correction and keeps one Maven reactor at the repository root while grouping server modules.
- **Alternatives considered:** modules at repo root (rejected by user); separate root under `server/pom.xml` (rejected: wrapper and CI naturally live at root and the user required only the three modules under `server/`; root aggregator keeps a single `mvnw` entry point).

### Decision: Module responsibilities and package layout
- **Choice:**
  - `server/featurix-core` — `io.featurix.environment.Environment` record (`UUID id, String name, @Nullable String description, Instant createdAt, Instant updatedAt, long version`) plus typed domain exceptions `EnvironmentNotFoundException`, `DuplicateEnvironmentNameException`, `PreconditionFailedException`, `ConcurrentEnvironmentUpdateException` under `io.featurix.environment`. No Spring imports, no Reactor dependency.
  - `server/featurix-persistence` — `io.featurix.environment.entity.EnvironmentEntity` record (R2DBC row; same fields as domain), `io.featurix.environment.repository.EnvironmentRepository` (Spring Data R2DBC `ReactiveCrudRepository<EnvironmentEntity, UUID>` plus derived methods for ordered list and deletes; no custom SQL), Liquibase changelogs in `src/main/resources/db/changelog/`. No dependency on core (the rules permit one; none is needed). Contains no validation or business rules.
  - `server/featurix-api` — `io.featurix.environment.EnvironmentController` (HTTP only), `io.featurix.environment.service.EnvironmentService` (concrete final class: orchestration, UUID/timestamp/version rules, exception mapping from persistence outcomes), `io.featurix.environment.EnvironmentMapper` (MapStruct interface: entity -> domain, entity/domain -> response), request/response records in `io.featurix.environment.model` (`EnvironmentRequest`, `EnvironmentResponse`), reusable error handling in `io.featurix.exception` (`ApiExceptionHandler`, `FieldError`, `ProblemFactory`), and `WebJsonConfiguration` in `io.featurix.config`. Depends on core and persistence.
- **Rationale:** follows `openspec/standards.md` layering and keeps validation/presentation in api, rules in api's service, rows in persistence, and framework-free types in core. Concrete service (not an interface) avoids speculative abstraction while keeping the controller thin and making service unit tests trivial with Mockito.
- **Alternatives considered:** business rules in persistence (forbidden by standards); logic directly in controller (untestable without HTTP and mixes HTTP with orchestration); a `featurix-core` service returning `Mono` (forces Reactor into core and spreads framework concerns); generic base controller/repository (premature for one resource).

### Decision: MapStruct for record mapping
- **Choice:** `EnvironmentMapper` is a MapStruct 1.7.0 interface (`componentModel = spring`, `unmappedTargetPolicy = ERROR`), constructor-injected into `EnvironmentService` and `EnvironmentController`. `org.mapstruct:mapstruct` is a `featurix-api` dependency (version in the root POM); `mapstruct-processor` is on that module's compiler annotation processor path.
- **Rationale:** the implementation is generated at build time, and a target property with no mapping fails the build.
- **Alternatives considered:** hand-written static mapper class (the earlier implementation of this change: every field copy is maintained by hand).

### Decision: Request/response records and Bean Validation on WebFlux
- **Choice:** `EnvironmentRequest` is a record `(String name, String description)` annotated with Jakarta Bean Validation constraints: `@NotBlank` and `@Size(min = 1, max = 36)` on `name`, `@Size(max = 500)` on `description` (null allowed). Controller accepts `@Valid @RequestBody EnvironmentRequest`. Validation uses the Spring WebFlux validation mechanism (Jakarta provider on the reactive stack); failures surface as `WebExchangeBindException` / `ServerWebInputException` and are mapped by the shared handler. No trimming or case folding anywhere; values are persisted verbatim.
- **Rationale:** declarative constraints match the OpenAPI schema; `@NotBlank` rejects whitespace-only and missing/empty names while preserving non-blank whitespace; records give value semantics and clean test construction.
- **Alternatives considered:** manual if-checks in the service (loses declarative metadata and standard error extraction); custom validator (unneeded, standard constraints cover every rule); trimming names (violates spec "stored exactly as submitted").

### Decision: Deterministic field error codes
- **Choice:** `io.featurix.exception.ApiExceptionHandler` translates violations to `FieldError(field, code, message)` using a fixed mapping:
  - missing / null / blank (`NotNull`, `NotBlank`, `NotEmpty`) -> `REQUIRED`
  - `@Size` violation on `name` (too short or too long) -> `INVALID_LENGTH`
  - `@Size` max violation on `description` -> `MAX_LENGTH`
  - unknown JSON property -> `UNKNOWN_PROPERTY` (field = property name)
  - unreadable field type (e.g. number for `name`) -> `INVALID_FORMAT` (field = path)
  - invalid UUID path variable -> `INVALID_UUID` (field = `environmentId`)
  - malformed JSON / unsupported content type -> problem without field errors (title/status/detail/instance only)
  Messages are fixed human-readable strings; no exception text or stack traces.
- **Rationale:** spec requires non-empty codes and OpenAPI examples use `INVALID_LENGTH` / `MAX_LENGTH`; a small enum-like mapping table is testable and stable for clients.
- **Alternatives considered:** exposing raw constraint annotation names (leaks implementation detail); one generic `INVALID` code (less useful); custom per-rule `@Pattern` messages carrying codes (couples validation annotations to transport codes).

### Decision: RFC 7807 problem details via a reusable advice in `io.featurix.exception`
- **Choice:** `ApiExceptionHandler` is a `@RestControllerAdvice` in `io.featurix.exception` (outside the environment package), built on Spring's `ProblemDetail` so every response is `application/problem+json` with `title`, `status`, `detail`, `instance` (request path), optional `type`, and optional `errors` array of `FieldError`. It maps:
  - `WebExchangeBindException` / `HandlerMethodValidationException` -> 400, validation errors
  - `ServerWebInputException` / `DecodingException` -> 400 (unwrap `UnrecognizedPropertyException` / `InvalidFormatException` to field errors when present; else generic 400)
  - `UnsupportedMediaTypeStatusException` -> 400 (spec requires 400, not 415)
  - `EnvironmentNotFoundException` -> 404; `DuplicateEnvironmentNameException` and `ConcurrentEnvironmentUpdateException` -> 409; `PreconditionFailedException` -> 412
  - catch-all `Exception` -> 500 generic problem (no exception class names, no trace)
  `ProblemDetail` is extended with `errors` and returned with `Content-Type: application/problem+json`; stack-trace/trace properties are never added (`spring.web.error.include-stacktrace=never` as defense in depth; Boot 4 removed the `server.error.*` name).
- **Rationale:** required by spec and standards; keeping it in `io.featurix.exception` lets later controllers reuse it.
- **Alternatives considered:** framework default error attributes (not RFC 7807, may leak details); a per-controller `@ExceptionHandler` (not reusable); adding `zalando/problem` (extra dependency for what Spring already provides).

### Decision: Unknown properties rejected at decode time
- **Choice:** configure the WebFlux JSON decoder / Jackson customization to fail on unknown properties (`FAIL_ON_UNKNOWN_PROPERTIES` enabled) for API payloads, and translate the decoder's `UnrecognizedPropertyException` into a `UNKNOWN_PROPERTY` field error. Tests cover the exact scenario (`{"name":"QA","color":"blue"}` -> 400, `errors[0].field == "color"`).
- **Rationale:** implements `additionalProperties: false` uniformly for all request bodies; one configuration, no per-endpoint code.
- **Alternatives considered:** accept-and-ignore unknown fields (violates scenario); manual raw-JSON parsing before binding (duplicates decoder work).

### Decision: ETag/If-Match and concurrency control
- **Choice:** `environments.version` bigint not null default 1, mapped with `@Version` on `EnvironmentEntity`. Create passes version 0 to `save`, which inserts and stores 1, with a single `Instant` for `createdAt` and `updatedAt` (injected `Clock`, truncated to microseconds), and returns `ETag: "<version>"` and `Location`. Read returns `ETag: "<version>"`. Update and delete accept optional `If-Match` (a single quoted decimal; malformed or non-matching -> 412).
  - **Update:** read the row (absent -> 404), check `If-Match` (mismatch -> 412), then `save`, which updates only if the version is unchanged and otherwise raises `OptimisticLockingFailureException`. With `If-Match`, a lost race gives 412, or 404 if the row is gone. Without it, the service re-reads and retries up to 10 times; exhaustion raises `ConcurrentEnvironmentUpdateException` -> 409, as the OpenAPI `Conflict` response describes.
  - **Delete:** `removeById` without `If-Match`, `deleteByIdAndVersion` with it. Zero rows -> existence check -> 404 or 412. Spring Data R2DBC `delete(entity)` ignores `@Version`, so it is not used.
  - **Duplicate name:** detected by the DB unique constraint, never by a prior read. `EnvironmentService` translates `DuplicateKeyException` to `DuplicateEnvironmentNameException` -> 409; other integrity violations are not translated.
- **Rationale:** framework optimistic locking replaces hand-written SQL; the version check and the write stay atomic without transactions; the DB unique constraint guarantees concurrent-create correctness.
- **Alternatives considered:** hand-written conditional SQL in a custom repository (the earlier implementation of this change: race-free in one statement, but more persistence code to maintain); read-check-write with `@Transactional` and no version check (races unless row-locked); storing ETag as hash of fields (not monotonic); `SELECT ... FOR UPDATE` (needs transactions and row locks).
- **Trade-offs:** an update now takes a read and a write; an unconditional update under sustained contention can fail with 409 and must be retried by the client; inherited `delete` and `deleteById` remain callable and skip the version check.

### Decision: Persistence schema and seeded defaults via Liquibase YAML
- **Choice:** Liquibase YAML master changelog `db/changelog/db.changelog-master.yaml` including `db/changelog/001-create-environments.yaml` (extensible for later changesets). Changeset 1 creates `environments`:
  - `id uuid PRIMARY KEY`
  - `name varchar(36) NOT NULL` with unique constraint `ux_environments_name` (PostgreSQL default is case-sensitive, exact bytes)
  - `description varchar(500)` nullable
  - `version bigint NOT NULL DEFAULT 1`
  - `created_at timestamptz NOT NULL`, `updated_at timestamptz NOT NULL`
  Changeset 2 inserts the four defaults with fixed deterministic UUIDv7 literals (recorded in the changelog), fixed timestamp `2026-12-26T00:00:00Z` for both timestamps, `version = 1`, descriptions `Development`, `Test`, `Stage`, `Production` for `Dev`, `Test`, `Stage`, `Production`. Liquibase runs at application startup through Spring Boot auto-configuration, using a dedicated JDBC connection from `spring.liquibase.url/user/password` built from the same env vars (no hand-written `SpringLiquibase` bean), while runtime request paths use R2DBC only. Startup-time JDBC is not a request path.
- **Rationale:** migrations must run on fresh DB and dev DB alike; seeded rows with fixed values make list/ETag/conflict tests deterministic without clock flakiness; R2DBC does not speak JDBC so Liquibase needs its own connection.
- **Alternatives considered:** schema.sql (violates "Liquibase owns migrations"); seeding in application code (no audit of data, startup races); random UUID/`now()` in seed (non-deterministic tests); SQL changelog (YAML chosen per user preference; SQL views unnecessary).

### Decision: UUIDv7 environment identifiers generated in the application
- **Choice:** `EnvironmentService` generates ids with `Generators.timeBasedEpochGenerator()` from `com.fasterxml.uuid:java-uuid-generator` 5.2.1 (version managed in the root POM, dependency declared in `featurix-api`). PostgreSQL stays on 16. The `id` column has no database default, so manual SQL inserts must supply `id`. Seed changeset 002 was edited in place (the project is unreleased) to use fixed v7 literals that encode `2026-12-26T00:00:00Z`, with the counter ordered Dev, Test, Stage, Production.
- **Rationale:** time-ordered identifiers without a database upgrade or extension.
- **Alternatives considered:** PostgreSQL 18 native `uuidv7()` (needs a database upgrade); the `pg_uuidv7` extension (rejected in favour of application generation: adds a database extension dependency); a hand-written SQL function (rejected: custom generator to maintain); Java 26 `UUID.ofEpochMillis` (not available in Java 25).
- **Consequences:** an id reveals the resource's creation time. Ordering by id is not a contract; lists remain ordered by name.

### Decision: Application configuration without secrets
- **Choice:** `application.yml` in `featurix-api`: `server.port` default `8080`; R2DBC URL/credentials and JDBC Liquibase URL/credentials from env vars with local defaults matching `docker-compose.yml`: host `localhost`, port `5433`, db/user/password `featurix` (`FEATURIX_DB_HOST`, `FEATURIX_DB_PORT`, `FEATURIX_DB_NAME`, `FEATURIX_DB_USER`, `FEATURIX_DB_PASSWORD`). Pool sizing left at framework defaults. No production credentials committed; defaults are local-only dev values.
- **Rationale:** lets the app start against `docker compose up db` with zero setup and overrides in any environment; satisfies "no committed secrets".
- **Alternatives considered:** hardcoding JDBC URL (not deployable); requiring env vars with no defaults (breaks local start, integration test simplicity); Postgres on 5432 default (contradicts the compose host mapping).

### Decision: Test harness
- **Choice:**
  - Unit tests in each module's `src/test/java`: core record/exception behaviour; `EnvironmentService` with Mockito-mocked `EnvironmentRepository` (version increment, If-Match match/mismatch 412, duplicate translation, 404, timestamps); `EnvironmentMapper`; `ApiExceptionHandler` via standalone `WebTestClient.bindToController` with a mocked service, asserting problem shapes and codes.
  - Integration tests in `featurix-api` and `featurix-persistence`, tagged `@Tag("integration")`: Testcontainers PostgreSQL 16 (same image as compose), Spring Boot Test with `WebTestClient` exercising all spec scenarios end-to-end against real migrations; repository tests covering unique constraint, ordered query, version-checked update and delete; concurrency tests for parallel creates (one 201, one 409) and parallel updates with and without `If-Match`.
  - Maven: surefire excludes `integration` group by default; failsafe runs `@Tag("integration")` (and `*IT` naming) during `verify`; a Maven profile can run only integration tests. Testcontainer reuse disabled/optional; no external DB or network needed beyond Docker.
- **Rationale:** matches `openspec/standards.md` testing rules (WebTestClient contract tests, real Postgres for integration, mocks for unit; every test asserts concrete state) and gives later changes a working harness.
- **Alternatives considered:** all tests as integration (slow feedback, violates unit rule); H2/embedded DB (diverges from PostgreSQL constraints/timestamptz, forbidden for integration).

## Structure

```mermaid
flowchart LR
    Client([HTTP client]) -->|"/api/v1/environments"| Ctrl["EnvironmentController<br/>io.featurix.environment"]
    Ctrl -->|"@Valid EnvironmentRequest"| Svc["EnvironmentService<br/>io.featurix.environment.service"]
    Err["ApiExceptionHandler + FieldError<br/>io.featurix.exception (shared)"] -.->|"RFC 7807 problem+json"| Client
    Svc -->|"Mono<Environment>"| Repo["EnvironmentRepository<br/>io.featurix.environment.repository"]
    Repo -->|"R2DBC"| Db[("PostgreSQL 16<br/>environments table")]
    Svc --> Model["model records<br/>EnvironmentRequest / EnvironmentResponse"]
    Svc --> Core["Environment + typed exceptions<br/>featurix-core"]
    Repo --> Entity["EnvironmentEntity<br/>featurix-persistence"]
    Liquibase["Liquibase startup<br/>db/changelog YAML"] -->|"JDBC (startup only)"| Db
    Ctrl -.->|"throws / propagates"| Err
```

Request flow: controller validates and converts path/header to service call; service calls repository with Reactor composition; repository returns `EnvironmentEntity`; service maps to `EnvironmentResponse` and attaches ETag from `version`; controller sets status/headers (`Location`, `ETag`). Failures throw typed exceptions (`featurix-core`) or framework binding exceptions; `ApiExceptionHandler` converts them to `ProblemDetail` with `application/problem+json`.

Dependency direction: `featurix-api -> featurix-core, featurix-persistence`; `featurix-persistence` and `featurix-core` depend on no other Featurix module; `featurix-core` has no framework dependencies. No cycles.

## Data & Contracts

### Database: `environments` table

| Column | Type | Constraints |
| :-- | :-- | :-- |
| `id` | `uuid` | primary key; UUIDv7 assigned by the application, no database default |
| `name` | `varchar(36)` | not null, unique `ux_environments_name` (case-sensitive) |
| `description` | `varchar(500)` | nullable |
| `version` | `bigint` | not null, default 1, incremented on update |
| `created_at` | `timestamptz` | not null |
| `updated_at` | `timestamptz` | not null |

Seed rows: fixed UUIDv7 literals with `(Dev, Development)`, `(Test, Test)`, `(Stage, Stage)`, `(Production, Production)`, version 1, timestamps `2026-12-26T00:00:00Z`.

### HTTP contract (matches `docs/api/featurix.openapi.yaml`)

- `GET /api/v1/environments` -> 200 JSON array ordered by `name` ascending; each item `{id, name, description, createdAt, updatedAt}`; no `version` field; no ETag header.
- `POST /api/v1/environments` body `EnvironmentRequest {name, description?}` -> 201 body `EnvironmentResponse`, `Location: /api/v1/environments/{id}`, `ETag: "<version>"` (`"1"`), `createdAt == updatedAt`.
- `GET /api/v1/environments/{environmentId}` -> 200 body + `ETag`; 404 problem; invalid UUID -> 400.
- `PUT /api/v1/environments/{environmentId}` optional `If-Match` -> 200 body + new `ETag`; 400/404/409/412.
- `DELETE /api/v1/environments/{environmentId}` optional `If-Match` -> 204 empty; 404/412.
- Error body (`application/problem+json`): `{type?, title, status, detail, instance, errors?: [{field, code, message}]}`. No `stackTrace`/`trace`.
- Timestamps serialized ISO-8601 UTC (`Instant`).

### Java contracts

- Core: `record Environment(UUID id, String name, String description, Instant createdAt, Instant updatedAt, long version)`; exceptions extending a core `FeaturixDomainException` (runtime, typed): `EnvironmentNotFoundException(UUID)`, `DuplicateEnvironmentNameException(String)`, `PreconditionFailedException()`, `ConcurrentEnvironmentUpdateException(UUID, Throwable)`.
- Persistence: `record EnvironmentEntity(UUID id, String name, String description, Instant createdAt, Instant updatedAt, long version)`; `version` is `@Version`. `EnvironmentRepository extends ReactiveCrudRepository<EnvironmentEntity, UUID>` with `findAllByOrderByNameAsc()`, `removeById(UUID)` and `deleteByIdAndVersion(UUID, long)` returning `Mono<Long>`, plus inherited `save`, `findById`, `existsById`. Persistence translates no exceptions.
- API: records in `io.featurix.environment.model`: `EnvironmentRequest(String name, String description)` and `EnvironmentResponse(UUID id, String name, String description, Instant createdAt, Instant updatedAt)`. `io.featurix.exception.FieldError(String field, String code, String message)`.

## Risks / Trade-offs

- **[Liquibase + R2DBC]** Liquibase uses JDBC; R2DBC runtime does not -> Dedicated JDBC connection (Boot's `spring.liquibase.*`) for Liquibase startup only; keep JDBC usage confined to startup/config, verify no request-path blocking with a layering check and tests.
- **[Concurrent create/update on name]** Read-then-check races -> Rely on unique constraint `ux_environments_name` and version-checked writes; map `DuplicateKeyException` to 409; concurrent-create test asserts 201+409.
- **[Atomic update vs. duplicate name]** An update could hit both stale version and duplicate name -> The service checks `If-Match` before writing, so a stale tag gives 412 rather than 409; a duplicate is detected only when the write is attempted.
- **[Unknown-property config scope]** Enabling `FAIL_ON_UNKNOWN_PROPERTIES` globally affects all future endpoints -> Intended per OpenAPI `additionalProperties: false`; document as platform-wide rule for API payloads.
- **[Jackson/Spring Boot 4.2 API differences]** Boot 4.2 (Jackson 3) may differ from Boot 3 examples -> Keep decoder config in one configuration class, adapt during apply; tests assert the external behaviour (400 + `UNKNOWN_PROPERTY`).
- **[Timestamp precision]** `timestamptz` truncates to microseconds and app `Instant` may carry nanos -> The service truncates timestamps to microseconds, so write responses match later reads; create uses a single `Instant`.
- **[ETag `If-Match` formats]** Clients may send `W/"1"` or `*` -> Spec defines quoted decimal only; parser accepts exact quoted decimal and treats anything else as mismatch -> 412; documented in tests.

## Migration Plan

- **Fresh repo, no legacy schema:** deploying this change means merging the build + modules; Liquibase runs automatically at application startup, creating `environments` and seeding the four defaults idempotently via changeset checksums.
- **Rollback:** Liquibase changesets include a rollback (`dropTable environments` for schema, `delete` by fixed IDs for seed). Application rollback is redeploying the previous build; on a fresh system no data migration concerns exist. For a future shared environment, dropping the table is destructive and only acceptable while no dependent features exist (current state).
- **Existing local databases:** one that ran the earlier changeset 002 fails Liquibase checksum validation and must be recreated (for the compose database, `docker compose down -v`, which deletes its data).
- **Local run:** `docker compose up -d db`, then `./mvnw -pl server/featurix-api -am spring-boot:run` (or packaged jar), migrations apply on boot, API on `localhost:8080`.

## Open Questions

None blocking. Deferred items (non-blocking for this change): exact Jackson 3 configuration API in Spring Boot 4.2 is an implementation detail settled during apply.
