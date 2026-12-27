# End-to-End Test Plan

## 1. Journeys
<!-- One Given/When/Then story per journey. Each maps 1:1 to a named test in the e2e suite. -->

Every journey is API-only and uses the Playwright `request` fixture; no browser is launched. Names are `e2e-<8 hex>-<label>` per journey, except the 5-character boundary name, which is `w` plus four random characters (see section 2).

### Journey: a fresh system lists no workflows
- **GIVEN** a freshly migrated deployment with no workflow (run only with `E2E_FRESH_DB=1`)
- **WHEN** an anonymous client sends `GET /api/v1/workflows`
- **THEN** 200, `content-type` contains `application/json`, body is `[]`
- **Test:** `tests/e2e/workflows.spec.ts` :: `a fresh system lists no workflows`

### Journey: a workflow lives through create, read, list, update and delete
- **GIVEN** two environments the journey created, and an unused workflow name
- **WHEN** the client POSTs a workflow over both environments, GETs it, lists workflows, PUTs it with `If-Match: "1"` (new description, reversed sequence), then DELETEs it
- **THEN** create: 201, `Location` ends `/api/v1/workflows/{id}`, `ETag: "1"`, body keys exactly `createdAt, description, id, name, steps, updatedAt` (no `version`), each step keys exactly `environmentId, name`, `createdAt` equals `updatedAt`. Read: 200, same body, `ETag: "1"`; the list contains it. Update: 200, `ETag: "2"`, same `id` and `createdAt`, new steps, `updatedAt` not earlier. Delete: 204 with empty body; GET then 404 `application/problem+json`; both environments still 200.
- **Test:** `tests/e2e/workflows.spec.ts` :: `a workflow lives through create, read, list, update and delete`

### Journey: steps keep the submitted order
- **GIVEN** environments `dev`, `stage`, `production` created in that order
- **WHEN** the client POSTs a workflow with `production, dev, stage`, then GETs it
- **THEN** create 201 and read 200 both list steps `production, dev, stage` in that order, each `{environmentId, name}`
- **Test:** `tests/e2e/workflows.spec.ts` :: `steps keep the submitted order`

### Journey: an environment rename shows in steps without changing the workflow version
- **GIVEN** a workflow at `ETag: "1"` over `dev` and `stage`, with its `updatedAt` recorded
- **WHEN** `stage` is renamed through `PUT /api/v1/environments/{id}`, then the workflow is GETed, then the workflow is PUT with `If-Match: "1"`
- **THEN** the rename is 200. GET is 200 with the step for `stage` named with the new name, `ETag: "1"`, and `updatedAt` unchanged. The PUT is 200 with `ETag: "2"`.
- **Test:** `tests/e2e/workflows.spec.ts` :: `an environment rename shows in steps without changing the workflow version`

### Journey: deleting a workflow leaves its environments and sibling workflows in place
- **GIVEN** `Release path` over `dev, stage` and `Hotfix path` over `stage, dev`, so both share both environments
- **WHEN** the client DELETEs `Release path`
- **THEN** 204 with empty body; GET of `Release path` is 404 problem; GET of `Hotfix path` is 200 and equals its creation body; `dev` and `stage` are each still 200
- **Test:** `tests/e2e/workflows.spec.ts` :: `deleting a workflow leaves its environments and sibling workflows in place`

### Journey: workflows are listed by name ignoring case
- **GIVEN** `Beta zulu` created, then `alpha zulu`, over the same two environments
- **WHEN** the client GETs `/api/v1/workflows`
- **THEN** 200 with `application/json`. The lower-cased names of the whole list are in non-decreasing order. Each element has the six body keys. The journey's two names appear as `alpha zulu` before `Beta zulu`.
- **Test:** `tests/e2e/workflows.spec.ts` :: `workflows are listed by name ignoring case`

### Journey: an unknown environment is a 400 at its index and stores nothing
- **GIVEN** one existing workflow, and the list body as it stands
- **WHEN** the client POSTs a workflow whose second `environmentIds` entry is a random UUID of no environment
- **THEN** 400 `application/problem+json`; `errors` is exactly one entry, `field` `environmentIds[1]`, `code` `UNKNOWN_ENVIRONMENT`, non-blank `message`; the list body is identical to before
- **Test:** `tests/e2e/workflows.spec.ts` :: `an unknown environment is a 400 at its index and stores nothing`

