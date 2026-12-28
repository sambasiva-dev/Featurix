# Test Plan

Change: `feature-flag-api` (schema `sdlc-workflow`, template `templates/test-plan.md`).

**Status: planned, not run.** No feature-flag code exists yet; this change adds it. The harness does exist and is what these tests use: JUnit 5 and Mockito in `featurix-core` and `featurix-api`; Testcontainers PostgreSQL (`postgres:16-alpine`, via `PostgresSupport` in `featurix-api`, and the Testcontainers dependencies in `featurix-persistence`); WebTestClient slice tests such as `WorkflowServiceSliceTest`.

Process note: this session has no shell tool, so `openspec instructions test-plan --change feature-flag-api --json` was not run. The structure follows `openspec/schemas/sdlc-workflow/templates/test-plan.md`.

Sources read: `proposal.md`, `design.md` (D1 to D10, F1 to F6), `specs/feature-flags/spec.md`, `specs/workspaces/spec.md` (delta), `interview.md` (rounds 1 to 7), `openspec/standards.md` (`## Structure and layering`, `## Testing`), `openspec/config.yaml` (`context.testing`), and `openspec/roles/sdet-agent.md`.

## Scope and layers

| Layer | Harness | Location (suggested) | Tag | Planned tests |
| :-- | :-- | :-- | :-- | --: |
| Core unit | JUnit 5 | `server/featurix-core/src/test/java/io/featurix/core/featureflag/` | none | 61 |
| Service unit | JUnit 5 + Mockito | `server/featurix-api/src/test/java/io/featurix/featureflag/service/` and `.../workspace/` | none | 53 |
| Mapper unit | JUnit 5 | `server/featurix-api/src/test/java/io/featurix/featureflag/mapper/` | none | 2 |
| API contract / slice | WebTestClient bound to the controller | `server/featurix-api/src/test/java/io/featurix/featureflag/controller/` | none (in-process) | 52 |
| Persistence integration | Testcontainers PostgreSQL + Liquibase | `server/featurix-persistence/src/test/java/io/featurix/featureflag/` | `@Tag("integration")` | 32 |
| API integration | Testcontainers PostgreSQL + full host | `server/featurix-api/src/test/java/io/featurix/` | `@Tag("integration")` | 47 (37 host + 10 race) |
| **Total** | | | | **247** |

e2e (Playwright, `tests/e2e`) and performance (k6, `tests/performance`) belong to the `e2e-test` and `performance-test` artifacts. They are not counted here.

Ordering follows the template's dependency order: core, then service, mapper, contract, persistence, and finally API integration and races.

## Mock isolation rules

- **featurix-core: no collaborators, so no mocks.** Core is pure domain code. Nothing is substituted. Tests assert returned values and thrown exception types directly. A Mockito double in this layer would be a fabricated collaborator, which is a smell, not coverage.
- **`FeatureFlagService` (service unit).** Mock `FeatureFlagRepository`, `WorkspaceRepository` and `FeatureFlagShareWriter`. Use a passthrough `TransactionalOperator`, as `WorkflowServiceSliceTest` does; this proves no atomicity. Use a fixed `java.time.Clock`, not a Mockito mock. Core is real.
  **Warning:** canned visible-name rows prove the service's decisions and the exact arguments it passes (targets, excluded id). They do not prove the SQL. The SQL is covered by `PIT-VIS-*`. A canned row that real SQL could never return is a smell.
- **`WorkspaceService` delete path.** Mock `WorkspaceRepository` (delete outcome) and `FeatureFlagService` (`namesUsingWorkspace`). Build the foreign-key error from the driver's error type with the constraint name set. Do not Mockito-mock the exception. That the database really raises SQLSTATE 23503 with these constraint names is proven by `PIT-MIG-07`, `PIT-MIG-08` and `FIT-WSDEL-*`.
- **Mapper.** No collaborators; use the real MapStruct implementation.
- **Controller contract.** Real `FeatureFlagController`, `ApiExceptionHandler`, mapper, core and service; mocked repositories. Use the production codec configuration (`WebJsonConfiguration.configureCodecs`), as the existing slice tests do. The bound controller has no security chain, so anonymous access cannot be proven here (`FIT-ANON-*`).
- **Persistence and API integration: no mocks and no fakes.** No external collaborator exists to fake: there is no broker, no auth provider and no network dependency. A mocked repository in these tiers would be a smell. Timestamp equality is asserted on values read back from the database, not on clock stubs.

## Conventions

- **Basis column.** `S#` is the scenario's position in `specs/feature-flags/spec.md`, top to bottom (table at the end). `S57a` is the scenario "A start with a step is accepted", added in round 8 (G3). It is numbered `S57a` so that no existing number shifts. `W#` is the position in `specs/workspaces/spec.md` (delta). `req:` marks a requirement sentence with no scenario. `D#` or `F#` marks a design or interview decision supporting the test.
- **Teardown (integration).** Each test creates its own workspaces with a unique name suffix. It deletes only the flags and shares it created. It never deletes Global or the seeded workflows. Containers are shared per class through `PostgresSupport`.
- **Assertions must be able to fail.** Each assertion names a concrete value, state or error. Race tests assert allowed outcome sets and invariants, never a particular winner, because the winner depends on timing.

---

## featurix-core (unit, no mocks)

Suggested files: `FeatureFlagNameRulesTest`, `FeatureFlagDescriptionRulesTest`, `FeatureFlagValueTest`, `UnixCronExpressionTest`, `FeatureFlagRulesTest`, `WorkspaceInUseExceptionTest`.
Mocked / real: none; no collaborators. Teardown: none.

### Test: name rules (`FeatureFlagRules`, `FeatureFlag`)

| ID | Basis | Arrange / act | Assert |
| :-- | :-- | :-- | :-- |
| CORE-NAME-01 | S4 | name `a-b` | accepted; stored and returned as `A-B` |
| CORE-NAME-02 | S4 | 64-character mixed letters and digits | accepted; uppercase; length 64 |
| CORE-NAME-03 | S4 | `Dev--api` | accepted; `DEV--API` |
| CORE-NAME-04 | S5 | `ab` | rejected, field `name` |
| CORE-NAME-05 | S6 | 65 characters | rejected, field `name` |
| CORE-NAME-06 | S7 | `payments_api`, `payments.api`, `payments api`, `paymént-api` | each rejected, field `name` |
| CORE-NAME-07 | S8 | `-payments`, `payments-`, `---` | each rejected, field `name` |
| CORE-NAME-08 | req: name rules | accepted: `abc`, `123`, `a1b`, `A--B`. rejected: `""`, null | minimum length 3 accepted exactly; required |
| CORE-NAME-09 | D1 (Locale.ROOT) | default locale set to Turkish; name `item-id` | `ITEM-ID` (no dotless-i casing) |

### Test: description rules

| ID | Basis | Arrange / act | Assert |
| :-- | :-- | :-- | :-- |
| CORE-DESC-01 | S9 | 255 characters | accepted; returned exactly |
| CORE-DESC-02 | S10 | null, `""`, `"   "` | each rejected, field `description` |
| CORE-DESC-03 | S11 | 256 characters | rejected, field `description` |
| CORE-DESC-04 | S12 | contains U+0000 | rejected; nothing constructed |
| CORE-DESC-05 | req: description rules | 128 supplementary characters (256 UTF-16 units) rejected; 127 (254 units) accepted | length counted in UTF-16 units, not code points |
| CORE-DESC-06 | req: description rules | `"\t \n"` rejected; `" a "` stored with its spaces | whitespace-only rejected; stored exactly as submitted |

### Test: owning workspace and body shape

