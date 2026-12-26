## Why

Featurix currently has no build, no runnable application, and no way to define the environments (for example Dev, Test, Stage, Production) that every later capability — features, promotion pipelines, approvals, and audit history — depends on. This first change bootstraps the Maven build and delivers the Environment CRUD API defined in `docs/api/featurix.openapi.yaml`, giving the platform a working foundation and its first live capability.

## What Changes

- Bootstrap the Maven multi-module build: parent POM (Java 25+, Spring Boot 4.2+, Spring WebFlux, Maven wrapper) and three module skeletons — `featurix-core`, `featurix-persistence`, and `featurix-api` — located under a `server/` folder (`server/featurix-core`, `server/featurix-persistence`, `server/featurix-api`), including unit (JUnit 5 + Mockito) and integration (Testcontainers + Spring Boot Test, `@Tag("integration")`) test wiring. `featurix-spring-boot-starter` and `featurix-dashboard` are deferred to later changes.
- Add a runnable Spring Boot application for `featurix-api`: main class and `application.yml` using environment-variable placeholders with local defaults matching `docker-compose.yml`; no secrets are committed.
- Deliver the Environment CRUD REST API under `/api/v1/environments` exactly as specified in `docs/api/featurix.openapi.yaml`:
  - `GET /api/v1/environments` returns all environments ordered by name (empty array when none exist).
  - `POST /api/v1/environments` creates an environment (201, `Location` and `ETag` headers), rejecting duplicate names (409).
  - `GET /api/v1/environments/{environmentId}` returns one environment with an `ETag` (404 when not found).
  - `PUT /api/v1/environments/{environmentId}` replaces name and description, with optional `If-Match` (412 on stale tag; 404 not found; 409 duplicate name).
  - `DELETE /api/v1/environments/{environmentId}` deletes an environment (204), with optional `If-Match` (412 on stale tag; 404 not found).
- Use Java records for API request/response classes kept in a `model` folder, WebFlux validation, and a reusable RFC 7807 (`application/problem+json`) exception handler placed outside the environment package so other controllers can use it.
- Enforce business rules: `name` is required, 1–36 characters, unique (case-sensitive), stored exactly as submitted (whitespace-only rejected); `description` is optional, nullable, at most 500 characters; identifiers are UUIDs; timestamps are ISO-8601 UTC. Malformed requests (invalid UUID path, malformed JSON, unknown properties, wrong content type) return 400 `application/problem+json` with no stack traces.
- Add optimistic concurrency: a monotonically incremented numeric version is persisted per environment, the ETag is sent as a quoted decimal (for example `"1"` on create, incremented on update) and is not part of the JSON body; `If-Match` is optional and mismatch returns 412 on update and delete.
- Add persistence in `featurix-persistence`: R2DBC entity and repository packages and a Liquibase migration that creates the environments table and seeds four default environments — `Dev` / `Development`, `Test` / `Test`, `Stage` / `Stage`, `Production` / `Production`.
- **Out of scope:** authentication/authorization (JWT security is deferred), audit history, promotion pipelines, approval gates, `featurix-spring-boot-starter`, and `featurix-dashboard`. Expected volume is low-volume administrative CRUD (tens to low hundreds of environments, a few requests per minute) with no explicit latency SLO beyond responsive interactive use.

## Capabilities

### New Capabilities
- `environments`: creating, listing, reading, updating, and deleting environments with validation, case-sensitive unique names, seeded default environments, RFC 7807 error responses, and ETag/If-Match optimistic concurrency.

### Modified Capabilities
<!-- None: no OpenSpec specs exist yet (openspec/specs/ is absent). -->

## Impact

- **Code:** new parent Maven POM and Maven wrapper; new modules `server/featurix-core`, `server/featurix-persistence` (R2DBC entity/repository, Liquibase migration and seed), and `server/featurix-api` (model records, controller, reusable RFC 7807 exception handler, Spring Boot application class and `application.yml`), plus unit and integration tests. Note for downstream design/tasks: current `openspec/config.yaml` paths still refer to `featurix-*` at the repository root; the `server/` module-path correction from the user must be applied.
- **APIs:** new public REST contract under `/api/v1/environments` matching `docs/api/featurix.openapi.yaml` (new API, no breaking changes to existing contracts).
- **Dependencies and systems:** PostgreSQL via Spring Data R2DBC and Liquibase, local database matching `docker-compose.yml`; no broker; Spring WebFlux + Reactor. Future `featurix-spring-boot-starter`, `featurix-dashboard`, and pipeline features will build on these environments.
- **Risk triggers hit:** persistence schema or migrations (escalated), ETag/version concurrency behavior, new public REST contract, runtime configuration via environment-variable placeholders. Not hit: evaluation/targeting semantics and rollout math, auth/RBAC/security, audit-trail integrity/export, PII or user-context data handling.

## Artifact Plan

<!-- Keep all four rows and the Review Depth line verbatim. Decision is exactly one word: Include or Exclude. Reason is one line. -->

| Artifact | Decision | Reason |
| :-- | :-- | :-- |
| e2e-test | Include | New public REST CRUD contract on `/api/v1/environments` should be exercised end-to-end by Playwright against the runnable API. |
| performance-test | Exclude | Low-volume administrative CRUD, no latency SLO, and no performance risk trigger; spike/soak are not run and no performance environment exists. |
| business-specification | Include | Delivers the planned Environment management capability and must update the living product ledger `docs/spec/environments-pipelines.md`. |
| system-architecture | Include | Introduces the first live Maven modules under `server/`, the runnable API, R2DBC persistence, and a Liquibase schema migration to the architecture ledger. |

**Review Depth:** escalated
