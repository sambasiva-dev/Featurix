# Interview — environment-api

## From the repo

- No OpenSpec specs exist yet (`openspec/specs/` absent); every capability in the living product ledger is `planned`.
- No application code, Maven POMs, or Maven wrapper exist yet. `docker-compose.yml` defines only a PostgreSQL 16 service (`featurix` DB, port 5433 on host).
- Product ledger `docs/spec/environments-pipelines.md` lists planned features: Environment management, Promotion pipelines, Approval gates, Concurrent-update safety, Version history.
- Architecture ledger (`docs/design/*`) lists featurix-core, featurix-persistence, featurix-api, featurix-spring-boot-starter, featurix-dashboard, PostgreSQL — all PLANNED.
- `docs/api/featurix.openapi.yaml` fully specifies Environment CRUD under `/api/v1/environments`:
  - `GET /api/v1/environments` → 200 array ordered by `name` (empty array if none).
  - `POST /api/v1/environments` → 201 + `Location` + `ETag` headers, body `Environment`; 400 validation; 409 duplicate name.
  - `GET /api/v1/environments/{environmentId}` → 200 + `ETag`; 404.
  - `PUT /api/v1/environments/{environmentId}` → 200 + `ETag`; optional `If-Match` (412 mismatch); 400; 404; 409; 412.
  - `DELETE /api/v1/environments/{environmentId}` → 204; optional `If-Match` (412 mismatch); 404; 412.
  - `EnvironmentRequest`: `name` required, 1..36 chars, unique; `description` optional, nullable, max 500; `additionalProperties: false`.
  - `Environment`: `id` UUID, `name`, `description` nullable, `createdAt`, `updatedAt` (ISO-8601 UTC).
  - Errors are RFC 7807 `application/problem+json` with `FieldError{field, code, message}` (examples: `INVALID_LENGTH`, `MAX_LENGTH`).
  - `ETag` example value is `"3"` (quoted numeric string); `If-Match` example is `"3"`.
- Conventions (`openspec/config.yaml`): REST base `/api/v1`; UUID identifiers; ISO-8601 UTC timestamps; RFC 7807 errors; optimistic concurrency via ETag/If-Match (412 stale, 409 duplicate name); PostgreSQL via Spring Data R2DBC; Liquibase migrations; Spring WebFlux + Reactor; package root `io.featurix`; packages by business feature; Java 25+; Spring Boot 4.2+; Maven wrapper multi-module build; JUnit 5/Mockito unit tests; Testcontainers integration tests tagged `@Tag("integration")`; Playwright e2e; k6 performance; no dedicated performance environment (spike/soak not run); dashboard auth uses Spring Security with JWT.
- `openspec/standards.md`: reactive paths non-blocking (no `.block()`/blocking I/O); constructor injection; public APIs need Javadoc; `featurix-persistence` holds no business rules; `featurix-core` must not depend on Spring WebFlux/Spring Boot/persistence; domain errors typed and mapped to RFC 7807; no secrets in repo; SLF4J logging; no PII in logs.
- README mentions ETag-based optimistic concurrency and audit history as planned platform capabilities.

### Q1: What is requested for this change?
**A:** create Environment api. Use Java Record, Validation fremework with webflux. Create Repository and Entity packages in persistance. create liquibase for DB migration in Persisteance

### Q2: What is the scope and packaging of this change?
**A:** This change should include the bootstrapping. featurix-api -> keep the request and response classes in model folder and keep the exception handler outside the environment so that it can be used in other contollers.

### Q3: Confirm the captured defaults (bootstrap scope: parent Maven POM + featurix-core, featurix-persistence, featurix-api including unit/integration test wiring; featurix-spring-boot-starter and featurix-dashboard deferred to their own later changes; environment name unique case-sensitive; stored value left as submitted, @NotBlank rejects whitespace-only names)?
**A:** yes

### Q4: Does this change implement the OpenAPI ETag/If-Match optimistic concurrency for environments, and how is the ETag value derived?
The OpenAPI spec defines `ETag` response headers (example `"3"`) and optional `If-Match` returning 412, but the product ledger lists "Concurrent-update safety" as a separate planned feature and the `Environment` body schema has no version field. This decides whether the persistence schema needs a version column and whether the ETag/version-concurrency risk trigger is hit.
Options: (a) Recommended — implement ETag/If-Match now (optional `If-Match`; 412 on mismatch) backed by a monotonically incremented numeric `version` column; ETag sent as quoted decimal (e.g. `"1"` on create, incremented on each update) and not included in the JSON body; (b) implement ETag/If-Match now with a different ETag derivation (specify); (c) defer ETag/If-Match entirely to a later concurrent-update-safety change (headers/412 omitted for now).