| ID | Basis | Arrange / act | Assert |
| :-- | :-- | :-- | :-- |
| CORE-OWN-01 | S14 | `workspaceId` = `not-a-uuid` | rejected, field `workspaceId` |
| CORE-OWN-02 | S2, req: owning workspace | `workspaceId` absent or null | rejected, field `workspaceId` |
| CORE-OWN-03 | S16 | `workspaceId` = Global id (`WorkspaceRules.GLOBAL_ID`) | accepted; core makes no existence check (existence is tested at HTTP and integration) |
| CORE-OWN-04 | S15 | valid body plus `workspaceName: "Payments team"` | rejected, field `workspaceName`; nothing built |
| CORE-BODY-01 | S91 | valid body plus `color` | rejected, `errors` entry for `color` |
| CORE-BODY-02 | S54 | valid SCHEDULED body plus top-level `timezone` | rejected, field `timezone` |

### Test: sharing shape (core part; existence and sharing rules are in the service tests)

| ID | Basis | Arrange / act | Assert |
| :-- | :-- | :-- | :-- |
| CORE-SHARE-01 | S22 | `sharedWorkspaces: ["not-a-uuid"]` | rejected, field `sharedWorkspaces[0]` |
| CORE-SHARE-02 | S23, S24 | 51 distinct well-formed UUIDs; then 50 | 51 rejected with `INVALID_LENGTH` on `sharedWorkspaces`; 50 accepted in submitted order |
| CORE-SHARE-03 | S3 | `sharedWorkspaces` absent; then `[]` | both accepted and expressed as `[]` |

### Test: value per type (`FeatureFlagValue`)

| ID | Basis | Arrange / act | Assert |
| :-- | :-- | :-- | :-- |
| CORE-VAL-01 | S38 | BOOLEAN `{"enabled": false}` | accepted; value unchanged |
| CORE-VAL-02 | S39 | BOOLEAN `{"enabled": "yes"}` | rejected, field `value` |
| CORE-VAL-03 | S40 | BOOLEAN `{"enabled": true, "percent": 10}` | rejected, field `value` |
| CORE-VAL-04 | req: value shapes | BOOLEAN `{}`; `{"enabled": null}` | each rejected, field `value` |
| CORE-VAL-05 | S41 | ROLE-BASED `["ADMIN","BETA_TESTER","ADMIN"]` | `["ADMIN","BETA_TESTER"]` (first occurrence kept) |
| CORE-VAL-06 | S42 | ROLE-BASED `[]` | rejected, field `value` |
| CORE-VAL-07 | S43 | USER-BASED `["alice"," "]` | rejected, field `value` |
| CORE-VAL-08 | req: value shapes | USER-BASED `[1]` | rejected, field `value` |
| CORE-VAL-09 | S44 | JWT-CLAIM `{"claims":[{"name":"tier","value":"gold"}]}`; then `{"claims":[{"name":"tier"}]}` | first accepted with same value; second rejected |
| CORE-VAL-10 | req: dedupe | JWT-CLAIM duplicate pairs; pair with extra property; pair with blank value | duplicates removed, first kept; the others rejected |
| CORE-VAL-11 | S45 | HTTP-HEADER `{"name":"X-Region","value":"eu"}`; then `{"name":"X-Region"}` | first accepted; second rejected |
| CORE-VAL-12 | req: value shapes | HTTP-HEADER with extra property; blank value | each rejected |
| CORE-VAL-13 | S46 | REQUEST-BODY `{"expression":"$.plan == 'pro'"}`; `""`; `{"attribute":"plan"}` | first accepted with same value; others rejected |
| CORE-VAL-14 | S47 | REQUEST-BODY `{"expression":"((("}` | accepted and stored verbatim; no syntax check (D2) |
| CORE-VAL-15 | req: REQUEST-BODY | expression `"   "` | rejected (non-blank rule) |
| CORE-VAL-16 | S48 | `type` = `PERCENTAGE`; `boolean` | each rejected, field `type` |
| CORE-VAL-17 | S49 | value absent | rejected, field `value` |
| CORE-VAL-18 | req: value shapes | value `[]`, `"x"`, null | each rejected, field `value` |
| CORE-VAL-19 | S81 | SCHEDULED with `{"enabled": true}` (old BOOLEAN value) | rejected, field `value`; validated against the new type only |
| CORE-VAL-20 | S80 | BOOLEAN value re-checked as HTTP-HEADER `{"name":"X-Region","value":"eu"}` | accepted |

### Test: cron (`UnixCronExpression`)

| ID | Basis | Arrange / act | Assert |
| :-- | :-- | :-- | :-- |
| CRON-01 | S50 | `0 9 * * 1-5` | accepted |
| CRON-02 | S51 | `0 0 9 * * 1` (six fields) | rejected, field `value` |
| CRON-03 | S52 | `60 * * * *` | rejected, field `value` |
| CRON-04 | S53 | `0 9 * * MON` | rejected, field `value` |
| CRON-05 | S55 | `0 9-5 * * *` | rejected, field `value` |
| CRON-06 | S56 | `*/0 * * * *` | rejected, field `value` |
| CRON-07 | S57 | `0 9-17/2 * * *` | accepted |
| CRON-08 | req: cron fields (D10) | accepted: `*`, `*/15`, `1,15,30`, `1-5,10`, day of week `7` | accepted. The start-with-step form is CRON-12 |
| CRON-09 | req: cron fields | rejected: day of week `8`; minute `-1`; day of month `0`; month `13`; `0 9 * * 5-1`; `@daily`; `""`; four fields | each rejected, field `value` |
| CRON-10 | req: cron fields (F5) | `10-5/2` rejected; `1-5/2` accepted | start must not exceed end, also with a step |
| CRON-11 | req: value shape | `{"cron": 5}` | rejected, field `value` |
| CRON-12 | S57a (G3) | `5/15 * * * *` | accepted; value unchanged. Start `a` to the field maximum with step `n`, under the same step rule |

### Test: status and exceptions

| ID | Basis | Arrange / act | Assert |
| :-- | :-- | :-- | :-- |
| CORE-STATUS-01 | S58 | `status` absent | `false` |
| CORE-STATUS-02 | S59 | `status: true` | `true` |
| CORE-STATUS-03 | S61 | `status: "yes"` | rejected, field `status` |
| CORE-STATUS-04 | req: status | `status: null` | rejected, field `status` |
| CORE-EXC-01 | W5, W6 (D1) | `WorkspaceInUseException(workspaceId, names)` | carries strings only; detail lists every name in the given order |

Core total: 61.

---

## featurix-api service (direct unit, Mockito)

Suggested file: `server/featurix-api/src/test/java/io/featurix/featureflag/service/FeatureFlagServiceTest.java`.
Mocked: `FeatureFlagRepository`, `WorkspaceRepository`, `FeatureFlagShareWriter`. Passthrough `TransactionalOperator`. Fixed clock. Real: core.
**Limit:** these tests prove decisions, call order and arguments. They do not prove SQL, locking or atomicity.
Teardown: none.

### Test: create

