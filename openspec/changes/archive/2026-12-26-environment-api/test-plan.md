# Test Plan

One test case per spec scenario, in dependency order.

> Status: all cases below are planned; no application code or tests exist yet. Unit/contract cases use JUnit 5 + Mockito + standalone `WebTestClient` with no infrastructure. Integration cases use Spring Boot Test + `WebTestClient` + Testcontainers PostgreSQL 16 and are tagged `@Tag("integration")` (planned under `server/featurix-api/src/test/java`). `EnvironmentRepository` is exercised through these integration tests against real PostgreSQL. Every integration test starts from a clean `environments` table except the fresh-system seed cases, which use a dedicated fresh container after Liquibase runs.

## Liquibase migration and seed + list/unique API (integration)

### Test: fresh migrations seed four ordered default environments
- **Spec scenario:** environments / Default environments are returned on a fresh system
- **Arrange:** Start a dedicated Testcontainers PostgreSQL 16 container mapped to the app's R2DBC config; start the Spring Boot app so Liquibase runs both changesets on an empty database. Do not delete or insert rows before the act.
- **Act:** Send `GET /api/v1/environments`.
- **Assert:** Status `200`; JSON array length `4`; names in order `["Dev","Production","Stage","Test"]`; descriptions are `Development`, `Production`, `Stage`, `Test` respectively; each item has a distinct non-null UUID `id`, no `version` property, and `createdAt`/`updatedAt` parse as ISO-8601 UTC instants equal to the seeded timestamp `2026-12-26T00:00:00Z`. No `ETag` header on the list response.
- **Mocked / real:** Real Spring Boot WebFlux stack, real `EnvironmentController`/`EnvironmentService`/`EnvironmentRepository`, real R2DBC driver, real PostgreSQL 16, real Liquibase migrations/seed. Nothing mocked; no external collaborator other than the database.
- **Teardown:** `@AfterAll`/Testcontainers stops the database; no row cleanup needed because the test makes no writes.

### Test: seeded Dev name collides with create and leaves seed row unchanged
- **Spec scenario:** environments / Seeded names reserve uniqueness
- **Arrange:** Fresh migrated Testcontainers PostgreSQL 16 database with Liquibase seed applied (same dedicated fresh context as above). Read the seeded `Dev` row via `GET /api/v1/environments` and capture its `id`, `description`, `createdAt`, `updatedAt`.
- **Act:** Send `POST /api/v1/environments` with `{"name":"Dev"}`.
- **Assert:** Status `409`; response `Content-Type` is `application/problem+json` with `title`, `status: 409`, `detail`, `instance`; `GET /api/v1/environments` still contains exactly four rows and the `Dev` row has the same `id`, description `Development`, `createdAt`, and `updatedAt` captured before the request.
- **Mocked / real:** Real Spring Boot API, real repository/R2DBC, real PostgreSQL unique constraint `ux_environments_name`, real Liquibase seed. No mocks.
- **Teardown:** Testcontainers stops the container after the class; failed POST must leave no row behind.

## Environment listing — EnvironmentController + EnvironmentRepository (integration)

### Test: list returns Stage and Dev ordered with contract-shaped items
- **Spec scenario:** environments / Environments are listed ordered by name
- **Arrange:** Integration context with `@Tag("integration")`; `@BeforeEach` deletes all rows. Insert via `EnvironmentRepository.save` exactly two rows: `Stage` (description `Stage`, fixed UUIDs/timestamps) and `Dev` (description `Development`).
- **Act:** Send `GET /api/v1/environments`.
- **Assert:** Status `200`; response is a JSON array of length `2`; `response[0].name == "Dev"` and `response[1].name == "Stage"`; each element exposes `id` parseable as UUID, `name`, `description` (nullable, matching fixture), and `createdAt`/`updatedAt` parseable as ISO-8601 UTC instants equal to the fixture instants.
- **Mocked / real:** Real WebFlux controller/service, real `EnvironmentRepository.findAllByOrderByNameAsc`, real PostgreSQL 16 via Testcontainers. Repository is not mocked; only the fixture rows are controlled by the test.
- **Teardown:** `@AfterEach` deletes all rows from `environments`; container is stopped after the class.

### Test: list returns an empty JSON array when table is empty
- **Spec scenario:** environments / Listing returns an empty array when no environments exist
- **Arrange:** Integration context with `@Tag("integration")`; `@BeforeEach` deletes all rows from `environments` and asserts the repository count is `0`.
- **Act:** Send `GET /api/v1/environments`.
- **Assert:** Status `200`; body equals `[]` (JSON array with size `0`); `Content-Type` is `application/json`.
- **Mocked / real:** Real controller/service/repository and real PostgreSQL container. No mocks.
- **Teardown:** `@AfterEach` deletes all rows; container is stopped after the class.