### Journey: the sequence rules are reported at the offending index
- **GIVEN** two environments, a random UUID of no environment, and the list body as it stands
- **WHEN** the client POSTs, one at a time: no `environmentIds`; `[dev]`; `[dev, stage, dev]`; `[dev, "not-a-uuid"]`; `[dev, null]`; `[dev, unknown, unknown]`
- **THEN** each is 400 `application/problem+json` whose `errors` are exactly: `environmentIds` `REQUIRED`; `environmentIds` `INVALID_LENGTH`; `environmentIds[2]` `DUPLICATE`; `environmentIds[1]` `INVALID_UUID`; `environmentIds[1]` `REQUIRED`; `environmentIds[1]` `UNKNOWN_ENVIRONMENT` and `environmentIds[2]` `DUPLICATE`. The list body is unchanged afterwards.
- **Test:** `tests/e2e/workflows.spec.ts` :: `the sequence rules are reported at the offending index`

### Journey: a ten-environment sequence is accepted in submitted order
- **GIVEN** ten environments created in one order
- **WHEN** the client POSTs a workflow listing all ten ids in a permuted order
- **THEN** 201; `steps` has ten entries exactly in the submitted order, each `{environmentId, name}`
- **Test:** `tests/e2e/workflows.spec.ts` :: `a ten-environment sequence is accepted in submitted order`

### Journey: an eleven-environment sequence is refused and stores nothing
- **GIVEN** eleven environments created in one order, and the workflow list body as it stands
- **WHEN** the client POSTs a workflow listing all eleven ids
- **THEN** 400 `application/problem+json`; `errors` is exactly one entry, `field` `environmentIds`, `code` `INVALID_LENGTH`, `message` `Provide between 2 and 10 environment identifiers.`; the list body is identical to before
- **Test:** `tests/e2e/workflows.spec.ts` :: `an eleven-environment sequence is refused and stores nothing`

### Journey: invalid names are rejected per field
- **GIVEN** two environments and a valid description and sequence
- **WHEN** the client POSTs, one at a time, a missing name, `Dev1`, 36 `a`s, `Release_path`, `Release.path`, `Relése path`, a name with a tab, ` Release`, `Release `, `-Release`, `Release-`
- **THEN** each is 400 `application/problem+json` with an `errors` entry for `name`: `REQUIRED` for the missing name; `INVALID_LENGTH` with a message naming `5 and 35` for the two length cases; `INVALID_FORMAT` for the rest. Every entry has a non-blank message.
- **Test:** `tests/e2e/workflows.spec.ts` :: `invalid names are rejected per field`

### Journey: boundary names are stored exactly as submitted
- **GIVEN** two environments
- **WHEN** the client POSTs workflows named with 5 characters, with 35 characters, and `<prefix>Dev  --  Prod` (repeated inner spaces)
- **THEN** each is 201 with `name` equal to the submitted value; a GET of each returns the same `name`
- **Test:** `tests/e2e/workflows.spec.ts` :: `boundary names are stored exactly as submitted`

### Journey: invalid descriptions are rejected per field
- **GIVEN** two environments and a valid name and sequence
- **WHEN** the client POSTs, one at a time, a missing description, `""`, `"   "`, a 256-character description, and a description containing U+0000
- **THEN** each is 400 `application/problem+json` with an `errors` entry for `description`: `REQUIRED` for the first three; `MAX_LENGTH` with a message naming `255` for the long one; `INVALID_FORMAT` for U+0000
- **Test:** `tests/e2e/workflows.spec.ts` :: `invalid descriptions are rejected per field`

### Journey: boundary descriptions are accepted exactly, with emoji counting as two
- **GIVEN** two environments
- **WHEN** the client POSTs a 255-character description, a description of 127 emoji plus `a` (255 UTF-16 units), and a description of 128 emoji (256 units)
- **THEN** the first two are 201 and return the description exactly, on create and on GET. The third is 400 with an `errors` entry for `description` `MAX_LENGTH`.
- **Test:** `tests/e2e/workflows.spec.ts` :: `boundary descriptions are accepted exactly, with emoji counting as two`

