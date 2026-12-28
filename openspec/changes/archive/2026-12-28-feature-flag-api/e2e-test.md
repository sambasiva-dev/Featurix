# End-to-End Test Plan

Change: `feature-flag-api`. Template: `openspec/schemas/sdlc-workflow/templates/e2e-test.md`.

**Status: written, not run.** The suite exists under `tests/e2e/` and has not been executed. This session has no shell
tool, so neither `npx playwright test` nor a local instance could be started, and `openspec instructions e2e-test --json`
could not be run; the template was used directly. Nothing in this document is a measured result. The TypeScript has not
been compiled, so the first run may surface typing or syntax faults.

Sources read: `proposal.md`, `design.md` (Data & Contracts, D1 to D10), `specs/feature-flags/spec.md`,
`specs/workspaces/spec.md` (delta), `test-plan.md` (FIT-* and the scenario mapping), `test-status.md`, the implemented
`FeatureFlagController`, `FeatureFlagService` and `ProblemFactory`, and the existing suite in `tests/e2e/`
(`support/featurix.ts`, `workspaces.spec.ts`, `global-workspace.spec.ts`, `workflows-in-use.spec.ts`, `playwright.config.ts`).

Suite files:

- `tests/e2e/support/feature-flags.ts`: `FlagLedger` (per-journey rows, teardown), `flagBody`, `listFlags`, `readGlobal`,
  `FEATURES`, `FLAG_KEYS`.
- `tests/e2e/feature-flags-fresh.spec.ts`: the fresh-database journey (1 test).
- `tests/e2e/feature-flags.spec.ts`: the create, read, list, update, sharing, clash, race and request-handling journeys
  (19 tests).
- `tests/e2e/feature-flags-in-use.spec.ts`: the workspace delete refusal journeys (5 tests).

The shared `tests/e2e/support/featurix.ts` and the existing specs are unchanged. The suite follows their conventions:
API-only journeys use the Playwright `request` fixture, the base address comes from `BASE_URL`, each test opens with
`// GIVEN / // WHEN / // THEN` comments, and problems are asserted through `expectProblem` and `fieldError`.

## 1. Journeys

Each journey is one Playwright test with the same name. Scenario IDs (`S#`, `W#`) follow `test-plan.md`: `S#` is the
feature-flags scenario's position in `specs/feature-flags/spec.md`, and `W#` the workspaces delta's.

### Journey: a feature flag is created, read back and refused deletion, with the documented body
- **GIVEN** a workflow and the Payments team workspace
- **WHEN** the client creates `payments-api` with no status and `status-on` with status true, reads the first, then sends `DELETE`
- **THEN** the first create is 201 with `ETag` `"1"`, a `Location` ending in its id, the ten documented keys and no `version`, `name` `PAYMENTS-API`, `sharedWorkspaces` `[]`, `status` false, `createdAt` equal to `updatedAt`; the second is 201 with status true; the read returns the same body and `ETag` `"1"`; `DELETE` is 405 and the flag reads back unchanged
- **Scenarios:** S1, S3, S58, S59, S69, S87
- **Test:** `tests/e2e/feature-flags.spec.ts` :: `a feature flag is created, read back and refused deletion, with the documented body`

### Journey: invalid names, descriptions and statuses are refused per field, and nothing is stored
- **GIVEN** the Payments team workspace
- **WHEN** the client creates one flag per invalid value: a 2-character name, a 65-character name, `payments_api`, `payments.api`, `payments api`, `paymént-api`, `-payments`, `payments-`, a missing description, an empty one, a whitespace one, a 256-character one, one with U+0000, and `status` `"yes"`
- **THEN** each is a 400 problem whose only `errors` entry is for the field at fault; the workspace then lists no flag
- **Scenarios:** S5, S6, S7, S8, S10, S11, S12, S61
- **Test:** `tests/e2e/feature-flags.spec.ts` :: `invalid names, descriptions and statuses are refused per field, and nothing is stored`