## Environment creation — EnvironmentController + EnvironmentService + EnvironmentRepository (integration)

### Test: create with name and description returns 201, Location, and ETag 1
- **Spec scenario:** environments / Create an environment with name and description
- **Arrange:** Integration context with `@Tag("integration")`; `@BeforeEach` deletes all rows. Generate a unique name `QA`.
- **Act:** Send `POST /api/v1/environments` with `Content-Type: application/json` and body `{"name":"QA","description":"Quality assurance"}`.
- **Assert:** Status `201`; response body has UUID `id`, `name == "QA"`, `description == "Quality assurance"`, and `createdAt` equal to `updatedAt` (both parseable as ISO-8601 UTC `Instant`); `Location` header equals `/api/v1/environments/{id}` (ends with the returned UUID) and `ETag` header equals `"1"` (including quotes). A follow-up `GET /api/v1/environments/{id}` returns the same stored values.
- **Mocked / real:** Real controller/service/repository, real PostgreSQL insert, real Jetty/Netty WebFlux response headers and Jackson serialization. No mocks.
- **Teardown:** `@AfterEach` deletes all rows; container is stopped after the class.

### Test: create with only a name returns null description
- **Spec scenario:** environments / Create an environment with only a name
- **Arrange:** Integration context with `@Tag("integration")`; `@BeforeEach` deletes all rows; name `OnlyName`.
- **Act:** Send `POST /api/v1/environments` with body `{"name":"OnlyName"}` and `Content-Type: application/json`.
- **Assert:** Status `201`; response JSON has `name == "OnlyName"` and `description` equal to JSON `null` (`jsonPath("$.description").value(nullValue())` / parsed body field null); `ETag` is `"1"`; `Location` ends with `/api/v1/environments/{returned id}`.
- **Mocked / real:** Real controller/service/repository and real PostgreSQL 16. No mocks.
- **Teardown:** `@AfterEach` deletes all rows.

### Test: duplicate name create returns 409 and creates no new row
- **Spec scenario:** environments / Create rejects a duplicate name
- **Arrange:** Integration context with `@Tag("integration")`; `@BeforeEach` deletes all rows. Insert one row via `EnvironmentRepository.save` with `name = "Stage"`, fixed UUID, description `Stage`, fixed timestamps.
- **Act:** Send `POST /api/v1/environments` with `{"name":"Stage"}`.
- **Assert:** Status `409`; `Content-Type` is `application/problem+json` with `title`, `status: 409`, `detail`, `instance`; subsequent `GET /api/v1/environments` returns exactly one item with the original `Stage` row's `id`, description, and timestamps (count remains `1`, no second `Stage`).
- **Mocked / real:** Real API, real repository, real PostgreSQL unique constraint and `DataIntegrityViolationException` translation to `DuplicateEnvironmentNameException`. No mocks.
- **Teardown:** `@AfterEach` deletes all rows.

### Test: case-sensitive uniqueness stores padded lowercase name verbatim
- **Spec scenario:** environments / Name uniqueness is case-sensitive and names are stored as submitted
- **Arrange:** Integration context with `@Tag("integration")`; `@BeforeEach` deletes all rows. Insert existing row `name = "Dev"`.
- **Act:** Send `POST /api/v1/environments` with `{"name":" dev "}`.
- **Assert:** Status `201`; returned `name` equals exactly `" dev "` (length 5, leading/trailing spaces preserved, lowercase preserved); subsequent `GET /api/v1/environments` returns two rows whose names are exactly `"Dev"` and `" dev "` (no trimming or case folding in the stored value).
- **Mocked / real:** Real API, real repository, real PostgreSQL `varchar` unique constraint (case-sensitive). No mocks.
- **Teardown:** `@AfterEach` deletes all rows.

### Test: concurrent creates with same name yield one 201 and one 409
- **Spec scenario:** environments / Concurrent creation of the same name yields one success and one conflict
- **Arrange:** Integration context with `@Tag("integration")`; `@BeforeEach` deletes all rows. Use `Mono.zip`/two concurrent `WebTestClient` subscriptions so both `POST /api/v1/environments` requests with body `{"name":"Canary"}` are in flight before either completes; do not serialize the requests in the test.
- **Act:** Subscribe to both create requests concurrently and await both responses with a timeout; collect statuses and bodies.
- **Assert:** The multiset of statuses is exactly `{201, 409}` (one each); the `409` response is `application/problem+json` with `status: 409`; the `201` response has `name == "Canary"`; `GET /api/v1/environments` shows exactly one environment named `Canary` (total count `1`). This exercises the PostgreSQL unique constraint rather than a read-then-write check.
- **Mocked / real:** Real concurrent WebFlux requests, real service and repository calls on both threads, real PostgreSQL 16 unique constraint and exception translation. Nothing mocked; no lock is faked.
- **Teardown:** `@AfterEach` deletes all rows; container stopped after class.