**A:** Take all recommended except the for point 3. Keep the default value Dev, Test, Stage and Production as names and Development, Test, Stage and Production as description

*Interpretation: option (a) — implement ETag/If-Match now with a monotonically incremented numeric version column; ETag sent as quoted decimal (e.g. "1" on create, incremented on each update), not included in the JSON body; If-Match optional, 412 on mismatch.*

### Q5: Are the environment endpoints authenticated/authorized in this change?
The repo convention says dashboard auth uses Spring Security with JWT, but the Environment OpenAPI spec declares no `securitySchemes` and no auth requirement. This decides scope and whether the auth/RBAC/security risk trigger is hit.
Options: (a) Recommended — no authentication/authorization in this change; endpoints are open; JWT security comes with the dashboard-access/security change; (b) include Spring Security JWT protection on `/api/v1/environments` now (specify roles/claims behaviour).

**A:** Take all recommended except the for point 3. Keep the default value Dev, Test, Stage and Production as names and Development, Test, Stage and Production as description

*Interpretation: option (a) — no authentication/authorization in this change; endpoints are open; JWT security comes with the dashboard-access/security change.*

### Q6: Does the Liquibase migration seed any initial environments (e.g. Dev, Stage, Prod)?
No seed data is specified in the repo. This decides migration content and whether a fresh database starts with rows.
Options: (a) Recommended — create the schema only; table starts empty; (b) seed fixed default environments (list names/descriptions).

**A:** Take all recommended except the for point 3. Keep the default value Dev, Test, Stage and Production as names and Development, Test, Stage and Production as description

*Interpretation: option (b) — seed four fixed default environments: name `Dev` / description `Development`; name `Test` / description `Test`; name `Stage` / description `Stage`; name `Production` / description `Production`.*

### Q7: Does this change record audit-history entries for environment create/update/delete?
The living product ledger lists audit history as a separate component and the Environment API OpenAPI spec defines no audit behaviour. This decides scope and whether the audit-trail risk trigger is hit.
Options: (a) Recommended — out of scope; environment audit records come in the audit-history change; (b) record environment changes in this change (specify what is recorded and how it is exposed).

**A:** Take all recommended except the for point 3. Keep the default value Dev, Test, Stage and Production as names and Development, Test, Stage and Production as description

*Interpretation: option (a) — audit history out of scope; environment audit records come in the audit-history change.*

### Q8: How should malformed requests not covered by field validation behave — invalid UUID in the path, malformed JSON body, unknown JSON properties (`additionalProperties: false`), and wrong content type?
The OpenAPI spec defines 400 `BadRequest` as validation failure but does not enumerate these cases. This sets acceptance scenarios for the exception handler.
Options: (a) Recommended — all return 400 `application/problem+json` (a `FieldError` for unknown property or unreadable field; RFC 7807 error for malformed body/invalid UUID/wrong content type) with no stack traces; (b) specify a different status/format.

**A:** Take all recommended except the for point 3. Keep the default value Dev, Test, Stage and Production as names and Development, Test, Stage and Production as description

*Interpretation: option (a) — all return 400 `application/problem+json` (a `FieldError` for unknown property or unreadable field; RFC 7807 error for malformed body/invalid UUID/wrong content type), no stack traces.*

### Q9: Does "bootstrapping" include a runnable Spring Boot application for `featurix-api` (main application class + configuration for PostgreSQL connection via environment variables, with local defaults matching docker-compose)?
This decides whether the change produces a startable service and whether production-configuration/secrets considerations apply. Bootstrapping was confirmed for parent POM + core/persistence/api + tests, but local runtime wiring is not yet explicit.
Options: (a) Recommended — yes: main class, `application.yml` using env-var placeholders (no committed secrets), local defaults matching `docker-compose.yml` DB settings, so the API can start and integration tests can boot; (b) yes but integration tests only (no committed runtime config); (c) no runtime app wiring in this change.

**A:** Take all recommended except the for point 3. Keep the default value Dev, Test, Stage and Production as names and Development, Test, Stage and Production as description

*Interpretation: option (a) — bootstrap includes a runnable Spring Boot application for `featurix-api`: main class, `application.yml` using env-var placeholders (no committed secrets), local defaults matching `docker-compose.yml` DB settings.*

