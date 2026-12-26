# End-to-End Test Plan

> **Status: executed on 2026-12-26, all exit criteria met.** Results are in section 4. The run was carried out outside the authoring session and reported to it.

## 1. Journeys

All tests are in `tests/e2e/environments.spec.ts`. No credentials are sent by any journey.

### Journey: fresh system exposes the four default environments
- **GIVEN** a freshly migrated deployment
- **WHEN** an anonymous client lists environments
- **THEN** 200 JSON with exactly `Dev`, `Production`, `Stage`, `Test`, their descriptions, distinct UUIDs and UTC timestamps
- **Test:** `tests/e2e/environments.spec.ts` :: `fresh system exposes the four default environments`

### Journey: a seeded name cannot be taken
- **GIVEN** the seeded `Dev` environment
- **WHEN** a client creates another `Dev`
- **THEN** 409 problem+json and the list is unchanged
- **Test:** `tests/e2e/environments.spec.ts` :: `a seeded name cannot be taken`

### Journey: an environment lives through create, read, list, update and delete
- **GIVEN** an anonymous client and an unused name
- **WHEN** it creates, reads, lists, updates and deletes the environment
- **THEN** 201 with `Location`, `ETag "1"` and the five-property body; reads match the create response exactly; update gives 200, `ETag "2"`, same `createdAt`; delete gives an empty 204, then 404
- **Test:** `tests/e2e/environments.spec.ts` :: `an environment lives through create, read, list, update and delete`

### Journey: environments are listed in name order
- **GIVEN** two environments created in reverse name order
- **WHEN** the client lists environments
- **THEN** 200 and the earlier name comes first
- **Test:** `tests/e2e/environments.spec.ts` :: `environments are listed in name order`

### Journey: names and descriptions are stored exactly as submitted
- **GIVEN** an existing mixed-case name
- **WHEN** the client creates a padded lower-case variant and a 36/500-character environment
- **THEN** both are 201 and read back unchanged; an omitted description is `null`
- **Test:** `tests/e2e/environments.spec.ts` :: `names and descriptions are stored exactly as submitted`

### Journey: duplicate names are rejected on create and rename
- **GIVEN** two environments
- **WHEN** the client creates, then renames, using a taken name
- **THEN** both are 409 problem+json and body and `ETag` are unchanged
- **Test:** `tests/e2e/environments.spec.ts` :: `duplicate names are rejected on create and rename`

### Journey: concurrent creates of one name produce a single environment
- **GIVEN** an unused name
- **WHEN** two requests create it at the same time
- **THEN** statuses are one 201 and one 409, and one row exists
- **Test:** `tests/e2e/environments.spec.ts` :: `concurrent creates of one name produce a single environment`

### Journey: a stale If-Match cannot update or delete
- **GIVEN** an environment at version 2
- **WHEN** the client updates and deletes with `If-Match: "1"`
- **THEN** both are 412 problem+json with state unchanged; `If-Match: "2"` deletes with 204
- **Test:** `tests/e2e/environments.spec.ts` :: `a stale If-Match cannot update or delete`

### Journey: unknown identifiers are not found
- **GIVEN** an identifier that was never issued
- **WHEN** the client reads, updates and deletes it
- **THEN** each is 404 problem+json with `instance` equal to the path and no internal details
- **Test:** `tests/e2e/environments.spec.ts` :: `unknown identifiers are not found`

### Journey: invalid fields are reported per field
- **GIVEN** payloads that each break one field rule
- **WHEN** the client submits them
- **THEN** 400 problem+json with the expected `errors[].field` and `code`
- **Test:** `tests/e2e/environments.spec.ts` :: `invalid fields are reported per field`

### Journey: malformed requests are bad requests
- **GIVEN** a client sending unreadable input
- **WHEN** it sends broken JSON, a `text/plain` body and a non-UUID identifier
- **THEN** each is 400 problem+json; the identifier case reports `INVALID_UUID`
- **Test:** `tests/e2e/environments.spec.ts` :: `malformed requests are bad requests`

### Journey: requests the API does not serve keep their HTTP status
- **GIVEN** the deployed HTTP surface
- **WHEN** the client uses an unrouted path, `PATCH` on the collection and `Accept: application/xml`
- **THEN** 404, 405 (with `Allow`) and 406, each problem+json
- **Test:** `tests/e2e/environments.spec.ts` :: `requests the API does not serve keep their HTTP status`

**Not covered here:** the empty-list scenario. It requires deleting every environment on the target, which is destructive on a deployed instance. `test-plan.md` covers it at integration level.

## 2. Environment
- **Target:** `BASE_URL`; the run fails at start if it is unset.
- **Fresh database:** `E2E_FRESH_DB=1` enables the two seed journeys. Without it they are skipped. Set it only for a newly migrated database.
- **Seed data:** journeys create `e2e-<run id>-…` environments and delete, by id, every one the server accepted, including unexpected successes. Seeded rows are never modified or deleted. An interrupted run can leave `e2e-` rows behind.
- **Secrets:** none needed by the suite; the API is unauthenticated.

Run from the repository root against a throwaway database (not the existing `featurix-db` container):

```sh
export DOCKER_HOST=unix://$HOME/.rd/docker.sock
docker run --rm -d --name featurix-e2e-db -p 55432:5432 \
  -e POSTGRES_DB=featurix -e POSTGRES_USER=featurix -e POSTGRES_PASSWORD=featurix postgres:16-alpine

# separate terminal
FEATURIX_DB_PORT=55432 ./mvnw -pl server/featurix-api -am spring-boot:run

cd tests/e2e && npm install
BASE_URL=http://localhost:8080 E2E_FRESH_DB=1 npm test

# afterwards: stop the application, then
docker stop featurix-e2e-db
```

Before running, confirm nothing else is already listening on port 8080, or the suite may write to that instance's database.

## 3. Exit Criteria
- With `E2E_FRESH_DB=1` on a new database: all 12 tests pass, none skipped.
- A second run against the same database without the flag: 10 pass, 2 skipped.
- No `e2e-` environments remain afterwards.

## 4. Results (2026-12-26)

Target: the application started with `spring-boot:run` against a throwaway `postgres:16-alpine`, using the section 2 commands (`npm install`, then `npm test`).

| Run | Passed | Failed | Skipped |
| :-- | --: | --: | --: |
| Fresh database, `E2E_FRESH_DB=1` | 12 | 0 | 0 |
| Same database, rerun without `E2E_FRESH_DB` | 10 | 0 | 2 |

- Afterwards only `Dev`, `Production`, `Stage` and `Test` remained.
- The application and the container were stopped.
- `tests/e2e/package-lock.json` was created by the install.
- No type-check was run beyond Playwright's own transpile.