## Environment retrieval — EnvironmentController + EnvironmentRepository (integration)

### Test: retrieve existing environment returns body and quoted version ETag
- **Spec scenario:** environments / Retrieve an existing environment
- **Arrange:** Integration context with `@Tag("integration")`; `@BeforeEach` deletes all rows. Insert via repository a row with fixed UUID `id`, `name = "Stage"`, `description = "Staging"`, fixed `createdAt`/`updatedAt`, `version = 1`.
- **Act:** Send `GET /api/v1/environments/{id}`.
- **Assert:** Status `200`; body `id` equals `{id}`, `name == "Stage"`, `description == "Staging"`, `createdAt`/`updatedAt` parse to the fixture instants; `ETag` header equals `"1"` (quoted decimal current version).
- **Mocked / real:** Real controller/service/repository, real PostgreSQL read and Jackson/Instant serialization. No mocks.
- **Teardown:** `@AfterEach` deletes all rows.

### Test: retrieve unknown UUID returns 404 problem details
- **Spec scenario:** environments / Retrieve an unknown environment returns not found
- **Arrange:** Integration context with `@Tag("integration")`; `@BeforeEach` deletes all rows; choose a random `UUID.randomUUID()` not inserted.
- **Act:** Send `GET /api/v1/environments/{unknownId}`.
- **Assert:** Status `404`; `Content-Type` is `application/problem+json`; body has `title`, `status: 404`, non-empty `detail`, and `instance` equal to `/api/v1/environments/{unknownId}`; no stack trace properties.
- **Mocked / real:** Real controller/service/repository and real PostgreSQL empty result. No mocks.
- **Teardown:** `@AfterEach` deletes all rows.

## Environment update — EnvironmentService + EnvironmentRepository conditional update (integration)

### Test: update replaces name and description and increments version ETag
- **Spec scenario:** environments / Update replaces name and description
- **Arrange:** Integration context with `@Tag("integration")`; `@BeforeEach` deletes all rows. Create an environment via `POST /api/v1/environments` with `{"name":"Stage","description":"Old"}`, capture `id`, `createdAt`, and pre-update `updatedAt`; verify its `ETag` is `"1"`.
- **Act:** Send `PUT /api/v1/environments/{id}` with `Content-Type: application/json`, optional absent `If-Match`, and body `{"name":"Production","description":"Live environment serving end users"}`.
- **Assert:** Status `200`; body `name == "Production"` and `description == "Live environment serving end users"`; body `createdAt` equals the captured creation timestamp (unchanged); body `updatedAt` is not earlier than the pre-update value (`!updatedAfter.isBefore(preUpdate)`); `ETag` header equals `"2"`; follow-up `GET` returns the updated values and ETag `"2"`.
- **Mocked / real:** Real controller/service/repository, real PostgreSQL atomic conditional `UPDATE ... RETURNING`, real `Clock`/timestamps. No mocks.
- **Teardown:** `@AfterEach` deletes all rows.

### Test: update keeping own name increments version and changes only description
- **Spec scenario:** environments / Update may keep the environment's own name
- **Arrange:** Integration context with `@Tag("integration")`; `@BeforeEach` deletes all rows. Create `{"name":"QA","description":"Old"}` and capture `id`; capture initial `ETag` `"1"`.
- **Act:** Send `PUT /api/v1/environments/{id}` with body `{"name":"QA","description":"New description"}` and no `If-Match` (or matching `"1"`).
- **Assert:** Status `200`; body `name == "QA"`, `description == "New description"`, `ETag` header equals `"2"` (version incremented by exactly one from the initial ETag).
- **Mocked / real:** Real API, service, repository, and PostgreSQL constraint check excluding the updated row. No mocks.
- **Teardown:** `@AfterEach` deletes all rows.

### Test: update omitting description clears it to null
- **Spec scenario:** environments / Update omitting description clears the description
- **Arrange:** Integration context with `@Tag("integration")`; `@BeforeEach` deletes all rows. Create an environment with `name = "Stage"` and `description = "Old"`, capture `id`.
- **Act:** Send `PUT /api/v1/environments/{id}` with body `{"name":"Stage"}` (description key absent).
- **Assert:** Status `200`; response body `description` is JSON `null`; follow-up `GET` also returns `description == null`; `ETag` is `"2"`.
- **Mocked / real:** Real controller/service/repository and real PostgreSQL nullable `description` column update. No mocks.
- **Teardown:** `@AfterEach` deletes all rows.