### Q10: Are there specific non-functional expectations (expected request volume, latency target, availability) for the environment CRUD API?
The checklist requires expected volume/latency to be established; the repo defines none for this CRUD surface.
Options: (a) Recommended — low-volume administrative CRUD (tens to low hundreds of environments, a few requests per minute); no explicit latency SLO beyond responsive interactive use (e.g. sub-second p95 on local hardware — treat as target, not measured); (b) specify concrete volume/latency targets or constraints.

**A:** Take all recommended except the for point 3. Keep the default value Dev, Test, Stage and Production as names and Development, Test, Stage and Production as description

*Interpretation: option (a) — low-volume administrative CRUD (tens to low hundreds of environments, a few requests per minute); no explicit latency SLO beyond responsive interactive use (sub-second p95 on local hardware as a target, not measured).*

### Q11: Which risk triggers from the repo rules does this change hit?
This decides the Artifact Plan and Review Depth. My reading: hits **persistence schema or migrations** (new Liquibase migration for environments) → escalated; **ETag/version concurrency behavior** (if Q4 is in scope); **public REST contract** (new Environment API per OpenAPI — new, not breaking); **production configuration or secrets** (if Q9 includes runtime config — env-var placeholders only). Not hit: evaluation/targeting semantics and rollout math; auth/RBAC/security (if Q5 defers auth); audit-trail integrity/export (if Q7 defers); PII or user-context data handling. Please confirm this list or amend it.

**A:** Take all recommended except the for point 3. Keep the default value Dev, Test, Stage and Production as names and Development, Test, Stage and Production as description

*Interpretation: confirmed the risk-trigger reading — hits persistence schema or migrations (escalated), ETag/version concurrency behavior, public REST contract (new, not breaking), production configuration or secrets (env-var placeholders only); not hit: evaluation/targeting and rollout math, auth/RBAC/security, audit-trail integrity/export, PII or user-context data handling.*

## Playback

1. This change bootstraps the repo: parent Maven POM (Java 25+, Spring Boot 4.2+, WebFlux, Maven wrapper) plus module skeletons `featurix-core`, `featurix-persistence`, `featurix-api`, with unit (JUnit 5 + Mockito) and integration (Testcontainers + Spring Boot Test, `@Tag("integration")`) test wiring; `featurix-spring-boot-starter` and `featurix-dashboard` are deferred to later changes.
2. It delivers the Environment CRUD REST API under `/api/v1/environments` exactly as specified in `docs/api/featurix.openapi.yaml`: list ordered by name, create (201 + Location + ETag), get (200 + ETag), update (200 + ETag), delete (204), with 404 not found and 409 duplicate name.
3. It includes a runnable Spring Boot application for `featurix-api`: main class and `application.yml` using env-var placeholders with local defaults matching `docker-compose.yml` and no committed secrets.
4. API request/response classes live in a `model` folder and are Java records; validation uses the WebFlux validation framework; the RFC 7807 `application/problem+json` exception handler lives outside the environment package so other controllers can reuse it.
5. Business rules: `name` required, 1–36 chars, unique case-sensitive, stored exactly as submitted (whitespace-only rejected); `description` optional, nullable, max 500 chars; timestamps ISO-8601 UTC; identifiers UUID.
6. Optimistic concurrency is in scope: a monotonically incremented numeric version column; ETag returned as a quoted decimal (e.g. `"1"` on create, incremented per update) and not in the JSON body; optional `If-Match` returns 412 on mismatch for update and delete.
7. Persistence: R2DBC entity and repository packages in `featurix-persistence`, Liquibase migration creating the environment table, seeded with four default environments — Dev/Development, Test/Test, Stage/Stage, Production/Production.
8. Errors: 400 `application/problem+json` for field validation (`FieldError{field, code, message}`) and for malformed JSON, invalid UUID path, unknown properties, and wrong content type; no stack traces.
9. Out of scope: authentication/authorization (JWT deferred), audit history, promotion pipelines, approval gates, starter SDK, dashboard. Non-functional: low-volume admin CRUD, no explicit latency SLO (sub-second p95 local target, unmeasured).
10. Risk triggers hit: persistence schema/migrations (→ escalated review), ETag/version concurrency, new public REST contract, runtime config placeholders; not hit: evaluation/targeting, auth/RBAC/security, audit trail, PII.

### Playback confirmation
**A:** I confirmed. Keep all the three modules under server folder.

*Correction: the three Maven modules (`featurix-core`, `featurix-persistence`, `featurix-api`) live under a `server/` folder (i.e. `server/featurix-core`, `server/featurix-persistence`, `server/featurix-api`).*