### Journey: a flag must name a known owning workspace by identifier
- **GIVEN** the Payments team workspace
- **WHEN** the client creates flags with no `workspaceId`, a malformed one, an unknown well-formed one, and a `workspaceName` property
- **THEN** each is a 400 whose only `errors` entry is `workspaceId` (or `workspaceName`), and the unknown one carries code `UNKNOWN_WORKSPACE`; nothing is stored
- **Scenarios:** S2, S13, S14, S15
- **Test:** `tests/e2e/feature-flags.spec.ts` :: `a flag must name a known owning workspace by identifier`

### Journey: boundary names and a 255-character description are accepted and stored exactly
- **GIVEN** the Payments team workspace
- **WHEN** the client creates `a-b`, a 64-character letters-and-digits name, `Dev--api`, and a flag with a 255-character description
- **THEN** each is 201 with its name in uppercase (`A-B`, the 64-character name uppercased, `DEV--API`) and the description exactly; the workspace lists the four stored names in code-point order
- **Scenarios:** S4, S9
- **Test:** `tests/e2e/feature-flags.spec.ts` :: `boundary names and a 255-character description are accepted and stored exactly`

### Journey: an unknown feature flag is 404 on read and on update
- **GIVEN** an identifier that matches no flag
- **WHEN** the client reads it and sends a valid update for it
- **THEN** both are 404 problems whose `instance` is that path
- **Scenarios:** S70, S75
- **Test:** `tests/e2e/feature-flags.spec.ts` :: `an unknown feature flag is 404 on read and on update`

### Journey: the workspace filter returns owned and shared flags in name order, matched ignoring case
- **GIVEN** Payments team owns `PAY-API`; Search team owns `SHARED-TOGGLE`, shared with Payments team, and `SEARCH-ONLY`
- **WHEN** the client lists with `workspaceName` set to the Payments team name, then the same name in upper case, then `No such team`, then an identifier, then an empty value
- **THEN** both name lookups return `PAY-API` then `SHARED-TOGGLE` (equal arrays), and `SHARED-TOGGLE` names Payments team as shared; `SEARCH-ONLY` is absent; the unknown name and the identifier are 404 `UNKNOWN_WORKSPACE` on `workspaceName`; the empty value is a 400 on `workspaceName`
- **Scenarios:** S62, S63, S66, S67, S68 (partial: the code is pending open item S9, so only field and status are asserted)
- **Test:** `tests/e2e/feature-flags.spec.ts` :: `the workspace filter returns owned and shared flags in name order, matched ignoring case`