### Test: renaming to another environment's name returns 409 and leaves target unchanged
- **Spec scenario:** environments / Update rejects a name used by another environment
- **Arrange:** Integration context with `@Tag("integration")`; `@BeforeEach` deletes all rows. Insert via repository two rows: target `id = targetId` with `name = "Stage"`, `description = "Staging"`, `version = 1`; other row with `name = "Production"`, `description = "Live"`, `version = 1`. Capture target's `createdAt`, `updatedAt`, `ETag` (via GET `"1"`).
- **Act:** Send `PUT /api/v1/environments/{targetId}` with body `{"name":"Production","description":"Attempted rename"}`.
- **Assert:** Status `409`; response `Content-Type` is `application/problem+json` with `status: 409`, `title`, `detail`, `instance`; follow-up `GET /api/v1/environments/{targetId}` returns original `name == "Stage"`, `description == "Staging"`, unchanged `createdAt`/`updatedAt`, and `ETag` still `"1"`; the other `Production` row is unchanged.
- **Mocked / real:** Real API, real PostgreSQL unique constraint, real conditional update path. No mocks.
- **Teardown:** `@AfterEach` deletes all rows.

### Test: update unknown environment returns 404 problem details
- **Spec scenario:** environments / Update of an unknown environment returns not found
- **Arrange:** Integration context with `@Tag("integration")`; `@BeforeEach` deletes all rows; choose random `unknownId = UUID.randomUUID()`.
- **Act:** Send `PUT /api/v1/environments/{unknownId}` with valid body `{"name":"QA","description":"QA"}`.
- **Assert:** Status `404`; `Content-Type` is `application/problem+json`; body has `title`, `status: 404`, non-empty `detail`, and `instance` equal to `/api/v1/environments/{unknownId}`; `GET /api/v1/environments` remains empty (`[]`), proving no row was created.
- **Mocked / real:** Real controller/service/repository and real PostgreSQL conditional update returning zero rows followed by existence check. No mocks.
- **Teardown:** `@AfterEach` deletes all rows.

## Environment deletion — EnvironmentController + EnvironmentService + EnvironmentRepository (integration)

### Test: delete existing environment returns 204 and subsequent GET is 404
- **Spec scenario:** environments / Delete an existing environment
- **Arrange:** Integration context with `@Tag("integration")`; `@BeforeEach` deletes all rows. Insert an environment via repository (or POST) and capture its `id`; confirm `GET` returns `200`.
- **Act:** Send `DELETE /api/v1/environments/{id}` without `If-Match`.
- **Assert:** Status `204`; response body is empty (`Content-Length` `0` / no JSON content); subsequent `GET /api/v1/environments/{id}` returns status `404` with `Content-Type` `application/problem+json` and `status: 404`.
- **Mocked / real:** Real controller/service/repository and real PostgreSQL conditional delete. No mocks.
- **Teardown:** `@AfterEach` deletes all rows (already deleted by the act).

### Test: delete unknown environment returns 404 problem details
- **Spec scenario:** environments / Delete of an unknown environment returns not found
- **Arrange:** Integration context with `@Tag("integration")`; `@BeforeEach` deletes all rows; choose random `unknownId = UUID.randomUUID()`.
- **Act:** Send `DELETE /api/v1/environments/{unknownId}`.
- **Assert:** Status `404`; `Content-Type` is `application/problem+json`; body has `title`, `status: 404`, non-empty `detail`, and `instance` equal to `/api/v1/environments/{unknownId}`.
- **Mocked / real:** Real controller/service/repository and real PostgreSQL delete affecting zero rows followed by existence check. No mocks.
- **Teardown:** `@AfterEach` deletes all rows.

## Environment field validation — accepted boundaries (integration)

### Test: 36-character name and 500-character description are accepted verbatim
- **Spec scenario:** environments / Boundary lengths are accepted
- **Arrange:** Integration context with `@Tag("integration")`; `@BeforeEach` deletes all rows. Build `name` as exactly 36 non-blank characters (e.g. `"N".repeat(36)`) and `description` as exactly 500 characters (e.g. `"D".repeat(500)`).
- **Act:** Send `POST /api/v1/environments` with body `{"name":"<36 chars>","description":"<500 chars>"}`.
- **Assert:** Status `201`; returned `name` equals the 36-character string and `description` equals the 500-character string exactly (length checks plus equality); follow-up `GET` by returned id matches both values; `ETag` is `"1"`.
- **Mocked / real:** Real controller + Bean Validation provider + service + repository, real PostgreSQL `varchar(36)`/`varchar(500)` columns. No mocks.
- **Teardown:** `@AfterEach` deletes all rows.