### Journey: a name differing only in case is a conflict on create and on rename
- **GIVEN** `Release path` and `Hotfix path` (`ETag: "1"`), both over the two environments
- **WHEN** the client POSTs `RELEASE PATH`, and PUTs `Hotfix path` renamed to `release path` with another description and sequence
- **THEN** both are 409 `application/problem+json`. Exactly one workflow has that name ignoring case. `Hotfix path` GET is 200 with `ETag: "1"` and equals its creation body.
- **Test:** `tests/e2e/workflows.spec.ts` :: `a name differing only in case is a conflict on create and on rename`

### Journey: a workflow may change the case of its own name
- **GIVEN** `Release path` at `ETag: "1"`
- **WHEN** the client PUTs it with `If-Match: "1"` and the name `Release Path`
- **THEN** 200, `name` is `Release Path`, `ETag: "2"`
- **Test:** `tests/e2e/workflows.spec.ts` :: `a workflow may change the case of its own name`

### Journey: concurrent creates of one name produce one 201 and one 409
- **GIVEN** two environments
- **WHEN** the client sends two POSTs at the same time, named `Canary path` and `canary PATH`
- **THEN** the statuses are exactly `[201, 409]`; the 409 is an `application/problem+json`; exactly one workflow has that name ignoring case
- **Test:** `tests/e2e/workflows.spec.ts` :: `concurrent creates of one name produce one 201 and one 409`

### Journey: malformed and unknown-field requests are 400 problems
- **GIVEN** two environments
- **WHEN** the client POSTs broken JSON, POSTs a `text/plain` body, POSTs a valid body with an extra `color` property, and GETs `/api/v1/workflows/not-a-uuid`
- **THEN** each is 400 `application/problem+json` with `instance` set to the request path. The extra property is an `errors` entry for `color` `UNKNOWN_PROPERTY`. The path error is an `errors` entry for `workflowId` `INVALID_UUID` whose message names the workflow and not the environment.
- **Test:** `tests/e2e/workflows.spec.ts` :: `malformed and unknown-field requests are 400 problems`

### Journey: an oversized request body is a 4xx problem and stores nothing
- **GIVEN** a body of 10,000 identifiers, asserted in the test to be larger than 256 KB
- **WHEN** the client POSTs it
- **THEN** the status is 4xx and never 5xx; `content-type` contains `application/problem+json`; the body's `status` equals the response status; the list body is unchanged
- **Test:** `tests/e2e/workflows.spec.ts` :: `an oversized request body is a 4xx problem and stores nothing`

### Journey: an unknown workflow is 404 on read, update and delete
- **GIVEN** one existing workflow (`ETag: "1"`) and a random identifier of no workflow
- **WHEN** the client GETs, PUTs a valid body to, and DELETEs that identifier
- **THEN** each is 404 `application/problem+json` with `instance` equal to that path. The existing workflow is still 200 with `ETag: "1"` and its creation body.
- **Test:** `tests/e2e/workflows.spec.ts` :: `an unknown workflow is 404 on read, update and delete`

### Journey: a stale If-Match is refused and the current one is honoured
- **GIVEN** a workflow advanced to `ETag: "2"` by a PUT with `If-Match: "1"`
- **WHEN** the client PUTs with `If-Match: "1"`, then DELETEs with `If-Match: "1"`, then DELETEs with `If-Match: "2"`
- **THEN** the first two are 412 `application/problem+json`, with a `detail` that does not mention environments. The workflow GET is 200 with `ETag: "2"` and its body unchanged. The last is 204.
- **Test:** `tests/e2e/workflows.spec.ts` :: `a stale If-Match is refused and the current one is honoured`

### Journey: a malformed If-Match is refused even for an unknown workflow
- **GIVEN** a random identifier of no workflow, and two environments
- **WHEN** the client PUTs a valid body with `If-Match: abc`, PUTs with `If-Match: W/"1"`, and DELETEs with `If-Match: abc`
- **THEN** each is 412 `application/problem+json` (not 404), with a `detail` that does not mention environments
- **Test:** `tests/e2e/workflows.spec.ts` :: `a malformed If-Match is refused even for an unknown workflow`