| ID | Basis | Arrange / act | Assert |
| :-- | :-- | :-- | :-- |
| SVC-01 | S1, S58 | owner known, no shares, status absent | saved with version 1, status `false`, `createdAt` equal to `updatedAt` from one instant |
| SVC-02 | S13 | owner lock returns no row | 400 `workspaceId` `UNKNOWN_WORKSPACE`; no save |
| SVC-03 | S83 | owner unknown and shares Global | 400 on `workspaceId`, not the sharing rule; no save |
| SVC-04 | S21 | shares `[valid, unknown]` | 400 `sharedWorkspaces[1]` `UNKNOWN_WORKSPACE` |
| SVC-05 | S18 | share equals owner | 400 `sharedWorkspaces[0]` `SHARED_WITH_OWNER`; no clash query |
| SVC-06 | S19 | share repeats one id | 400 `sharedWorkspaces[1]` `DUPLICATE`; no clash query |
| SVC-07 | S20 | share is Global | 400 `sharedWorkspaces[0]` `GLOBAL_NOT_SHAREABLE` |
| SVC-08 | req: precedence | owner = Global, shares `[Global]` | 400 `SHARED_WITH_OWNER` on `[0]` (owner rule first, per the spec's order) |
| SVC-09 | S17 | shares `[Search, Billing]` | saved with positions 0 and 1 in that order |
| SVC-10 | S25, S29 | owned row with the same name found | 409 clash; query targets = `{owner}`, excluded id = none; no save |
| SVC-11 | S84 | owner named in shares and owner owns the name | 400 `sharedWorkspaces[0]`; clash query never called |
| SVC-12 | S30 | a shared-in row with the name found in target set | 409 clash; nothing saved |
| SVC-13 | S85 | valid body and the name is owned | 409 clash, the last check reached |
| SVC-14 | S26, S37 | query returns only rows outside the target set | accepted; query targets exclude the other workspace |

### Test: update

| ID | Basis | Arrange / act | Assert |
| :-- | :-- | :-- | :-- |
| SVC-15 | S71, S60 | full replace with `status: true` | saved with version 2; `createdAt` unchanged; `updatedAt` = clock; status `true` |
| SVC-16 | req: status | update omits `status` | status kept from the stored flag |
| SVC-17 | S72 | `If-Match` equals current version | proceeds; version 2 |
| SVC-18 | S73 | `If-Match` `"1"` while stored version is 2 | 412; no save; no share write |
| SVC-19 | S74 | no `If-Match`; first save hits an optimistic-lock failure, second succeeds | 200; two save attempts; version 2 |
| SVC-20 | S76 | every save raises an optimistic-lock failure | 409 `Concurrent update conflict`; exactly 11 save attempts; nothing applied. **Mechanism only** (see gaps) |
| SVC-21 | S75 | id unknown | 404; no lock call |
| SVC-22 | S78 | id unknown and `If-Match: abc` | 412; `findById` never called |
| SVC-23 | S79 | id exists and `If-Match: abc` | 412; no save |
| SVC-24 | S82 (update variant), req: precedence | invalid body and malformed `If-Match` | 400 body error; no lookup. Create variant: body before unknown owner |
| SVC-25 | S31 | owner changes to W; W is shared the name | clash query targets = new owner plus every submitted share; excluded id = this flag |
| SVC-26 | S77 | owner changes to a workspace that is also a kept share | 400 `sharedWorkspaces[0]` `SHARED_WITH_OWNER`; no save |
| SVC-27 | S32 | name changes; a kept share target holds the new name | clash query targets include the kept share; 409 |
| SVC-28 | S36 | share-only update, kept share unchanged, no owner or name change | kept share not in the check's targets; version 2 |
| SVC-29 | S27, S33 | share added into a workspace that owns the name | 409 clash; targets = added workspace only; excluded id = this flag |
| SVC-30 | S34 | share added into a workspace already shared the name | 409 clash |
| SVC-31 | S35 | update lists the same workspace twice | 400 `sharedWorkspaces[1]` `DUPLICATE`; clash query never called |
| SVC-32 | req: lock sets (D4) | status or value change only | no workspace lock call (`lockAllByIdIn` never invoked) |
| SVC-33 | S81 | type changes to SCHEDULED with BOOLEAN value | 400 `value`; no save |
| SVC-34 | req: lock sets (D4) | share added, owner and name unchanged | lock call contains only the added target |

### Test: read and list

| ID | Basis | Arrange / act | Assert |
| :-- | :-- | :-- | :-- |
| SVC-35 | S64 | list with no filter | resolves Global by `GLOBAL_ID`; no name lookup |
| SVC-36 | S62 | list with `workspaceName` | name passed through unchanged to `findByNameLower` |
| SVC-37 | S66 | name lookup empty | 400 `workspaceName` `INVALID` |
| SVC-38 | S67 | filter is a UUID string | name lookup with that string; `findById` never called; 404 `UNKNOWN_WORKSPACE` |
| SVC-39 | S68 | filter `""` | 400 `workspaceName`. **Code pending S9** (asserts field and status only) |
| SVC-40 | S65 | no flags | empty list |
| SVC-41 | S69 | id exists | returns flag, version 1 |
| SVC-42 | S70 | id unknown | 404 |

Service total: 42.

---

## featurix-api workspace delete (direct unit, Mockito)

Suggested file: `server/featurix-api/src/test/java/io/featurix/workspace/WorkspaceDeleteFeatureFlagTest.java`.
Mocked: `WorkspaceRepository`, `FeatureFlagService` (`namesUsingWorkspace`). The foreign-key error is built from the driver's error type with the constraint name set. Teardown: none.

| ID | Basis | Arrange / act | Assert |
| :-- | :-- | :-- | :-- |
| WS-01 | W1 | `If-Match: abc`, id unknown | 412; no repository call |
| WS-02 | W2 | exists; delete returns one row | 204; names query never called |
| WS-03 | W3 | id unknown | 404 (unknown id) / 412 (stale If-Match); no row removed; no feature-flag names read |
| WS-04 | W4 | id unknown, `If-Match: "1"` | 404, not 412 |
| WS-05 | W5 | delete raises 23503 on `fk_feature_flags_workspace`; names `[PAY-API]` | 409 `workspace-in-use`; detail contains `PAY-API`; one delete attempt |
| WS-06 | W6 | 23503 on `fk_feature_flag_shares_workspace`; names `[SHARED-TOGGLE]` | 409; detail contains `SHARED-TOGGLE` |
| WS-07 | W7 | `If-Match: "1"`, stored version 2 | 404 (unknown id) / 412 (stale If-Match); no row removed; no feature-flag names read |
| WS-08 | W8 | id is Global | 409 "Global cannot be deleted"; no delete; no names call |
| WS-09 | W9 | 23503 on every attempt; names query finds no blocking flag on every read (blocker removed before each read) | 409 `Concurrent update conflict`; detail names no flag; delete called exactly 11 times. **Mechanism only** (trigger per round 8, G1) |
| WS-10 | req: workspace delta | attempt 1: 23503, names query finds no blocking flag (blocker removed before the read); attempt 2: delete succeeds | 204; delete called twice |
| WS-11 | D6 (support) | 23503 on `fk_workspaces_default_workflow` | not the in-use path; names never called; existing behaviour |

Workspace delete total: 11.

---

## featurix-api mapper (unit)

Suggested file: `server/featurix-api/src/test/java/io/featurix/featureflag/mapper/FeatureFlagMapperTest.java`. No collaborators; real MapStruct implementation.

| ID | Basis | Arrange / act | Assert |
| :-- | :-- | :-- | :-- |
| MAP-01 | S62, S17 (support) | flat rows (one per flag-share pair) with positions out of order | grouped by flag id; shares ordered by position |
| MAP-02 | S3 | mapped response of a stored flag | exactly `id,name,description,workspaceId,sharedWorkspaces,type,value,status,createdAt,updatedAt`; no `version`; `value` parsed to a tree |

Mapper total: 2.

---

## featurix-api controller contract (WebTestClient, in-process)

Suggested file: `server/featurix-api/src/test/java/io/featurix/featureflag/controller/FeatureFlagControllerContractTest.java`.
Bound with `bindToController(FeatureFlagController)`, `ApiExceptionHandler`, the production codecs (`WebJsonConfiguration.configureCodecs`) and the validator. Real service and core; `FeatureFlagRepository`, `WorkspaceRepository` and `FeatureFlagShareWriter` mocked. Asserts status codes, headers, `application/problem+json`, body shape, and that a rejected write never reached the save. Teardown: none.

| ID | Basis | Arrange / act | Assert |
| :-- | :-- | :-- | :-- |
| HTTP-01 | S1, S3 | valid POST | 201; `Location` ends `/api/v1/features/{id}`; `ETag` `"1"`; keys exactly the ten; no `version`; `createdAt` = `updatedAt` |
| HTTP-02 | S2 | no `workspaceId` | 400 problem+json; `errors` field `workspaceId` |
| HTTP-03 | S13 | owner unknown | 400; `workspaceId` `UNKNOWN_WORKSPACE` |
| HTTP-04 | S14 | `workspaceId: not-a-uuid` | 400; field `workspaceId` |
| HTTP-05 | S15 | body with `workspaceName` | 400; field `workspaceName` |
| HTTP-06 | S16 | owner = Global | 201; `workspaceId` = Global |
| HTTP-07 | S17 | shares `[Search, Billing]` | 201; `sharedWorkspaces` in submitted order |
| HTTP-08 | S18 | share = owner | 400; `sharedWorkspaces[0]` `SHARED_WITH_OWNER` |
| HTTP-09 | S19 | repeated share | 400; `sharedWorkspaces[1]` `DUPLICATE` |
| HTTP-10 | S20 | share = Global | 400; `sharedWorkspaces[0]` `GLOBAL_NOT_SHAREABLE` |
| HTTP-11 | S21 | `[valid, unknown]` | 400; `sharedWorkspaces[1]` `UNKNOWN_WORKSPACE` |
| HTTP-12 | S22 | `["not-a-uuid"]` | 400; `sharedWorkspaces[0]` |
| HTTP-13 | S23 | 51 known UUIDs | 400; `sharedWorkspaces` `INVALID_LENGTH` |
| HTTP-14 | S24 | 50 known UUIDs | 201; 50 entries in order |
| HTTP-15 | S4 | names `a-b` and a 64-character name | 201; `A-B` and the uppercase 64-character name |
| HTTP-16 | S5 to S8 | names `ab`; 65 characters; `payments_api`; `payments.api`; `payments api`; `paymént-api`; `-payments`; `payments-` | each 400; `errors` field `name` |
| HTTP-17 | S9 | 255-character description | 201; description exact |
| HTTP-18 | S10 to S12 | description absent; `""`; `"   "`; 256 characters; U+0000 | each 400; field `description` |
| HTTP-19 | S25, S29 | owned name found | 409 `application/problem+json`; detail names the clash |
| HTTP-20 | S38 to S40 | BOOLEAN `{"enabled":true}`; `{"enabled":"yes"}`; extra `percent` | 201; 400 `value`; 400 `value` |
| HTTP-21 | S41 to S47 | ROLE dup; ROLE `[]`; USER `["alice"," "]`; JWT ok and `{"name"}`; HTTP-HEADER ok and `{"name"}`; REQUEST-BODY ok, `""` and `{"attribute"}`; `(((` | accepted rows 201 with the value; rejected rows 400 `value` |
| HTTP-22 | S48, S49 | type `PERCENTAGE`; type `boolean`; value absent | 400 `type`; 400 `type`; 400 `value` |
| HTTP-23 | S50 to S53, S55 to S57 | cron table: `0 9 * * 1-5` (201); `0 0 9 * * 1`; `60 * * * *`; `0 9 * * MON`; `0 9-5 * * *`; `*/0 * * * *`; `0 9-17/2 * * *` (201) | 201 with the value, or 400 on `value` |
| HTTP-24 | S54, S91 | SCHEDULED with top-level `timezone`; body with `color` | 400 on `timezone`; 400 on `color` |
| HTTP-25 | S58, S59, S61 | no `status`; `status: true`; `status: "yes"` | 201 `false`; 201 `true`; 400 `status` |
| HTTP-26 | S69, S70 | GET existing; GET unknown | 200 with `ETag` `"1"` and body; 404 problem+json |
| HTTP-27 | S71 | PUT full body, no `If-Match` | 200; `ETag` `"2"`; `createdAt` unchanged |
| HTTP-28 | S72 | `If-Match: "1"` when current is 1 | 200; `ETag` `"2"` |
| HTTP-29 | S73 | `If-Match: "1"` when current is 2 | 412 problem+json; no save |
| HTTP-30 | S74 | no `If-Match` | 200; `ETag` `"2"` |
| HTTP-31 | S75 | PUT unknown id | 404 problem+json |
| HTTP-32 | S76 | every save conflicts (stub) | 409; `title` `Concurrent update conflict` |
| HTTP-33 | S77 | owner change with a kept share to the new owner | 400; `sharedWorkspaces[0]` `SHARED_WITH_OWNER` |
| HTTP-34 | S78 | `If-Match: abc`, id unknown | 412, not 404 |
| HTTP-35 | S79 | `If-Match: abc`, id exists | 412; no save |
| HTTP-36 | S80 | BOOLEAN to HTTP-HEADER with matching value | 200; `type` HTTP-HEADER |
| HTTP-37 | S81 | BOOLEAN to SCHEDULED with `{"enabled": true}` | 400; `value` |
| HTTP-38 | S87 | DELETE an existing id | 405; no delete call |
| HTTP-39 | S88 | malformed JSON | 400 problem+json; `status` 400; no stack trace or exception class in body |
| HTTP-40 | S89 | `text/plain` body | 400 problem+json |
| HTTP-41 | S90 | GET `/api/v1/features/not-a-uuid` | 400 problem+json |
| HTTP-42 | S92 | a valid body whose only fault is size: about 300 KB of whitespace between members | 4xx problem+json, not 5xx; no save. Padding keeps the JSON valid, so size is the only fault |
| HTTP-43 | S82 | create with name `ab` and unknown owner | 400; `errors` field `name`, not `workspaceId` |
| HTTP-44 | S83 | unknown owner and shares Global | 400; field `workspaceId` |
| HTTP-45 | S84 | owner named in shares and owner owns the name | 400; `sharedWorkspaces[0]`, not 409 |
| HTTP-46 | S85 | valid body, owner owns the name | 409 problem+json |
| HTTP-47 | S65 | list with no flags | 200; `[]` |
| HTTP-48 | S66, S67 | `workspaceName=No such team`; `workspaceName=<uuid>` | each 404; `workspaceName` `UNKNOWN_WORKSPACE` |
| HTTP-49 | S68 | `workspaceName=` | 400; field `workspaceName`. Code pending S9 |
| HTTP-50 | S62 | list with `workspaceName` (stub rows) | 200; array in the order the repository returned. Ordering itself is proven by `PIT-LIST-01` |
| HTTP-51 | S64 | list with no parameter | 200; repository queried by `GLOBAL_ID`; no name lookup |
| HTTP-52 | S57a (G3) | POST SCHEDULED with `{"cron": "5/15 * * * *"}` | 201; `value` is `{"cron": "5/15 * * * *"}` |

Contract total: 52.

---

## featurix-persistence (integration, Testcontainers, real Liquibase)

Suggested files: `server/featurix-persistence/src/test/java/io/featurix/featureflag/FeatureFlagMigrationIT.java`, `FeatureFlagRepositoryIT.java`, `FeatureFlagValueJsonIT.java`, `FeatureFlagVisibilityIT.java`. Tagged `@Tag("integration")`.
Mocked / real: nothing mocked. A mocked repository here would be a smell. Teardown: delete the test's flags and shares; do not drop the schema.

### Migration and constraints (changesets 008 and 009)

| ID | Basis | Arrange / act | Assert |
| :-- | :-- | :-- | :-- |
| PIT-MIG-01 | D5 | migrate an empty database | both tables exist; `value` is `jsonb`; `status` defaults `false`; `version` defaults `1`; shares PK on `(feature_flag_id, position)` |
| PIT-MIG-02 | D5 | raw insert of `payments-api`, `AB`, `-AB` | `payments-api` (lowercase) and the other two refused, SQLSTATE 23514, `ck_feature_flags_name` |
| PIT-MIG-03 | D5 | `type` = `boolean` | 23514, `ck_feature_flags_type` |
| PIT-MIG-04 | D5 | `value` = `[]` and `"x"` | 23514, `ck_feature_flags_value` |
| PIT-MIG-05 | D5 | `description` = `"   "` | 23514, `ck_feature_flags_description` |
| PIT-MIG-06 | S25, S26 | two rows, same owner and name; then same name, different owner | 23505 on `ux_feature_flags_workspace_name`; second accepted |
| PIT-MIG-07 | W5 | delete a workspace that owns a flag (raw SQL) | 23503 `fk_feature_flags_workspace`; row remains (NO ACTION) |
| PIT-MIG-08 | W6 | delete a workspace with a share row | 23503 `fk_feature_flag_shares_workspace` |
| PIT-MIG-09 | S20 | share row with Global's id | 23514 `ck_feature_flag_shares_not_global` |
| PIT-MIG-10 | S19 | same `(flag, workspace)` twice in shares | 23505 on the `UNIQUE (feature_flag_id, workspace_id)` |
| PIT-MIG-11 | D5 | share `position = -1` | 23514 `ck_feature_flag_shares_position` |
| PIT-MIG-12 | D5 | raw delete of a flag | its shares are removed (CASCADE) |
| PIT-MIG-13 | D5 (recommended) | migrate; insert; roll back 009 and 008; migrate again | all succeed. Destructive: disposable container only |
| PIT-MIG-14 | D5 | read `pg_indexes` | `ix_feature_flag_shares_workspace` and `ux_feature_flags_workspace_name` exist |

### Composite key characterisation

| ID | Basis | Arrange / act | Assert |
| :-- | :-- | :-- | :-- |
| PIT-KEY-01 | F1, D3 | owned `NAME` in W; raw insert of a share of another workspace's `NAME` flag into W | **database accepts it.** This pins the designed gap: no database backstop for shared-in clashes. If a backstop is added later, change this test |

### Repository

| ID | Basis | Arrange / act | Assert |
| :-- | :-- | :-- | :-- |
| PIT-REPO-01 | D7 | create; update; save with a stale version | version 1, then 2; stale save raises optimistic-lock failure (zero rows) |
| PIT-REPO-02 | S17 | save shares at positions 0 and 1; read back | order preserved |

### Visible-name query (D3, the service's SQL)

| ID | Basis | Arrange / act | Assert |
| :-- | :-- | :-- | :-- |
| PIT-VIS-01 | S29 | W owns `NAME`; query targets `{W}`, name `NAME`, excluded id = a different flag | W's flag returned |
| PIT-VIS-02 | S30, S34 | flag `G` owned by S shared into W; query targets `{W}` | `G` returned |
| PIT-VIS-03 | S36 | F shared into T; query excluding F | F not returned |
| PIT-VIS-04 | S26, S37 | another workspace owns `NAME`; query targets `{W}` | not returned |
| PIT-VIS-05 | S32 | kept share target K holds the name; query targets `{K}` for a flag renamed to that name | the holding flag returned |

### Other queries (D6, D8)

| ID | Basis | Arrange / act | Assert |
| :-- | :-- | :-- | :-- |
| PIT-NAMES-01 | W5, W6 | W owns `B-FLAG`; `A-FLAG` shared into W | names `[A-FLAG, B-FLAG]` in `COLLATE "C"` order, no duplicates |
| PIT-LIST-01 | S62 | Payments owns `PAY-API`; Search owns `SHARED-TOGGLE` shared to Payments and `SEARCH-ONLY` | for Payments: `PAY-API`, `SHARED-TOGGLE`; shares by position; `SEARCH-ONLY` absent |
| PIT-LIST-02 | S62 (design D8) | names `A-B` and `AB` in W | order `A-B`, `AB` under `COLLATE "C"`. Design choice; see C6 |
| PIT-LIST-03 | S63 | workspace `Payments team`; lookup `PAYMENTS TEAM` | returns that workspace via `ux_workspaces_name_lower` |
| PIT-GET-01 | S69, D7 step 3 | flag with shares at positions 1 and 0; read by id; read an unknown id | flat rows in position order, one per share; unknown id returns no rows |

### Value JSON (D2). PIT-JSON-01 is a gate

| ID | Basis | Arrange / act | Assert |
| :-- | :-- | :-- | :-- |
| PIT-JSON-01 | D2 gate | insert `Json.of('{"enabled":true}')` through R2DBC; read `asString()` | parsed tree equals `{"enabled":true}`. **If this fails, the D2 fallback is used and recorded as a change** |
| PIT-JSON-02 | D2 | update value through `Json`; version bump | new object read back; version 2 |
| PIT-JSON-03 | D2 | insert `{"name":"X-Region","value":"eu"}`; read text | compare parsed trees, not strings: `jsonb` reorders keys |
| PIT-JSON-04 | S47, D2 | REQUEST-BODY with quotes, `$` and non-ASCII; ROLE array `["BETA_TESTER","ADMIN"]` | exact tree round trip; array order kept |
| PIT-JSON-05 | D2 | raw insert `{"enabled":"yes"}` via SQL; read through the repository | read returns without error (stored values are not re-validated on read) |

Persistence total: 32 (14 migration, 1 key, 2 repository, 5 visibility, 1 names, 4 list, 5 JSON).

---

## featurix-api integration (full host, Testcontainers)

Suggested files: `server/featurix-api/src/test/java/io/featurix/` — `FeatureFlagCrudIT`, `FeatureFlagUniquenessIT`, `FeatureFlagSharingIT`, `FeatureFlagValueIT`, `FeatureFlagListIT`, `FeatureFlagAnonymousAccessIT`, `FeatureFlagDeleteIT`, `WorkspaceFeatureFlagDeleteIT`, `FeatureFlagConcurrencyIT`. Tagged `@Tag("integration")`; base class per `AbstractApiIT`.
Mocked / real: everything real: database, Liquibase, security chain. No external collaborator exists to fake.

### CRUD, anonymous access, delete, names

| ID | Basis | Arrange / act | Assert |
| :-- | :-- | :-- | :-- |
| FIT-CRUD-01 | S1 | POST through the host, then read the row | row name `PAYMENTS-API`, version 1, status `false`, zero shares |
| FIT-CRUD-02 | S69 | POST, then GET | GET body equals POST body; `ETag` `"1"` |
| FIT-CRUD-03 | S71 | create, then PUT | 200; `ETag` `"2"`; stored `created_at` unchanged |
| FIT-CRUD-04 | S60 | PUT `status: true` | stored status `true`; `ETag` `"2"` |
| FIT-CRUD-05 | S73 | PUT with `If-Match: "1"` while stored version is 2 | 412; stored name, description, shares, value, status and version unchanged |
| FIT-ANON-01 | S93 | GET list with no `Authorization` | 200 (real security chain). Will fail by design when auth lands (accepted risk) |
| FIT-ANON-02 | S94 | POST valid body, no `Authorization` | 201. Same caveat |
| FIT-DEL-01 | S87 | DELETE an existing flag | 405; row still exists unchanged |
| FIT-NAME-01 | S4 | 64-character name | stored uppercase, length 64 |
| FIT-GLOBAL-01 | S16 | owner = Global | row owner = Global id |

### Sharing and uniqueness (full state assertions)

| ID | Basis | Arrange / act | Assert |
| :-- | :-- | :-- | :-- |
| FIT-SHARE-01 | S17 | create shared with Search then Billing; retrieve | `sharedWorkspaces` in the same order |
| FIT-SHARE-02 | S24 | 50 workspaces created in the test; share all | 201; 50 rows, positions 0 to 49 |
| FIT-SHARE-03 | S23 | 51 known workspaces | 400 `INVALID_LENGTH`; no flag row, no share rows |
| FIT-UNIQ-01 | S25 | create `PAYMENTS-API`; create `payments-api`, same owner | 409; exactly one row |
| FIT-UNIQ-02 | S29 | Payments owns `PAYMENTS-API`; create `payments-api` owned by Payments | 409; only the original |
| FIT-UNIQ-03 | S30 | Payments owns and shares `PAYMENTS-API` to Search; create `payments-api` owned by Search | 409; Search's list shows only the shared flag |
| FIT-UNIQ-04 | S33 | Payments owns `RATE-LIMIT`; Billing owns `RATE-LIMIT` at `"1"`; Billing shares to Payments | 409; Billing's shares and `ETag` `"1"` unchanged |
| FIT-UNIQ-05 | S34 | Payments owns `RATE-LIMIT`, shares to Search; Billing owns `RATE-LIMIT`, shares to Search | 409; Billing unchanged |
| FIT-UNIQ-06 | S27 | Payments owns `PAYMENTS-API`; Search owns `PAYMENTS-API`; Payments shares to Search | 409; Payments' shares and `ETag` unchanged |
| FIT-UNIQ-07 | S31 | Payments owns `CORE-SWITCH`, shares to Search; Billing owns `CORE-SWITCH` at `"1"`; Billing's flag moves to Search | 409; Billing's owner and `ETag` `"1"` unchanged |
| FIT-UNIQ-08 | S32 | Payments shares `PAYMENTS-API` to Billing; Search owns `ORDERS` shared to Billing at `"1"`; `ORDERS` renamed to `payments-api` | 409; `ORDERS` name and `ETag` `"1"` unchanged |
| FIT-UNIQ-09 | S35 | Payments shares `RATE-LIMIT` to Search; update lists Search twice | 400 `sharedWorkspaces[1]` `DUPLICATE`; unchanged |
| FIT-UNIQ-10 | S36 | `RATE-LIMIT` shared to Search at `"1"`; update with same name, owner and `[Search]` | 200; `ETag` `"2"`. **Detection limit:** this is a share-unchanged update, so the visible-name query is never reached (the clash check runs only when owner, name or an added share changes). It does not detect mutation (d); `PIT-VIS-03` is the detector |
| FIT-UNIQ-11 | S26, S37 | Payments shares `PAYMENTS-API` to Search; create `payments-api` owned by Billing | 201; `name` `PAYMENTS-API` |
| FIT-UNIQ-12 | S77 | Payments owns `PAY-API` shared to Search at `"1"`; update owner to Search and shares `[Search]` | 400 `sharedWorkspaces[0]` `SHARED_WITH_OWNER`; owner, shares and `ETag` unchanged |

### Value per type and type change

| ID | Basis | Arrange / act | Assert |
| :-- | :-- | :-- | :-- |
| FIT-VAL-01 | S80, S81 | BOOLEAN to HTTP-HEADER with matching value (200); a second BOOLEAN to SCHEDULED with `{"enabled":true}` (400) | first: type and value persisted; second: still BOOLEAN, `ETag` `"1"` |
| FIT-VAL-02 | S38, S41, S44, S45, S46, S47, S50, S57 | one flag per row through the host, then GET | 201; the returned tree equals the normalised value (ROLE dedupe gives `["ADMIN","BETA_TESTER"]`) |

### List

| ID | Basis | Arrange / act | Assert |
| :-- | :-- | :-- | :-- |
| FIT-LIST-01 | S62 | Payments owns `PAY-API`; Search owns `SHARED-TOGGLE` shared to Payments and `SEARCH-ONLY` | `?workspaceName=Payments team` returns `PAY-API`, `SHARED-TOGGLE`; `SEARCH-ONLY` absent |
| FIT-LIST-02 | S63 | same | `?workspaceName=PAYMENTS TEAM` returns the same array |
| FIT-LIST-03 | S64 | Global owns `CORE-TOGGLE`; Payments owns `PAY-API` | no parameter returns only `CORE-TOGGLE` |
| FIT-LIST-04 | S65 | no flags | `[]` |

### Workspace delete (state assertions)

| ID | Basis | Arrange / act | Assert |
| :-- | :-- | :-- | :-- |
| FIT-WSDEL-01 | W5 | Payments owns `PAY-API`; DELETE Payments | 409; detail contains `PAY-API`; Payments and `PAY-API` unchanged |
| FIT-WSDEL-02 | W6 | Payments shares `SHARED-TOGGLE` to Search; DELETE Search | 409; detail contains `SHARED-TOGGLE`; Search exists |
| FIT-WSDEL-03 | W2 | workspace with default `Standard Release`, no flags; DELETE | 204; GET 404; `Standard Release` still exists |
| FIT-WSDEL-04 | W8 | Global owns `CORE-TOGGLE`; DELETE Global | 409 (Global cannot be deleted); Global and `CORE-TOGGLE` unchanged |
| FIT-WSDEL-05 | W7 | Payments owns `PAY-API` at `"2"`; DELETE with `If-Match: "1"` | 412; Payments exists |
| FIT-WSDEL-06 | req: workspace delta (support) | share removed by PUT; then DELETE the workspace | 204. Proves the refusal follows current state, not history |

### Race tests (`FeatureFlagConcurrencyIT`)

**Protocol.** No fixed sleeps. A test-owned connection holds the contended row lock inside an open transaction. Each writer runs on its own thread through the real host and pool. The test polls `pg_stat_activity` (`wait_event_type = 'Lock'`) with a bounded timeout until the expected writers are blocked. Then it commits the holder, joins the writers, and asserts the outcome set and the invariants: no workspace sees two flags with the same stored name; no share row refers to a missing workspace; no flag refers to a missing workspace. If a path does not take the lock it should take, nothing blocks, the poll times out, and the test fails. That is the test's power.

| ID | Basis | Setup and race | Allowed outcome and invariant |
| :-- | :-- | :-- | :-- |
| RACE-01 | S28 | two creates of `canary-flag` and `CANARY-FLAG`, owner T, both lock T | exactly one 201 and one 409; one row |
| RACE-02 | D4 table | create `N` owned by T, versus share of an existing `N` flag (owned by S) into T; both lock T | exactly one wins: (201, 409) or (409, 200); invariant holds |
| RACE-03 | D4 table | share `F` into T, versus rename of `G` owned by T to `F`'s name; both lock T | one wins; invariant holds |
| RACE-04 | D4 table | owner change of `F` into W, versus create `N` owned by W; both lock W | one wins; invariant holds |
| RACE-05 | D4 table | rename `F` to `N` with T a kept target, versus create `N` owned by T; both lock T | one wins; invariant holds |
| RACE-06 | D4 table; req: create or update vs delete | share `F` into T, versus delete T; holder locks T | (share 200, delete 409) or (delete 204, share 400 `UNKNOWN_WORKSPACE`); no dangling share |
| RACE-07 | S86 | create owned by W, versus delete W | (201, delete 409) or (delete 204, create 400 `UNKNOWN_WORKSPACE`); no flag refers to a missing workspace |
| RACE-08 | D4 version guard | holder locks the flag row `FOR UPDATE`; share writer reads, then blocks at save; holder renames the flag to a non-clashing name and commits | the share retries and applies to the renamed flag: version 3, renamed name kept, target present. If the version guard is removed, the rename is lost, and the test fails |
| RACE-09 | D4 lock order | A: owner X, shares `[Y]`; B: owner Y, shares `[X]`; 50 iterations | no SQLSTATE 40P01 (deadlock) from either writer. 50 iterations is a choice, not a measured figure |
| RACE-10 | req: no lost update | two PUTs without `If-Match` on the same flag, status-only and value-only | both 200; final version 3; final state equals one of the two bodies (no lost update) |

API integration total: 47 (37 host tests, 10 race tests).

---

## Spec scenario to test mapping

Every scenario has at least one test ID.

| S# | Scenario | Test IDs |
| :-- | :-- | :-- |
| S1 | Create a feature flag | SVC-01, HTTP-01, FIT-CRUD-01 |
| S2 | A create without a workspace is rejected | CORE-OWN-02, HTTP-02 |
| S3 | Body properties | MAP-02, HTTP-01, CORE-SHARE-03 |
| S4 | Boundary lengths and repeated hyphens accepted | CORE-NAME-01, CORE-NAME-02, CORE-NAME-03, HTTP-15, FIT-NAME-01 |
| S5 | Name shorter than 3 rejected | CORE-NAME-04, HTTP-16 |
| S6 | Name longer than 64 rejected | CORE-NAME-05, HTTP-16 |
| S7 | Disallowed characters rejected | CORE-NAME-06, HTTP-16 |
| S8 | Leading or trailing hyphen rejected | CORE-NAME-07, HTTP-16 |
| S9 | Maximum description length accepted | CORE-DESC-01, HTTP-17 |
| S10 | Missing or blank description rejected | CORE-DESC-02, HTTP-18 |
| S11 | Over-long description rejected | CORE-DESC-03, HTTP-18 |
| S12 | U+0000 in description rejected | CORE-DESC-04, HTTP-18 |
| S13 | Unknown owning workspace rejected | SVC-02, HTTP-03 |
| S14 | Malformed owning workspace rejected | CORE-OWN-01, HTTP-04 |
| S15 | Workspace name not accepted as owner | CORE-OWN-04, HTTP-05 |
| S16 | Global owns a feature flag | CORE-OWN-03, HTTP-06, FIT-GLOBAL-01 |
| S17 | Shared with two workspaces | SVC-09, HTTP-07, PIT-REPO-02, FIT-SHARE-01 |
| S18 | Naming owning workspace rejected | SVC-05, HTTP-08 |
| S19 | Repeated workspace rejected | SVC-06, HTTP-09, PIT-MIG-10 |
| S20 | Global cannot be a sharing target | SVC-07, HTTP-10, PIT-MIG-09 |
| S21 | Unknown shared workspace rejected | SVC-04, HTTP-11 |
| S22 | Malformed shared workspace rejected | CORE-SHARE-01, HTTP-12 |
| S23 | More than 50 shared rejected | CORE-SHARE-02, HTTP-13, FIT-SHARE-03 |
| S24 | Exactly 50 shared accepted | CORE-SHARE-02, HTTP-14, FIT-SHARE-02 |
| S25 | Same name, same workspace rejected | SVC-10, HTTP-19, PIT-MIG-06, FIT-UNIQ-01 |
| S26 | Same name, another workspace accepted | SVC-14, PIT-MIG-06, PIT-VIS-04, FIT-UNIQ-11 |
| S27 | Share clashing with target's name rejected | SVC-29, FIT-UNIQ-06 |
| S28 | Concurrent creation of one name | RACE-01 |
| S29 | Create refused when workspace owns the name | SVC-10, HTTP-19, PIT-VIS-01, FIT-UNIQ-02 |
| S30 | Create refused when workspace is shared the name | SVC-12, PIT-VIS-02, FIT-UNIQ-03 |
| S31 | Owner change refused when new owner shared the name | SVC-25, FIT-UNIQ-07 |
| S32 | Name change refused when kept share target holds the name | SVC-27, PIT-VIS-05, FIT-UNIQ-08 |
| S33 | Share refused when target owns the name | SVC-29, FIT-UNIQ-04 |
| S34 | Share refused when target already shared the name | SVC-30, PIT-VIS-02, FIT-UNIQ-05 |
| S35 | Re-share listed twice rejected with 400 | SVC-31, FIT-UNIQ-09 |
| S36 | Kept share unchanged is not a repeat | SVC-28, PIT-VIS-03, FIT-UNIQ-10 |
| S37 | Same name, different workspace accepted (update case) | SVC-14, PIT-VIS-04, FIT-UNIQ-11 |
| S38 | Valid BOOLEAN accepted | CORE-VAL-01, HTTP-20, FIT-VAL-02 |
| S39 | BOOLEAN non-boolean rejected | CORE-VAL-02, HTTP-20 |
| S40 | BOOLEAN extra property rejected | CORE-VAL-03, HTTP-20 |
| S41 | ROLE-BASED duplicates removed | CORE-VAL-05, HTTP-21, FIT-VAL-02 |
| S42 | Empty ROLE-BASED list rejected | CORE-VAL-06, HTTP-21 |
| S43 | Blank USER-BASED entry rejected | CORE-VAL-07, HTTP-21 |
| S44 | JWT-CLAIM pairs validated | CORE-VAL-09, HTTP-21, FIT-VAL-02 |
| S45 | HTTP-HEADER requires both | CORE-VAL-11, HTTP-21, FIT-VAL-02 |
| S46 | REQUEST-BODY takes one expression | CORE-VAL-13, HTTP-21, FIT-VAL-02 |
| S47 | REQUEST-BODY syntax not validated | CORE-VAL-14, HTTP-21, PIT-JSON-04, FIT-VAL-02 |
| S48 | Unknown type rejected | CORE-VAL-16, HTTP-22 |
| S49 | Missing value rejected | CORE-VAL-17, HTTP-22 |
| S50 | Weekday schedule accepted | CRON-01, HTTP-23, FIT-VAL-02 |
| S51 | Six-field expression rejected | CRON-02, HTTP-23 |
| S52 | Out-of-range minute rejected | CRON-03, HTTP-23 |
| S53 | Month and day names rejected | CRON-04, HTTP-23 |
| S54 | Timezone property rejected | CORE-BODY-02, HTTP-24 |
| S55 | Range start after end rejected | CRON-05, HTTP-23 |
| S56 | Step of zero rejected | CRON-06, HTTP-23 |
| S57a | Start with a step accepted (G3) | CRON-12, HTTP-52 |
| S57 | Range with a step accepted | CRON-07, HTTP-23, FIT-VAL-02 |
| S58 | Status defaults to false | CORE-STATUS-01, SVC-01, HTTP-25 |
| S59 | Status set on create | CORE-STATUS-02, HTTP-25 |
| S60 | Status set on update | SVC-15, FIT-CRUD-04 |
| S61 | Non-boolean status rejected | CORE-STATUS-03, HTTP-25 |
| S62 | Filter returns owned and shared flags | SVC-36, PIT-LIST-01, HTTP-50, FIT-LIST-01 |
| S63 | Workspace name matched ignoring case | PIT-LIST-03, FIT-LIST-02 |
| S64 | Filter defaults to Global | SVC-35, HTTP-51, FIT-LIST-03 |
| S65 | Fresh system lists empty array | SVC-40, HTTP-47, FIT-LIST-04 |
| S66 | Unknown workspace name rejected | SVC-37, HTTP-48 |
| S67 | Workspace identifier not accepted as filter | SVC-38, HTTP-48 |
| S68 | Empty filter rejected | SVC-39, HTTP-49. **Partial:** code pending S9 |
| S69 | Retrieve existing flag | SVC-41, HTTP-26, FIT-CRUD-02 |
| S70 | Retrieve unknown flag | SVC-42, HTTP-26 |
| S71 | Update replaces the fields | SVC-15, HTTP-27, FIT-CRUD-03 |
| S72 | Matching If-Match succeeds | SVC-17, HTTP-28 |
| S73 | Stale If-Match rejected | SVC-18, HTTP-29, FIT-CRUD-05 |
| S74 | Update without If-Match proceeds | SVC-19, HTTP-30 |
| S75 | Updating unknown flag | SVC-21, HTTP-31 |
| S76 | Retries exhausted | SVC-20, HTTP-32. **Partial:** mechanism only |
| S77 | Owner change refuses kept share to new owner | SVC-26, HTTP-33, FIT-UNIQ-12 |
| S78 | Malformed If-Match on unknown flag before lookup | SVC-22, HTTP-34 |
| S79 | Malformed If-Match on existing flag changes nothing | SVC-23, HTTP-35 |
| S80 | Type change with matching value accepted | CORE-VAL-20, HTTP-36, FIT-VAL-01 |
| S81 | Type change with old value rejected | CORE-VAL-19, SVC-33, HTTP-37, FIT-VAL-01 |
| S82 | Invalid body before unknown workspace | SVC-24, HTTP-43 |
| S83 | Unknown owner before sharing rule | SVC-03, HTTP-44 |
| S84 | Sharing rule before name clash | SVC-11, HTTP-45 |
| S85 | Name clash reported last | SVC-13, HTTP-46 |
| S86 | Create collides with deletion of owning workspace | RACE-07 |
| S87 | Delete request refused | HTTP-38, FIT-DEL-01 |
| S88 | Malformed JSON rejected | HTTP-39 |
| S89 | Unsupported content type rejected | HTTP-40 |
| S90 | Invalid path identifier rejected | HTTP-41 |
| S91 | Unknown property rejected | CORE-BODY-01, HTTP-24 |
| S92 | Oversized body rejected | HTTP-42. **Partial:** location of the 256 KB limit unconfirmed |
| S93 | Read without credentials | FIT-ANON-01 |
| S94 | Write without credentials | FIT-ANON-02 |
| W1 | Delete, malformed If-Match, unknown workspace | WS-01. **Service level only** |
| W2 | Delete an existing workspace | WS-02, FIT-WSDEL-03 |
| W3 | Delete unknown workspace | WS-03. **Service level only** |
| W4 | Unknown reported before stale tag | WS-04. **Service level only** |
| W5 | Delete a workspace that owns a flag | WS-05, PIT-MIG-07, PIT-NAMES-01, FIT-WSDEL-01 |
| W6 | Delete a workspace with a feature flag shared with it | WS-06, PIT-MIG-08, FIT-WSDEL-02 |
| W7 | Stale tag reported before in-use refusal | WS-07, FIT-WSDEL-05 |
| W8 | Global reported before in-use refusal | WS-08, FIT-WSDEL-04 |
| W9 | Delete retries exhausted | WS-09, WS-10. **Partial:** mechanism only (trigger per round 8, G1) |

## Coverage summary

Of the 104 scenarios (95 feature-flag, 9 workspace):

- **Fully covered: 97.** 92 feature-flag scenarios, and 5 workspace scenarios (W2, W5, W6, W7, W8). Each has at least one planned test at a layer that can prove it.
- **Partially covered: 4.** The test exists, but the scenario's full assertion cannot be proven as written: S68, S76, S92 (feature-flag) and W9 (workspace).
- **Covered at service level only: 3.** W1, W3, W4. The HTTP status mapping relies on the existing `ApiExceptionHandler`. Add HTTP tests to `WorkspaceControllerContractTest` if they are not already there.
- **Not covered by any test: 0.** Every scenario has at least one test ID.

97 + 4 + 3 = 104.

## Gaps and reasons

- **S68 (empty filter), code pending.** The spec gives no error code. The design uses `INVALID` (open item S9). `SVC-39` and `HTTP-49` assert field and status only. Add the code assertion when S9 is decided.
- **S76 and W9 (retries exhausted), mechanism only.** Forcing 11 real stale writes on Postgres is not deterministic. `SVC-20` and `WS-09` prove the retry loop and the count with stubs. A real-database exhaustion test is not planned, and the plan does not claim one.
- **W9 retry trigger (per round 8, G1).** The spec's trigger is now: the refused delete's names query finds no blocking feature flag, because the blocker was removed between the refusal and the read. `WS-09` returns an empty names read on every attempt. `WS-10` removes the blocker before the names read on attempt 1, then deletes on attempt 2.
- **S92 (size limit), location unconfirmed.** The 256 KB limit is not yet located in the code. `HTTP-42` asserts a 4xx problem response with the body padded so size is the only fault. If no limit is configured, the body is accepted and the test fails. That is the correct result.
- **S93 and S94.** These pass only while requests are unauthenticated. This is the accepted risk. When authentication lands, these tests are meant to change.
- **Race outcomes.** S28, S86 and the RACE tests assert allowed outcome sets, not which request wins.
- **Mutation checks (not automated; run once code exists).** These show the tests have power:
  (a) remove the workspace lock from the share path: RACE-02 and RACE-03 must fail;
  (b) remove the version guard on save: RACE-08 must fail;
  (c) lock workspace rows in submitted order instead of ascending id: RACE-09 must show a 40P01;
  (d) remove the excluded-id parameter from the visible-name query: PIT-VIS-03 must fail. (FIT-UNIQ-10 is not a detector: its update never reaches the query.)
- **e2e and performance.** Owned by the `e2e-test` and `performance-test` artifacts. Not counted here.

## Conflicts and pinned choices

- **C1. Resolved (round 8, G1).** The spec and the design now share the retry trigger. See the W9 gap above.
- **C2. R2DBC `Json` binding is unverified (D2).** `PIT-JSON-01` is a gate. The design's fallback (a `String` field with a custom insert and update) is recorded as a change if it fails.
- **C3. Resolved (round 8, G3).** `5/15 * * * *` is accepted; the spec now states it in scenario S57a. Tested by `CRON-12` (unit) and `HTTP-52` (contract).
- **C4. Cron edges the spec does not state, not pinned.** Multiple spaces between fields; a step larger than the field's maximum (for example `*/60` in minutes); names other than `MON`. No test pins these until the spec decides.
- **C5. Repeated Global in a share list.** The spec's precedence lists the repeat rule before the Global rule, but per-entry index semantics are unstated. Only single-entry cases are pinned (`SVC-07`, `SVC-08`).
- **C6. List order (resolved, round 8, G2).** The spec says ascending by stored name in binary code-point order. `COLLATE "C"` gives that order. Stored names are ASCII only (`A-Z`, `0-9`, `-`), so byte order and code-point order are identical, and `COLLATE "C"` matches the spec exactly. `PIT-LIST-02` pins it: `A-B` comes before `AB`. A locale collation could ignore hyphens and would not match.
- **C7. Multiple unknown shares.** Which index is reported when several are unknown is unstated. `SVC-04` and `HTTP-11` use one unknown share.
- **C8. Shared-in clash has no database backstop (F1, intentional).** `PIT-KEY-01` pins this. Adding a backstop later means changing that test.

## Pending figures

- No latency, throughput or timing figures are asserted in this plan. The race tests use bounded polling, not measured durations. The 50-iteration count in `RACE-09` is a chosen value, not a measurement.