### Test: non-blank name with surrounding spaces is stored and returned exactly
- **Spec scenario:** environments / Non-blank name whitespace is preserved exactly
- **Arrange:** Integration context with `@Tag("integration")`; `@BeforeEach` deletes all rows.
- **Act:** Send `POST /api/v1/environments` with body `{"name":" Stage "}`.
- **Assert:** Status `201`; returned `name` equals exactly `" Stage "` (leading and trailing spaces, length `7`); follow-up `GET` by id returns `" Stage "` unchanged; `ETag` is `"1"`.
- **Mocked / real:** Real controller/validation/service/repository and real PostgreSQL storage. No mocks; no trimming step exists in the real code.
- **Teardown:** `@AfterEach` deletes all rows.

## Request validation rejection — EnvironmentController + Bean Validation + ApiExceptionHandler (unit contract, standalone WebTestClient + mocked service)

### Test: missing or empty name returns 400 REQUIRED field error and never creates
- **Spec scenario:** environments / Missing or empty name is rejected
- **Arrange:** JUnit 5 + Mockito; bind a standalone `WebTestClient` to the real `EnvironmentController` and real `ApiExceptionHandler`/`ProblemFactory`, with a mocked `EnvironmentService` injected; enable the real Jakarta Bean Validation provider and Jackson codec. Do not stub the create method to succeed (any service call should fail the verify).
- **Act:** Send two `POST /api/v1/environments` requests: one with body `{"name":""}`, one with body `{}` (name absent).
- **Assert:** Both responses have status `400` and `Content-Type: application/problem+json`; each response's `errors` array contains an entry with `field == "name"`, `code == "REQUIRED"` (non-empty), and non-empty `message` (exact deterministic code from design); `verifyNoInteractions(mockService)` confirms no environment is created.
- **Mocked / real:** Mocked: `EnvironmentService` via Mockito. Real: controller, Bean Validation annotations/provider, Jackson decoder, `ApiExceptionHandler`, `FieldError`, `ProblemFactory`. No database/network/Testcontainers (unit test).
- **Teardown:** Mockito mocks reset per test (`@ExtendWith(MockitoExtension.class)`); no infrastructure cleanup.

### Test: whitespace-only name returns 400 name field error
- **Spec scenario:** environments / Whitespace-only name is rejected
- **Arrange:** Same standalone WebTestClient harness (real controller, real validation + advice) with mocked `EnvironmentService`; no service stubs.
- **Act:** Send `POST /api/v1/environments` with body `{"name":"   "}`.
- **Assert:** Status `400`; `Content-Type` is `application/problem+json`; `status` field is `400`; `errors` contains an entry with `field == "name"`, non-empty `code` (`REQUIRED`) and non-empty `message`; service is never invoked (`verifyNoInteractions`).
- **Mocked / real:** Mocked: `EnvironmentService` (Mockito). Real: controller, `@NotBlank` validation, Jackson decoder, `ApiExceptionHandler`. No infra.
- **Teardown:** Mockito resets per test; none.

### Test: 37-character name returns 400 INVALID_LENGTH field error
- **Spec scenario:** environments / Name longer than 36 characters is rejected
- **Arrange:** Same standalone WebTestClient harness with mocked `EnvironmentService`; build `name = "N".repeat(37)`.
- **Act:** Send `POST /api/v1/environments` with body `{"name":"<37 chars>"}`.
- **Assert:** Status `400`; `Content-Type` is `application/problem+json`; `errors` contains an entry with `field == "name"` and `code == "INVALID_LENGTH"` (non-empty `message`); service is never invoked.
- **Mocked / real:** Mocked: `EnvironmentService` via Mockito. Real: controller, `@Size(max = 36)` validation, Jackson decoder, `ApiExceptionHandler`. No database/network.
- **Teardown:** Mockito resets per test; none.

### Test: 501-character description returns 400 MAX_LENGTH field error
- **Spec scenario:** environments / Description longer than 500 characters is rejected
- **Arrange:** Same standalone WebTestClient harness with mocked `EnvironmentService`; body name `"QA"` and `description = "D".repeat(501)`.
- **Act:** Send `POST /api/v1/environments` with `{"name":"QA","description":"<501 chars>"}`.
- **Assert:** Status `400`; `Content-Type` is `application/problem+json`; `errors` contains an entry with `field == "description"` and `code == "MAX_LENGTH"` (non-empty `message`); service is never invoked.
- **Mocked / real:** Mocked: `EnvironmentService` via Mockito. Real: controller, `@Size(max = 500)` validation, Jackson decoder, `ApiExceptionHandler`. No database/network.
- **Teardown:** Mockito resets per test; none.

## Request decoding and malformed-request contract (unit contract, standalone WebTestClient + mocked service)