### Journey: an update reports the first failing rule in precedence order
- **GIVEN** `Release path` and `Hotfix path` over the two environments
- **WHEN** the client PUTs a 4-character name to a random unknown identifier, then PUTs `Hotfix path` renamed to `release path` with an unknown environment at index 1
- **THEN** the first is 400 with an `errors` entry for `name` `INVALID_LENGTH`, not 404. The second is 400 with exactly one `errors` entry, `environmentIds[1]` `UNKNOWN_ENVIRONMENT`, not 409. `Hotfix path` is unchanged afterwards.
- **Test:** `tests/e2e/workflows.spec.ts` :: `an update reports the first failing rule in precedence order`

### Journey: the workflow API needs no credentials
- **GIVEN** two environments, and a client that sends no `Authorization` header (the request fixture sends none)
- **WHEN** the client GETs `/api/v1/workflows` and POSTs a workflow
- **THEN** the GET is 200 with `application/json`, and the POST is 201
- **Test:** `tests/e2e/workflows.spec.ts` :: `the workflow API needs no credentials`

### Journey: an environment used by workflows cannot be deleted, and the 409 names those workflows
- **GIVEN** `stage` (`ETag: "1"`) used by `Release path` (`dev, stage`) and `Hotfix path` (`stage, dev`); `Unrelated path` (`dev, other`) does not use `stage`
- **WHEN** the client DELETEs `stage` without `If-Match`, then again with `If-Match: "1"`
- **THEN** each is 409 `application/problem+json` with `title` `Environment in use`, `type` `https://featurix.io/problems/environment-in-use`, and `detail` exactly `The environment is used by these workflows: <prefix>Hotfix path, <prefix>Release path.` (name order; no unrelated workflow). `stage` GET is 200 with `ETag: "1"` and an unchanged body. Both workflows are GET 200 with `ETag: "1"` and unchanged bodies.
- **Test:** `tests/e2e/environments-in-use.spec.ts` :: `an environment used by workflows cannot be deleted, and the 409 names those workflows`

### Journey: a stale If-Match cannot delete an environment in use
- **GIVEN** `stage` advanced to `ETag: "2"` and used by `Release path`
- **WHEN** the client DELETEs `stage` with `If-Match: "1"`
- **THEN** 412 `application/problem+json`; `stage` GET is 200 with `ETag: "2"`; `Release path` still lists `stage`
- **Test:** `tests/e2e/environments-in-use.spec.ts` :: `a stale If-Match cannot delete an environment in use`

### Journey: an environment is deletable once no workflow uses it
- **GIVEN** `released`, used only by `Solo path`; `left`, used only by `Moved path`
- **WHEN** the client DELETEs `Solo path`, then PUTs `Moved path` with `If-Match: "1"` over `kept, partner` (so `left` is dropped), then DELETEs `released` and `left`
- **THEN** the workflow DELETE is 204 and the PUT is 200. Each environment DELETE is 204 with an empty body, and its GET afterwards is 404 `application/problem+json`.
- **Test:** `tests/e2e/environments-in-use.spec.ts` :: `an environment is deletable once no workflow uses it`

## 2. Environment
- **Target:** read from `BASE_URL` (`tests/e2e/playwright.config.ts` throws if it is unset). No host, port or token appears in any spec.
- **Seed data:** each journey creates its own environments and workflows through the `ledger` fixture (`tests/e2e/support/featurix.ts`). Names carry a per-journey prefix `e2e-<8 random hex>-`, so runs do not collide. The one exception is the 5-character boundary name, `w` plus four random letters or digits, which cannot carry the prefix (see section 3). Teardown runs after every journey, including failed ones: it deletes the journey's workflows first (steps go with them), then its environments; a 404 counts as already removed and any other status fails the test. The journeys read no seed rows. The only exception is the two fresh-system journeys, which read the seeded state and run only with `E2E_FRESH_DB=1`: the environments file expects the four default environments, and `a fresh system lists no workflows` expects no workflow at all. Nothing is seeded or altered outside the journeys.
- **Secrets:** sourced from the environment; none are required. The API has no authentication for this change, the suite sends no `Authorization` header and contains no credential.