### Journey: a flag may be owned by Global, the default filter lists Global, and Global refuses deletion
- **GIVEN** Global's identifier (read through the list), and Payments team owning `PAY-API`
- **WHEN** the client creates `core-toggle` (with this run's prefix) owned by Global, lists with no filter, and deletes Global
- **THEN** the create is 201 with `workspaceId` Global; every flag in the default list is owned by Global, that run's flag is in it, and `PAY-API` is not; the delete is 409 with detail `The Global workspace cannot be deleted.` (the Global rule comes before the in-use rule), and Global reads back unchanged
- **Scenarios:** S16, S64 (partial: the shared instance may hold other Global flags, so the test asserts membership and ownership, not an exact list), workspace W8
- **Test:** `tests/e2e/feature-flags.spec.ts` :: `a flag may be owned by Global, the default filter lists Global, and Global refuses deletion`
- **Residue:** this journey leaves one Global-owned flag on the instance per run. See section 2.

### Journey: an update replaces the fields, honours If-Match, and keeps status when status is omitted
- **GIVEN** `payments-api` owned by Payments team at `ETag` `"1"`
- **WHEN** the client updates with `If-Match: "1"`, new fields, status true and a ROLE-BASED value; then updates with the stale `"1"`; then updates without `If-Match` and without `status`
- **THEN** the first is 200 with `ETag` `"2"`, `createdAt` unchanged and `updatedAt` not earlier; the stale one is 412 and the flag reads back at `"2"`; the last is 200 with `ETag` `"3"` and status still true
- **Scenarios:** S60, S71, S72, S73, S74
- **Test:** `tests/e2e/feature-flags.spec.ts` :: `an update replaces the fields, honours If-Match, and keeps status when status is omitted`

### Journey: value shapes are checked per type, and a rejected value stores nothing
- **GIVEN** the Payments team workspace
- **WHEN** the client creates one accepted value per type (BOOLEAN, ROLE-BASED with a duplicate, JWT-CLAIM, HTTP-HEADER, REQUEST-BODY with a single expression, and REQUEST-BODY with `(((`), then eleven rejected ones (a non-boolean, an extra property, an empty role list, a blank user, a JWT pair missing its value, an HTTP-HEADER missing its value, an empty and an attribute-only REQUEST-BODY, `PERCENTAGE`, `boolean`, and a missing value)
- **THEN** each accepted one is 201 with the normalised value (`["ADMIN","BETA_TESTER"]` after dedupe, `(((` stored verbatim); each rejected one is a 400 whose only entry is `value` or `type`; the workspace lists exactly the accepted names
- **Scenarios:** S38, S39, S40, S41, S42, S43, S44, S45, S46, S47, S48, S49
- **Test:** `tests/e2e/feature-flags.spec.ts` :: `value shapes are checked per type, and a rejected value stores nothing`

### Journey: a SCHEDULED value is a five-field UTC cron expression, and a timezone property is refused
- **GIVEN** the Payments team workspace
- **WHEN** the client creates `0 9 * * 1-5`, `5/15 * * * *` and `0 9-17/2 * * *`; then six-field, out-of-range, month-name, reversed-range and zero-step expressions; then a valid expression with a top-level `timezone`
- **THEN** the valid ones are 201 with the value unchanged; the invalid ones are 400 on `value`; the `timezone` request is 400 on `timezone` and nothing new is stored
- **Scenarios:** S50, S51, S52, S53, S54, S55, S56, S57, S57a
- **Test:** `tests/e2e/feature-flags.spec.ts` :: `a SCHEDULED value is a five-field UTC cron expression, and a timezone property is refused`

### Journey: a type change is accepted only when the value matches the new type
- **GIVEN** BOOLEAN flags `mode-switch` and `mode-locked`, each at `ETag` `"1"`
- **WHEN** `mode-switch` changes to HTTP-HEADER with a matching value; `mode-locked` changes to SCHEDULED keeping its BOOLEAN value
- **THEN** the first is 200 with the new type and value and `ETag` `"2"`; the second is a 400 on `value`, and `mode-locked` reads back as BOOLEAN at `"1"`
- **Scenarios:** S80, S81
- **Test:** `tests/e2e/feature-flags.spec.ts` :: `a type change is accepted only when the value matches the new type`

### Journey: a flag is shared in the submitted order, and the sharing rules are refused
- **GIVEN** Payments, Search and Billing team workspaces, and Global's identifier
- **WHEN** the client creates `MULTI-SHARE` shared with Search then Billing; then flags that name the owner, repeat Search, name Global, name an unknown workspace, or name `not-a-uuid`; then creates `RATE-LIMIT` shared with Search and updates it with the same share, then with Search listed twice; then creates `PAY-API` shared with Search and moves its owner to Search while keeping that share
- **THEN** `MULTI-SHARE` holds the two identifiers in order; each refused create is a 400 on the entry at fault (`SHARED_WITH_OWNER`, `DUPLICATE`, `GLOBAL_NOT_SHAREABLE`, `UNKNOWN_WORKSPACE`, or field only for the malformed one); the unchanged share updates to `"2"`; the repeat is a 400 `DUPLICATE` on `sharedWorkspaces[1]` with `RATE-LIMIT` unchanged; the owner move is a 400 `SHARED_WITH_OWNER` on `sharedWorkspaces[0]` with `PAY-API` at `"1"`; Search lists exactly `MULTI-SHARE`, `PAY-API`, `RATE-LIMIT` and Billing lists `MULTI-SHARE`
- **Scenarios:** S17, S18, S19, S20, S21, S22, S35, S36, S77
- **Test:** `tests/e2e/feature-flags.spec.ts` :: `a flag is shared in the submitted order, and the sharing rules are refused`

### Journey: a create is refused when its workspace already sees the name, and allowed in a workspace that does not
- **GIVEN** Payments team owns `PAYMENTS-API`, shared with Search team; Billing team has no flag
- **WHEN** Payments team creates `payments-api`; Search team creates `payments-api`; Billing team creates `payments-api`
- **THEN** the first two are 409 problems of type `feature-flag-name-clash` (title `Feature flag name clash`, detail naming `PAYMENTS-API`); Payments team and Search team each still see only `PAYMENTS-API`; the Billing create is 201 with name `PAYMENTS-API`
- **Scenarios:** S25 and S29 (the share is present; see section 3), S30, S26 (see section 3)
- **Test:** `tests/e2e/feature-flags.spec.ts` :: `a create is refused when its workspace already sees the name, and allowed in a workspace that does not`

### Journey: an update is refused when the target workspace already sees the name, and changes nothing
- **GIVEN** these clashes, each with its flags at `ETag` `"1"`: (a) Payments `CHECKOUT-API` and Search's own `CHECKOUT-API`; (b) Payments `CORE-SWITCH` shared to Search and Billing's own `CORE-SWITCH`; (c) Payments `CHARGE-API` shared to Billing and Search's `ORDERS` shared to Billing; (d) Payments `QUOTA-SVC` shared to Search and Billing's own `QUOTA-SVC`; (e) Payments `RATE-LIMIT` and Billing's own `RATE-LIMIT`
- **WHEN** each update is sent: (a) share to Search; (b) Billing's flag moved to Search; (c) `ORDERS` renamed to `charge-api` keeping its share to Billing; (d) Billing shares `QUOTA-SVC` with Search; (e) Billing shares `RATE-LIMIT` with Payments
- **THEN** each is a 409 problem, and each flag reads back exactly as before at `"1"`
- **Scenarios:** S27, S31, S32, S33, S34
- **Test:** `tests/e2e/feature-flags.spec.ts` :: `an update is refused when the target workspace already sees the name, and changes nothing`

### Journey: precedence: a body fault before an unknown owner, a sharing rule before a clash, and a malformed If-Match first
- **GIVEN** Payments team owns `DUP-CHECK` at `"1"`, and Global's identifier
- **WHEN** the client creates `ab` with an unknown owner; a flag with an unknown owner that shares with Global; `DUP-CHECK` sharing with its owner; `dup-check` with a valid body; updates an unknown id with `If-Match: abc`; updates `DUP-CHECK` with `If-Match: abc`
- **THEN** the errors are, in order: `name` only; `workspaceId` only; `sharedWorkspaces[0]` `SHARED_WITH_OWNER`; a 409 clash; a 412 for the unknown id (not a 404); a 412 for the existing flag, which reads back at `"1"`
- **Scenarios:** S78, S79, S82, S83, S84, S85
- **Test:** `tests/e2e/feature-flags.spec.ts` :: `precedence: a body fault before an unknown owner, a sharing rule before a clash, and a malformed If-Match first`

### Journey: a create racing the delete of its owning workspace ends in one of the two allowed outcomes
- **GIVEN** the Payments team workspace, with no flag
- **WHEN** the client creates `owned-flag` owned by Payments team and deletes Payments team at the same time
- **THEN** either the create is 201 and the delete is 409 `Workspace in use` naming `OWNED-FLAG`, with Payments team still present; or the delete is 204 and the create is a 400 with `workspaceId` `UNKNOWN_WORKSPACE`, with Payments team gone. Any other pair fails.
- **Scenarios:** S86
- **Test:** `tests/e2e/feature-flags.spec.ts` :: `a create racing the delete of its owning workspace ends in one of the two allowed outcomes`

### Journey: concurrent creates of one name in one workspace produce one 201 and one 409
- **GIVEN** the Payments team workspace
- **WHEN** the client sends `canary-flag` and `CANARY-FLAG` at the same time, both owned by Payments team
- **THEN** the statuses are exactly 201 and 409; the 409 is a problem; the workspace lists one flag, `CANARY-FLAG`
- **Scenarios:** S28
- **Test:** `tests/e2e/feature-flags.spec.ts` :: `concurrent creates of one name in one workspace produce one 201 and one 409`

### Journey: malformed, unreadable, unknown-field and oversized requests are 4xx problems that store nothing
- **GIVEN** the Payments team workspace
- **WHEN** the client sends broken JSON; a `text/plain` body; a valid body with `color`; a GET on `/api/v1/features/not-a-uuid`; and a valid body padded with about 300 KB of leading whitespace so that size is its only fault
- **THEN** the first four are 400 problems with `instance` set to the request path (the `color` entry is `color`); the oversized one is a 4xx problem whose `status` matches, never a 5xx; the workspace lists no flag
- **Scenarios:** S88, S89, S90, S91, S92 (partial: the 256 KB limit's location is unconfirmed, so the test asserts only a 4xx problem)
- **Test:** `tests/e2e/feature-flags.spec.ts` :: `malformed, unreadable, unknown-field and oversized requests are 4xx problems that store nothing`

### Journey: the feature flag API needs no credentials
- **GIVEN** the Payments team workspace, and a client that sends no `Authorization` header
- **WHEN** the client lists feature flags and creates one
- **THEN** the list is 200 with `application/json`, and the create is 201
- **Scenarios:** S93, S94. **Accepted risk:** this passes only while the API is unauthenticated, as the proposal records. When authentication lands, this test is meant to change.
- **Test:** `tests/e2e/feature-flags.spec.ts` :: `the feature flag API needs no credentials`

### Journey: a fresh system lists no feature flags
- **GIVEN** a freshly migrated deployment with no feature flag (set `E2E_FRESH_DB=1`; skipped otherwise)
- **WHEN** an anonymous client lists feature flags with no filter
- **THEN** the response is 200 with an empty array
- **Scenarios:** S65
- **Test:** `tests/e2e/feature-flags-fresh.spec.ts` :: `a fresh system lists no feature flags`

### Journey: a workspace that owns a feature flag cannot be deleted, and the 409 names that flag
- **GIVEN** Payments team owning `PAY-API`
- **WHEN** the client deletes Payments team
- **THEN** the response is 409 `application/problem+json`, type `workspace-in-use`, title `Workspace in use`, detail exactly `The workspace is in use by these feature flags: PAY-API.`; the workspace and the flag read back unchanged
- **Scenarios:** workspaces W5
- **Test:** `tests/e2e/feature-flags-in-use.spec.ts` :: `a workspace that owns a feature flag cannot be deleted, and the 409 names that flag`

### Journey: a workspace with a feature flag shared into it cannot be deleted, and the 409 names that flag
- **GIVEN** Payments team owning `SHARED-TOGGLE`, shared with Search team
- **WHEN** the client deletes Search team
- **THEN** the response is 409 with detail `The workspace is in use by these feature flags: SHARED-TOGGLE.`, and Search team still exists
- **Scenarios:** workspaces W6
- **Test:** `tests/e2e/feature-flags-in-use.spec.ts` :: `a workspace with a feature flag shared into it cannot be deleted, and the 409 names that flag`

### Journey: the refusal names every blocking flag, owned and shared alike, in name order
- **GIVEN** Search team owning `OMEGA-TOGGLE` and `ALPHA-TOGGLE`, and Payments team owning `MID-TOGGLE` shared with Search team
- **WHEN** the client deletes Search team
- **THEN** the detail is exactly `The workspace is in use by these feature flags: ALPHA-TOGGLE, MID-TOGGLE, OMEGA-TOGGLE.`; Search team still exists
- **Scenarios:** workspaces W5, W6
- **Test:** `tests/e2e/feature-flags-in-use.spec.ts` :: `the refusal names every blocking flag, owned and shared alike, in name order`

### Journey: a stale If-Match is reported before the in-use refusal
- **GIVEN** Payments team owning `PAY-API`, with its workspace `ETag` advanced to `"2"`
- **WHEN** the client deletes Payments team with `If-Match: "1"`
- **THEN** the response is 412 (not the in-use 409), and Payments team still exists
- **Scenarios:** workspaces W7
- **Test:** `tests/e2e/feature-flags-in-use.spec.ts` :: `a stale If-Match is reported before the in-use refusal`

### Journey: removing the only share lets the workspace be deleted
- **GIVEN** `SHARED-TOGGLE` owned by Payments team and shared with Search team; Search team's delete is refused 409
- **WHEN** the client updates the flag with `If-Match: "1"` and no shares, then deletes Search team
- **THEN** the update is 200 at `"2"`; the delete is 204 with an empty body; Search team is a 404 problem afterwards; the flag still exists with `sharedWorkspaces` `[]`
- **Scenarios:** the refusal follows current state (design test FIT-WSDEL-06; no numbered spec scenario)
- **Test:** `tests/e2e/feature-flags-in-use.spec.ts` :: `removing the only share lets the workspace be deleted`

## 2. Environment

- **Target:** read from `BASE_URL` in `tests/e2e/playwright.config.ts` (default `http://localhost:8080`). No host, port or token is hardcoded.
- **Seed data:** each journey creates its own rows through `FlagLedger` (`tests/e2e/support/feature-flags.ts`):
  two environments `dev` and `stage`, one workflow `Release path` over them, and the workspaces it needs. Names carry a
  per-journey prefix `e2e-<8 hex>-`, so no two runs collide. The seeded Global workspace and the seeded Standard Release
  workflow are never created, changed or deleted, except that the Global journey creates one flag owned by Global (below).
- **Teardown:** `FlagLedger.cleanUp` deletes workspaces, then workflows, then environments, each as far as the API allows.
  A row the server refuses as in use (409 `Workspace in use`, `Workflow in use` or `Environment in use`) is kept and
  reported as a Playwright annotation of type `e2e-residue`. A 404 is treated as already removed.
- **Residue (the conflict):** the Feature Flag API has no delete (`DELETE /api/v1/features/{id}` answers 405, by the
  spec's own rule). A flag therefore cannot be removed by any e2e step, and every workspace that owns or shares a flag
  is kept by the workspace delete, and so are its workflow and environments. **Each run leaves:** every flag the journeys
  created, the workspaces that own them, and their workflows and environments. Every run also adds one Global-owned flag
  `E2E-<run>-CORE-TOGGLE`, which every client sees in the default list. The rows are named with the run prefix, so they
  can be found by pattern. Clearing them needs an operator step that this change does not provide: a SQL purge against a
  disposable test database (not written; the schema for workflow and environment rows was not verified). See section 3.
- **Fresh database:** `feature-flags-fresh.spec.ts` is skipped unless `E2E_FRESH_DB=1`. Set it only on a database that has
  never had a flag created, because the journey asserts the default list is empty. The file name sorts before the other
  feature-flag files, so the journey runs before any flag exists.
- **Ordering:** `workers: 1` in the config; Playwright runs files alphabetically, so `feature-flags-fresh.spec.ts`,
  then `feature-flags-in-use.spec.ts`, then `feature-flags.spec.ts`. Journeys do not depend on each other's rows.
- **Secrets:** none. The API is unauthenticated (accepted risk), and the suite reads only `BASE_URL` and `E2E_FRESH_DB`.

## 3. Exit Criteria

The artifact is satisfied when all of the following hold against a deployed instance:

1. `cd tests/e2e && BASE_URL=<target> npx playwright test` passes, with `E2E_FRESH_DB=1` set only on a fresh database.
   **Not yet run.**
2. Each journey above has one test of the same name, with `// GIVEN / // WHEN / // THEN` comments. Checked by reading;
   the names in section 1 match the `test(` titles in the three files.
3. Residue is reported, not hidden: each run's `e2e-residue` annotations list what it left (section 2).

### Spec scenarios covered by an e2e journey

| Scenario | Covered by |
| :-- | :-- |
| S1, S3, S58, S59, S69, S87 | create, read, status, DELETE 405 |
| S2, S13, S14, S15 | owner rules |
| S4, S9 | boundary names and description |
| S5 to S8, S10 to S12, S61 | invalid names, descriptions, status |
| S16 | Global-owned flag |
| S17 to S22, S35, S36, S77 | sharing rules, repeat, owner move |
| S25, S29 | create clash in own workspace (share present; see gaps) |
| S26 | create in another workspace (share to Search present; see gaps) |
| S27, S31 to S34 | update clashes |
| S28 | concurrent creates |
| S30 | create clash with a shared-in name |
| S38 to S49 | value shapes per type |
| S50 to S57, S57a, S54 | cron and timezone |
| S60, S71 to S74 | update, ETag, If-Match |
| S62, S63, S66, S67, S68 (partial) | workspace filter |
| S64 (partial) | default filter |
| S65 | fresh database only |
| S70, S75 | unknown identifier |
| S78, S79, S82 to S85 | precedence |
| S80, S81 | type change |
| S86 | create racing workspace delete |
| S88 to S91 | malformed and unknown-field requests |
| S92 (partial) | oversized body |
| S93, S94 | no credentials (accepted risk) |
| workspaces W5, W6, W7, W8 | delete refusal journeys |
| workspaces W2, W1, W3, W4 | the existing `workspaces.spec.ts` covers these; they are unchanged by this change |

### Not covered by an e2e journey

- **S23 and S24** (51 shared workspaces is refused; 50 is accepted). Each needs 50 or more workspaces per journey, which is
  too heavy for a deployed run. Covered by `FIT-SHARE-02` and `FIT-SHARE-03` (integration).
- **S76 and W9** (retries exhausted). Forcing 11 stale writes or 11 delete races on a live instance is not deterministic.
  Covered at mechanism level by `SVC-20` and `WS-09` (unit).
- **S25, S26 without a share.** The spec defines these creates with no share into the other workspace. The journeys run
  the same creates with the share present (`PAYMENTS-API` shared to Search), so the no-share variant is not separately
  run. The Billing create in the clash journey is the other-workspace case, but it is not identical to S26.
- **S37 (test-plan label "update case").** The test plan labels S37 an update case, but the feature-flags spec's
  scenario at line 182 is a create ("a client creates a feature flag named `payments-api` owned by `Billing team`").
  The journey's Billing create is that scenario, so it is covered; the label in `test-plan.md` does not match the text.
- **S64 (exact list) and S68 (code).** S64 asserts membership and ownership, not exact equality, because a shared
  instance may hold other Global flags. S68 asserts field and status only, because the code is open item S9.
- **S92 (size limit).** Asserted as a 4xx problem only. The 256 KB limit's location is unconfirmed (test-plan gap).
  If no limit exists, the request is accepted and the test fails, which is the correct result.
- **Race outcomes beyond S86 and S28.** The RACE-01 to RACE-10 races need a held database lock, which an external
  client cannot hold. They are covered by `FeatureFlagConcurrencyIT` (integration).

### Conflicts and decisions for the user

1. **Residue versus "never leave residue".** The role and the schema ask for teardown of anything seeded. The API cannot
   remove a flag, so a run cannot be fully cleaned through the API. Options: (a) accept per-run residue, identified by the
   `e2e-` prefix, and purge it in a separate operator step against a disposable database; (b) add a flag delete, which
   the spec rules out for this change; (c) drop the journeys that create a flag on a shared instance and keep them for
   a disposable one. This suite takes (a) without a purge script. **Decision needed.**
2. **Global-owned flag per run.** The Global journey is the only one that adds a flag visible to every client. It is kept
   for S16 and the default-filter scenario. If option (c) is chosen, drop that journey.
3. **Open item S9** (empty `workspaceName` code) stays open; `SVC-39`, `HTTP-49` and this suite's filter journey assert field
   and status only.
4. **Accepted risk (no authentication).** The credentials journey passes only while the API is unauthenticated. This is
   expected, and it will fail when authentication lands.

### Verification status

- **Run against a local instance:** not done. No shell tool in this session.
- **TypeScript compiled:** not done. A first run may surface a typing or syntax fault.
- **Read-through check:** the test names match section 1, each test carries its GIVEN/WHEN/THEN comments, the problem
  titles and types match `ProblemFactory` (`feature-flag-name-clash`, `workspace-in-use`, `Workspace in use`, `Concurrent
  update conflict`), and the error codes match `FieldViolation`, `FeatureFlagSharingException` and `ApiExceptionHandler`
  (`UNKNOWN_WORKSPACE`, `SHARED_WITH_OWNER`, `GLOBAL_NOT_SHAREABLE`, `DUPLICATE`, `UNKNOWN_PROPERTY`).