### Test: allowed fields only decode and reach the service with a 201 response
- **Spec scenario:** environments / Valid request containing only allowed fields is accepted
- **Arrange:** Standalone `WebTestClient` bound to real `EnvironmentController` + real `ApiExceptionHandler` with real validation and Jackson decoder; mock `EnvironmentService` create operation to return a response fixture (fixed UUID, `name == "Canary"`, `description == "Canary testing"`, fixed instants, version `1`).
- **Act:** Send `POST /api/v1/environments` with `Content-Type: application/json` and body `{"name":"Canary","description":"Canary testing"}`.
- **Assert:** Status `201`; `Location` ends with `/api/v1/environments/{fixtureId}` and `ETag` is `"1"`; Mockito `verify` (or `ArgumentCaptor`) confirms the mocked service received exactly `EnvironmentRequest("Canary","Canary testing")` once and no validation errors were produced.
- **Mocked / real:** Mocked: `EnvironmentService` (returns fixture; verifies decoded arguments). Real: WebFlux request decoding of known properties, controller routing, Bean Validation, response mapping/serialization. No database (unit contract).
- **Teardown:** Mockito resets per test; none.

### Test: syntactically invalid JSON returns 400 problem details without field errors
- **Spec scenario:** environments / Malformed JSON body is rejected
- **Arrange:** Standalone `WebTestClient` bound to real `EnvironmentController` + real `ApiExceptionHandler`, mocked `EnvironmentService`; no service stubs.
- **Act:** Send `POST /api/v1/environments` with `Content-Type: application/json` and body `{"name":"QA",` (unterminated object).
- **Assert:** Status `400`; `Content-Type` is `application/problem+json`; body contains `title`, `status == 400`, non-empty `detail`, and `instance == "/api/v1/environments"`; no field-error entries are required/expected; `verifyNoInteractions(mockService)` proves the service was never called.
- **Mocked / real:** Mocked: `EnvironmentService`. Real: WebFlux JSON decoder, `ApiExceptionHandler` mapping of `ServerWebInputException`/`DecodingException`. No database/network.
- **Teardown:** Mockito resets per test; none.

### Test: unsupported content type text/plain returns 400 problem details
- **Spec scenario:** environments / Unsupported content type is rejected
- **Arrange:** Standalone `WebTestClient` bound to real `EnvironmentController` + real `ApiExceptionHandler`, mocked `EnvironmentService`.
- **Act:** Send `POST /api/v1/environments` with `Content-Type: text/plain` and body `name=QA`.
- **Assert:** Status `400` (not `415`); `Content-Type` is `application/problem+json`; body has `title`, `status == 400`, `detail`, and `instance == "/api/v1/environments"`; service is never invoked.
- **Mocked / real:** Mocked: `EnvironmentService`. Real: WebFlux content negotiation and `ApiExceptionHandler` mapping of `UnsupportedMediaTypeStatusException` to 400. No database.
- **Teardown:** Mockito resets per test; none.

### Test: non-UUID path segment returns 400 problem details with INVALID_UUID error
- **Spec scenario:** environments / Invalid UUID in the path is rejected
- **Arrange:** Standalone `WebTestClient` bound to real `EnvironmentController` + real `ApiExceptionHandler`, mocked `EnvironmentService`.
- **Act:** Send `GET /api/v1/environments/not-a-uuid`.
- **Assert:** Status `400`; `Content-Type` is `application/problem+json`; body `status == 400`; `errors` contains an entry with `field == "environmentId"` and `code == "INVALID_UUID"` (non-empty `message`); service is never invoked.
- **Mocked / real:** Mocked: `EnvironmentService`. Real: WebFlux path-variable UUID conversion and `ApiExceptionHandler`/`ProblemFactory` mapping. No database.
- **Teardown:** Mockito resets per test; none.

### Test: unknown JSON property color returns 400 UNKNOWN_PROPERTY field error
- **Spec scenario:** environments / Unknown JSON property is rejected
- **Arrange:** Full-stack integration context with `@Tag("integration")` and production Jackson/decoder configuration (fail-on-unknown-properties enabled); `@BeforeEach` deletes all rows from PostgreSQL.
- **Act:** Send `POST /api/v1/environments` with `Content-Type: application/json` and body `{"name":"QA","color":"blue"}`.
- **Assert:** Status `400`; `Content-Type` is `application/problem+json`; `errors` contains an entry with `field == "color"`, non-empty `code` (`UNKNOWN_PROPERTY`), and non-empty `message`; no environment named `QA` exists (`GET /api/v1/environments` is empty).
- **Mocked / real:** Real Spring Boot WebFlux/Jackson decoder configuration, real controller, real `ApiExceptionHandler`, real PostgreSQL just to run the app context. No mocks; production decoder config is deliberately not replaced.
- **Teardown:** `@AfterEach` deletes all rows; Testcontainers stops after class.

## Optimistic concurrency — HTTP API + conditional persistence (integration)