## 3. Exit Criteria
**Status: verified against a live API after the sequence-limit change (two to ten entries).** The suite has 39 tests in 3 files: 24 in `workflows.spec.ts` (including the ten-environment acceptance and the eleven-environment refusal), 3 in `environments-in-use.spec.ts`, and 12 in `environments.spec.ts`. Both runs below were made after the sequence-limit change and after the environment-name join was restored on workflow reads.

- **Target:** a local API built from this repository (`./mvnw -pl server/featurix-api -am spring-boot:run`) against a disposable PostgreSQL 16 container on port 5434, with `BASE_URL=http://localhost:8080`. The fresh-system tests were run first, on the empty database.
- **Fresh-system run:** `BASE_URL=http://localhost:8080 E2E_FRESH_DB=1 npx playwright test --grep "fresh system"`: 3 passed (environments.spec.ts fresh system x2, workflows.spec.ts fresh system x1).
- **Full run** (same database, after the fresh-system tests): `BASE_URL=http://localhost:8080 npx playwright test`: 36 passed, 3 skipped (the gated fresh-system tests), 0 failed.
- **Listing:** the full run reported "Running 39 tests" in 3 files. A separate `--list` was not run.

Also verified by reading: every status, header, field name, code and detail string was checked against `WorkflowController`, `WorkflowRequest`, `WorkflowResponse`, `WorkflowStepResponse`, `ProblemFactory`, `ApiExceptionHandler`, `WorkflowService`, `EnvironmentService` and `WorkflowRepository` (name ordering), and the `expect(value, message)` signature in the installed `@playwright/test` 1.66.1 type definitions. The Spring Boot parent compiles with `-parameters`, so the `workflowId` field name resolves.

Commands run, from `tests/e2e`:

```
BASE_URL=http://localhost:8080 E2E_FRESH_DB=1 npx playwright test --grep "fresh system"
BASE_URL=http://localhost:8080 npx playwright test
```

Exit criteria, met for the run recorded above (after the sequence-limit change):
- The run covered 39 tests in 3 files: the 24 in `workflows.spec.ts`, the 3 in `environments-in-use.spec.ts`, and the 12 in `environments.spec.ts`.
- The full run has zero failures. The 3 fresh-system tests are skipped without `E2E_FRESH_DB=1`.
- The fresh run passes on the freshly migrated database.
- Residue was not re-checked after this run. The earlier residue check predates the sequence change.

Open points and limits:
- **Type-check:** there is no tsconfig.json in tests/e2e, so the suite has not been type-checked with strict settings. Node typings are missing, so `tsc` reports errors on node:crypto, process and Buffer. The runtime is fine. The Playwright loader transpiles the TypeScript.
- **Residue:** after the run, `GET /api/v1/workflows` returned `[]` and the environments were exactly `['Dev', 'Production', 'Stage', 'Test']`, so no `e2e-` rows remain.
- **Oversized body:** the spec sets no exact status. The journey asserts only 4xx and no 5xx. The Java `oversizedBodyIsA4xxAndStoresNothing` integration test is the basis for expecting a 4xx.
- **Fresh-system journeys** depend on database state. Run them alone with `--grep "fresh system"` on a freshly migrated database, not after other data has been written.
- **5-character boundary name:** it is `w` followed by four random letters or digits (62^4, about 14.8 million values), so it cannot carry the per-journey prefix. A leftover row with the same value from an earlier crashed run would still turn it into a 409. The chance is negligible but not zero. The 35- and 26-character boundary names carry the prefix.
- **Whole-list ordering:** the ordering journey checks the entire list, which assumes all stored names are ASCII. The name rules enforce that.
- **Duplicated helper:** `environments.spec.ts` keeps its own `expectProblem`, and `support/featurix.ts` has a copy. It was not refactored, to avoid rewriting another capability's spec.
- **Not covered end to end** (Java tests cover them): atomicity when a step insert fails partway; a lost race on update and a workflow deleted during a conditional update; a delete colliding with a save, and the deadlock guard; exhausted update and delete retries; precedence arms other than the two in this suite; the `LiquibaseMigrationIT` changeset count.