### Test: create returns ETag 1 and body contains exactly five properties
- **Spec scenario:** environments / Create starts at version one and body has no version field
- **Arrange:** Integration context with `@Tag("integration")`; `@BeforeEach` deletes all rows.
- **Act:** Send `POST /api/v1/environments` with body `{"name":"QA","description":"Quality assurance"}`.
- **Assert:** Status `201`; `ETag` header equals `"1"`; parsed JSON object's key set is exactly `{id, name, description, createdAt, updatedAt}` (size `5`, `version` absent, no other keys); follow-up `GET` returns `ETag` `"1"` and the same five-property shape.
- **Mocked / real:** Real controller/service/repository, real PostgreSQL `version` column default `1`, real Jackson serialization excluding `version`. No mocks.
- **Teardown:** `@AfterEach` deletes all rows.

### Test: update with matching If-Match 1 returns 200 and ETag 2
- **Spec scenario:** environments / Update with matching If-Match succeeds and increments the version
- **Arrange:** Integration context with `@Tag("integration")`; `@BeforeEach` deletes all rows. Create an environment via POST and capture `id`; assert its current `ETag` is `"1"`.
- **Act:** Send `PUT /api/v1/environments/{id}` with `If-Match: "1"` and valid body `{"name":"Production","description":"Live"}`.
- **Assert:** Status `200`; `ETag` header equals `"2"`; follow-up `GET` returns `ETag` `"2"` and updated body.
- **Mocked / real:** Real API, real service, real PostgreSQL atomic conditional update on `version = 1`, real response headers. No mocks.
- **Teardown:** `@AfterEach` deletes all rows.

### Test: update with stale If-Match 1 on version 2 returns 412 and leaves state unchanged
- **Spec scenario:** environments / Update with stale If-Match is rejected
- **Arrange:** Integration context with `@Tag("integration")`; `@BeforeEach` deletes all rows. Create env `{"name":"Stage","description":"Original"}`; send one PUT to increment to `ETag` `"2"` with stored name/description `"Stage"`/`"Original"` (or save a version-2 row); capture current `GET` body and ETag `"2"`.
- **Act:** Send `PUT /api/v1/environments/{id}` with `If-Match: "1"` and body `{"name":"ShouldNotApply","description":"Stale"}`.
- **Assert:** Status `412`; `Content-Type` is `application/problem+json` with `title`, `status: 412`, `detail`, `instance`; subsequent `GET /api/v1/environments/{id}` returns `name == "Stage"`, `description == "Original"`, and `ETag` still `"2"` (name, description, and version unchanged).
- **Mocked / real:** Real API, real service, real PostgreSQL conditional update with zero rows matched and existence check; no mock repository. No mocks.
- **Teardown:** `@AfterEach` deletes all rows.

### Test: update without If-Match proceeds and increments version
- **Spec scenario:** environments / Update without If-Match proceeds
- **Arrange:** Integration context with `@Tag("integration")`; `@BeforeEach` deletes all rows. Create env with body `{"name":"Stage","description":"Old"}`; capture `id` and initial `ETag` `"1"`.
- **Act:** Send `PUT /api/v1/environments/{id}` with no `If-Match` header and body `{"name":"Stage","description":"New"}`.
- **Assert:** Status `200`; `ETag` header equals `"2"` (incremented by one from `"1"`); follow-up `GET` shows version `"2"` and description `"New"`.
- **Mocked / real:** Real controller/service/repository and real PostgreSQL update with `expectedVersion IS NULL` branch. No mocks.
- **Teardown:** `@AfterEach` deletes all rows.

### Test: delete with matching If-Match 1 returns 204 and removes the environment
- **Spec scenario:** environments / Delete with matching If-Match succeeds
- **Arrange:** Integration context with `@Tag("integration")`; `@BeforeEach` deletes all rows. Create an environment via POST and verify `ETag` is `"1"`; capture `id`.
- **Act:** Send `DELETE /api/v1/environments/{id}` with `If-Match: "1"`.
- **Assert:** Status `204` with empty body; subsequent `GET /api/v1/environments/{id}` returns `404` problem+json; `GET /api/v1/environments` no longer contains `{id}`.
- **Mocked / real:** Real API, real service, real PostgreSQL conditional delete matching `version = 1`. No mocks.
- **Teardown:** `@AfterEach` deletes remaining rows.

### Test: delete with stale If-Match 1 on version 2 returns 412 and keeps row
- **Spec scenario:** environments / Delete with stale If-Match is rejected
- **Arrange:** Integration context with `@Tag("integration")`; `@BeforeEach` deletes all rows. Create env, then update once so current `ETag` is `"2"`; capture `id`.
- **Act:** Send `DELETE /api/v1/environments/{id}` with `If-Match: "1"`.
- **Assert:** Status `412`; `Content-Type` is `application/problem+json` with `title`, `status: 412`, `detail`, `instance`; subsequent `GET /api/v1/environments/{id}` returns `200` with `ETag` still `"2"` (environment still exists).
- **Mocked / real:** Real API, real service, real PostgreSQL conditional delete with zero rows matched and existence check. No mocks.
- **Teardown:** `@AfterEach` deletes all rows.

## RFC 7807 error contract — EnvironmentController + ApiExceptionHandler (unit contract, standalone WebTestClient + mocked service)

### Test: create and update validation failures return 400 with field error entries
- **Spec scenario:** environments / Validation error returns field error entries
- **Arrange:** Standalone `WebTestClient` bound to real `EnvironmentController` + real `ApiExceptionHandler` with real Bean Validation and Jackson decoder; mocked `EnvironmentService`. Build a multi-violation create body `{"description":"<501 chars>"}` (name missing) and a multi-violation update body `{"name":"","description":"<501 chars>"}` for a fixed UUID path.
- **Act:** Send the invalid `POST /api/v1/environments` and the invalid `PUT /api/v1/environments/{uuid}`.
- **Assert:** Both responses have status `400` and `Content-Type` `application/problem+json`; each response body has `title`, `status == 400`, `detail`, `instance`, and a non-empty `errors` array; every entry in both `errors` arrays contains non-empty `field`, non-empty `code`, and non-empty `message` (for the created body, entries for `name` with `REQUIRED` and `description` with `MAX_LENGTH` are asserted); service is never invoked for either request.
- **Mocked / real:** Mocked: `EnvironmentService` via Mockito. Real: controller routing, Bean Validation constraints/provider, Jackson decoding, `ApiExceptionHandler` RFC 7807 mapping to `application/problem+json`. No database/network.
- **Teardown:** Mockito resets per test; none.

### Test: not-found problem details include instance and no stack trace or class names
- **Spec scenario:** environments / Not-found error returns problem details without stack trace
- **Arrange:** Standalone `WebTestClient` bound to real `EnvironmentController` + real `ApiExceptionHandler`/`ProblemFactory`; mock `EnvironmentService` so any get-by-id call returns `Mono.error(new EnvironmentNotFoundException(unknownId))` (or throws the equivalent typed exception used by the service); fixed `unknownId = UUID.randomUUID()`.
- **Act:** Send `GET /api/v1/environments/{unknownId}`.
- **Assert:** Status `404`; `Content-Type` `application/problem+json`; body `status == 404`, `instance == "/api/v1/environments/{unknownId}"`; raw JSON has no `stackTrace` and no `trace` properties; `detail` does not contain `"EnvironmentNotFoundException"` or `"io.featurix"`; body has non-empty `title` and `detail`.
- **Mocked / real:** Mocked: `EnvironmentService` (throws typed core exception). Real: controller exception propagation, `ApiExceptionHandler`, `ProblemFactory`, Jackson problem serialization. No database/network.
- **Teardown:** Mockito resets per test; none.

## Unauthenticated access — full Spring Boot app (integration)

### Test: list without Authorization header returns 200, not 401 or 403
- **Spec scenario:** environments / Read without credentials succeeds
- **Arrange:** Integration context with `@Tag("integration")`; `@BeforeEach` deletes all rows and inserts one fixture environment via `EnvironmentRepository.save`; ensure request builder sets no `Authorization` header.
- **Act:** Send `GET /api/v1/environments` with no `Authorization` header.
- **Assert:** Status `200` (explicitly assert status is not `401` and not `403`); response is a JSON array containing the fixture environment.
- **Mocked / real:** Real Spring Boot application with the actual security configuration (none in this change), real WebFlux filters, controller, repository, and PostgreSQL Testcontainer. No mocks; auth is not stubbed.
- **Teardown:** `@AfterEach` deletes all rows; Testcontainers stops after class.

### Test: create without Authorization header returns 201, not 401 or 403
- **Spec scenario:** environments / Write without credentials succeeds
- **Arrange:** Integration context with `@Tag("integration")`; `@BeforeEach` deletes all rows; ensure request builder sets no `Authorization` header.
- **Act:** Send `POST /api/v1/environments` with `Content-Type: application/json` and valid body `{"name":"NoAuth","description":"No credentials"}` and no `Authorization` header.
- **Assert:** Status `201` (explicitly assert status is not `401` and not `403`); body `name == "NoAuth"`; `Location` ends with `/api/v1/environments/{id}` and `ETag` is `"1"`; the row exists via `GET`.
- **Mocked / real:** Real Spring Boot application, real WebFlux security chain absence, real controller/service/repository, real PostgreSQL Testcontainer. No mocks.
- **Teardown:** `@AfterEach` deletes all rows; Testcontainers stops after class.
