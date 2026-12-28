# End-to-End Test Plan

**Status: run, 72 of 72 passing.** On a fresh PostgreSQL 16 database (container on port 5439, the API jar started with `FEATURIX_DB_PORT=5439`), `BASE_URL=http://localhost:8080 E2E_FRESH_DB=1 npx playwright test` gave 72 passed, 0 failed. The title mismatch noted below was resolved by changing the design, test plan and OpenAPI text to the code's `Reserved workspace name`.

## 1. Journeys

<!-- One Given/When/Then story per journey. Each maps 1:1 to a named test in the e2e suite. Spec ids are from
     specs/workspaces/spec.md (W), specs/workflows/spec.md (S). Each test body carries the same GIVEN/WHEN/THEN comments. -->

Every journey is API-only and uses the Playwright `request` fixture. No browser is launched. Journeys create their own rows through the `ledger` fixture (section 2). Only the two `fresh system` describes, plus the `fresh system` test in `workflows.spec.ts`, read the seeded state, and they run only with `E2E_FRESH_DB=1`.

### Workspaces (`tests/e2e/workspaces.spec.ts`)

### Journey: a workspace lives through create, read, list, update and delete
- **GIVEN** two environments, a workflow `Release path` and a workflow `Hotfix path`, both the journey's own
- **WHEN** the client creates a workspace on `Release path`, reads it, lists workspaces, updates it with `If-Match: "1"` to a new name, description and `Hotfix path`, then deletes it
- **THEN** create: 201, `Location` ends `/api/v1/workspaces/{id}`, `ETag: "1"`, body keys exactly `createdAt, defaultWorkflow, description, id, name, updatedAt`, `defaultWorkflow` keys exactly `id, name`, `createdAt` equals `updatedAt`. Read and list return the same body with `ETag: "1"`. Update: 200, `ETag: "2"`, same `id` and `createdAt`, `updatedAt` not earlier, and a read returns the same body. Delete: 204 with an empty body, then GET is a 404 problem, and both workflows are still 200.
- **Spec:** W01, W04, W39, W41, W55
- **Test:** `tests/e2e/workspaces.spec.ts` :: `a workspace lives through create, read, list, update and delete`

### Journey: workspaces are listed by name ignoring case, and two may share one default workflow
- **GIVEN** one workflow over two environments
- **WHEN** the client creates `payments team`, then `Alpha team`, both on that workflow, and lists workspaces
- **THEN** both creates show the same `defaultWorkflow`. The list is 200 `application/json`, its lower-cased names are non-decreasing across the whole list, each element has the six body keys, `Global` appears once, and the journey's two names appear as `Alpha team` before `payments team`.
- **Spec:** W02, W37
- **Test:** `tests/e2e/workspaces.spec.ts` :: `workspaces are listed by name ignoring case, and two may share one default workflow`

### Journey: names at the length bounds and with repeated separators are stored exactly as submitted
- **GIVEN** one workflow over two environments
- **WHEN** the client creates workspaces named with 5 characters, with 35 characters, and `<prefix>Dev  --  Prod` (repeated inner spaces)
- **THEN** each is 201 with `name` equal to the submitted value, and a GET of each returns the same `name`
- **Spec:** W06
- **Test:** `tests/e2e/workspaces.spec.ts` :: `names at the length bounds and with repeated separators are stored exactly as submitted`

### Journey: invalid names are rejected per field, and nothing is stored
- **GIVEN** one workflow, a valid description, and the workspace list as it stands
- **WHEN** the client creates one workspace per name: missing, `Rel1`, 36 `a`s, `Payments_team`, `Payments.team`, `Paymént team`, a name with a tab, ` Payments`, `Payments `, `-Payments`, `Payments-`
- **THEN** each is 400 `application/problem+json` with exactly one `errors` entry for `name`: `REQUIRED` for the missing name, `INVALID_LENGTH` with a message naming `5 and 35` for the two length cases, `INVALID_FORMAT` for the rest. The list is unchanged.
- **Spec:** W07, W08, W09, W10
- **Test:** `tests/e2e/workspaces.spec.ts` :: `invalid names are rejected per field, and nothing is stored`

### Journey: invalid descriptions are rejected per field, and nothing is stored
- **GIVEN** one workflow, a valid name, and the workspace list as it stands
- **WHEN** the client creates one workspace per description: missing, `""`, `"   "`, a 256-character description, and one containing U+0000
- **THEN** each is 400 `application/problem+json` with exactly one `errors` entry for `description`: `REQUIRED` for the first three, `MAX_LENGTH` with a message naming `255` for the long one, `INVALID_FORMAT` for U+0000. The list is unchanged.
- **Spec:** W16, W17, W18
- **Test:** `tests/e2e/workspaces.spec.ts` :: `invalid descriptions are rejected per field, and nothing is stored`

### Journey: boundary descriptions are accepted exactly, and supplementary characters count as two
- **GIVEN** one workflow over two environments
- **WHEN** the client creates a 255-character description, one of 127 emoji plus `a` (255 UTF-16 units), and one of 128 emoji (256 units)
- **THEN** the first two are 201 and return the description exactly, on create and on read. The third is 400 with an `errors` entry for `description` `MAX_LENGTH`.
- **Spec:** W15, W19
- **Test:** `tests/e2e/workspaces.spec.ts` :: `boundary descriptions are accepted exactly, and supplementary characters count as two`

### Journey: a missing, null, malformed, unknown or response-only default workflow is rejected, and nothing is stored
- **GIVEN** one workflow, a valid name and description, and the workspace list as it stands
- **WHEN** the client creates a workspace with no `defaultWorkflowId`, with `null`, with `not-a-uuid`, with a well-formed UUID of no workflow, and with a `defaultWorkflow` object added to a valid body
- **THEN** each is 400 `application/problem+json`: `REQUIRED`, `REQUIRED`, `INVALID_UUID`, `UNKNOWN_WORKFLOW` (message `No workflow exists with this identifier.`), and `UNKNOWN_PROPERTY` on `defaultWorkflow`. The list is unchanged.
- **Spec:** W03, W20, W21, W22, W25
- **Test:** `tests/e2e/workspaces.spec.ts` :: `a missing, null, malformed, unknown or response-only default workflow is rejected, and nothing is stored`

### Journey: an update changes the default workflow, and an unknown one changes nothing
- **GIVEN** a workspace on `Release path` and a second workflow `Hotfix path`
- **WHEN** the client updates the workspace to `Hotfix path` with `If-Match: "1"`, then updates it with a new name, description and an unknown workflow id
- **THEN** the first is 200 with `defaultWorkflow` `Hotfix path`, `ETag: "2"`, and `Release path` still exists. The second is 400 with exactly one `errors` entry for `defaultWorkflowId` `UNKNOWN_WORKFLOW`, and the workspace GET keeps its body and `ETag: "2"`.
- **Spec:** W23, W24, W42
- **Test:** `tests/e2e/workspaces.spec.ts` :: `an update changes the default workflow, and an unknown one changes nothing`

### Journey: names are unique ignoring case, and a workspace may change the case of its own name
- **GIVEN** `Payments team` and `Search team` on one workflow, and the `Search team` GET body and `ETag: "1"`
- **WHEN** the client creates a workspace named in upper case as `Payments team`, renames `Search team` to `Payments team` in lower case, then changes only the letter case of `Payments team`'s own name with `If-Match: "1"`
- **THEN** the create is 409 `application/problem+json`, title `Workspace name conflict`, detail `A workspace with the same name already exists.`, and only one workspace has that name ignoring case. The rename is 409 and `Search team` keeps its body and `ETag: "1"`. The case-only change is 200 with the new case and `ETag: "2"`.
- **Spec:** W11, W12, W13
- **Test:** `tests/e2e/workspaces.spec.ts` :: `names are unique ignoring case, and a workspace may change the case of its own name`

### Journey: concurrent creates of one name produce one 201 and one 409
- **GIVEN** one workflow over two environments
- **WHEN** the client sends two creates at the same time, named `Canary team` and `canary TEAM`
- **THEN** the statuses are exactly `[201, 409]`, the 409 is an `application/problem+json`, and exactly one workspace has that name ignoring case
- **Spec:** W14
- **Test:** `tests/e2e/workspaces.spec.ts` :: `concurrent creates of one name produce one 201 and one 409`

### Journey: a stale If-Match cannot update or delete, and the current one is honoured
- **GIVEN** a workspace advanced to `ETag: "2"` by an update with `If-Match: "1"`
- **WHEN** the client updates with `If-Match: "1"`, deletes with `If-Match: "1"`, then deletes with `If-Match: "2"`
- **THEN** the first two are 412 `application/problem+json`, and the workspace is unchanged at `ETag: "2"`. The last is 204.
- **Spec:** W58, W59, W60
- **Test:** `tests/e2e/workspaces.spec.ts` :: `a stale If-Match cannot update or delete, and the current one is honoured`

### Journey: a malformed If-Match is refused even for an unknown workspace
- **GIVEN** an identifier that matches no workspace, and one workflow
- **WHEN** the client updates with `If-Match: abc` and `If-Match: W/"1"`, deletes with the same two headers, and updates with `If-Match: abc` and a 4-character name
- **THEN** the first four are each 412 `application/problem+json` (not 404), with a detail that does not mention a workflow or environment. The last is 400 with an `errors` entry for `name` `INVALID_LENGTH`: the invalid body is still reported first.
- **Spec:** W52, W54
- **Test:** `tests/e2e/workspaces.spec.ts` :: `a malformed If-Match is refused even for an unknown workspace`

### Journey: an unknown workspace is 404 on read, update and delete
- **GIVEN** an identifier that matches no workspace, and a valid body
- **WHEN** the client reads it, updates it with a valid body, deletes it, and deletes it with `If-Match: "1"`
- **THEN** each is 404 `application/problem+json` with `instance` equal to that path. The stale tag on the last delete does not turn the 404 into a 412.
- **Spec:** W40, W43, W56, W57
- **Test:** `tests/e2e/workspaces.spec.ts` :: `an unknown workspace is 404 on read, update and delete`

### Journey: an update reports the first failing rule in precedence order
- **GIVEN** a workspace advanced to `ETag: "2"`, a workflow, an identifier of no workspace, and an identifier of no workflow
- **WHEN** the client updates an unknown workspace with a 4-character name; updates an unknown workspace with `If-Match: "1"` and an unknown workflow; updates the existing workspace with `If-Match: "1"` and an unknown workflow
- **THEN** the first is 400 with an `errors` entry for `name` `INVALID_LENGTH`, not 404. The second is 404, not 412 or 400. The third is 412, not 400, and the workspace is unchanged at `ETag: "2"`.
- **Spec:** W47, W48, W49
- **Test:** `tests/e2e/workspaces.spec.ts` :: `an update reports the first failing rule in precedence order`

### Journey: a workflow rename shows in the workspace without changing its version or timestamp
- **GIVEN** a workspace at `ETag: "1"` on `Release path`, with its `updatedAt` recorded
- **WHEN** `Release path` is renamed to `Release route` with `If-Match: "1"`, the workspace is read, and the workspace is updated with an `If-Match` taken before the rename
- **THEN** the rename is 200. The read shows `defaultWorkflow` with the same id and the name `Release route`, `ETag: "1"`, and an unchanged `updatedAt`. The update is 200 with `ETag: "2"`, not 412.
- **Spec:** W05, W62, W63
- **Test:** `tests/e2e/workspaces.spec.ts` :: `a workflow rename shows in the workspace without changing its version or timestamp`

### Journey: malformed, unknown-field and unreadable requests are 400 problems that store nothing
- **GIVEN** one workflow
- **WHEN** the client posts broken JSON, posts a `text/plain` body, posts a valid body with an extra `color` property, and gets `/api/v1/workspaces/not-a-uuid`
- **THEN** each of the first three is 400 `application/problem+json` with `instance` set to the request path. The extra property is an `errors` entry for `color` `UNKNOWN_PROPERTY`. The path request is 400 with exactly one `errors` entry for `workspaceId` `INVALID_UUID` whose message names the workspace identifier and not an environment or workflow. Nothing from the journey is stored.
- **Spec:** W67, W68
- **Test:** `tests/e2e/workspaces.spec.ts` :: `malformed, unknown-field and unreadable requests are 400 problems that store nothing`

### Journey: an oversized request body is a 4xx problem and stores nothing
- **GIVEN** one workflow, and a create body asserted in the test to be larger than 256 KB
- **WHEN** the client posts it
- **THEN** the status is 4xx and never 5xx, `content-type` contains `application/problem+json`, the body's `status` equals the response status, and nothing from the journey is stored. The exact status is not fixed by the spec, so the journey asserts only the 4xx range.
- **Spec:** W36
- **Test:** `tests/e2e/workspaces.spec.ts` :: `an oversized request body is a 4xx problem and stores nothing`

### Journey: the workspace API needs no credentials
- **GIVEN** one workflow, and a client that sends no `Authorization` header (the request fixture sends none)
- **WHEN** the client lists workspaces and creates one
- **THEN** the list is 200 `application/json` and the create is 201
- **Spec:** W69, W70
- **Test:** `tests/e2e/workspaces.spec.ts` :: `the workspace API needs no credentials`

### Global workspace (`tests/e2e/global-workspace.spec.ts`)

### Journey (fresh): a fresh system lists only Global, which uses Standard Release
- **GIVEN** a freshly migrated deployment (run only with `E2E_FRESH_DB=1`)
- **WHEN** an anonymous client lists workspaces
- **THEN** 200 `application/json` with exactly one workspace, `Global`, whose `defaultWorkflow.name` is `Standard Release`, with the six body keys
- **Spec:** W26, W38
- **Test:** `tests/e2e/global-workspace.spec.ts` :: `fresh system` › `a fresh system lists only Global, which uses Standard Release`

### Journey (fresh): Global on a fresh system has ETag "1", a stable identifier and a non-blank description
- **GIVEN** a freshly migrated deployment (`E2E_FRESH_DB=1`)
- **WHEN** the client retrieves Global twice
- **THEN** both reads return `ETag: "1"`, the same UUID identifier, and a non-blank description of at most 255 characters
- **Spec:** W27
- **Test:** `tests/e2e/global-workspace.spec.ts` :: `fresh system` › `Global on a fresh system has ETag "1", a stable identifier and a non-blank description`

### Journey: Global cannot be created under any letter case
- **GIVEN** one workflow, and the workspace list as it stands
- **WHEN** the client creates workspaces named `Global`, `GLOBAL` and `global` on a valid workflow, then creates `Global` on an unknown workflow
- **THEN** each of the first three is 409 `application/problem+json` with `detail` `The name Global is reserved.`. The last is 400 with an `errors` entry for `defaultWorkflowId` `UNKNOWN_WORKFLOW`, not a 409, so the workflow is reported before the reserved name. The list is unchanged, with one Global.
- **Spec:** W28, W29, W45, W46
- **Test:** `tests/e2e/global-workspace.spec.ts` :: `Global cannot be created under any letter case`

### Journey: Global's name is locked, and no other workspace can take it
- **GIVEN** Global, one workflow, and a workspace `Payments team`
- **WHEN** the client renames Global to `Everyone team` and to `GLOBAL` (both with `If-Match` the current tag); renames `Payments team` to `global`; renames Global to the name `Payments team` uses; and updates Global with a locked name and an unknown workflow
- **THEN** the first two and the fourth are 409 with `detail` `The name of the Global workspace cannot be changed.`. The third is 409 with `detail` `The name Global is reserved.`. The fifth is 409 with the locked-name detail, not a duplicate-name conflict. The last is 400 with an `errors` entry for `defaultWorkflowId` `UNKNOWN_WORKFLOW`. Global and `Payments team` are unchanged, with their ETags.
- **Spec:** W30, W31, W32, W50, W51
- **Test:** `tests/e2e/global-workspace.spec.ts` :: `Global's name is locked, and no other workspace can take it`

### Journey: Global cannot be deleted, with or without a tag that does not match its version
- **GIVEN** Global and its current ETag
- **WHEN** the client deletes Global without a tag, then with a tag one above its current version
- **THEN** the first is 409 `application/problem+json` with `detail` `The Global workspace cannot be deleted.`. The second is 412, not 409. Global still exists unchanged. (On a fresh system no older version exists to send, so the mismatched tag is one above the current version. The spec's "stale" means "does not match".)
- **Spec:** W34, W35
- **Test:** `tests/e2e/global-workspace.spec.ts` :: `Global cannot be deleted, with or without a tag that does not match its version`

### Journey: Global keeps its name while its description and default workflow change (mutating, restored)
- **GIVEN** Global, and a second workflow `Hotfix path` over two environments
- **WHEN** the client updates Global with its name, the description `Shared by everyone`, and the `Hotfix path` workflow, with the current `If-Match`
- **THEN** 200 with the same identifier, name `Global`, the new description, `defaultWorkflow` `Hotfix path`, and the next ETag (`"2"` on a fresh system). **Teardown (`finally`):** Global is restored to its original description and default workflow with its current tag, and the restore is asserted to be 200 with the original values.
- **Spec:** W33
- **Test:** `tests/e2e/global-workspace.spec.ts` :: `Global keeps its name while its description and default workflow change`

### Standard Release (`tests/e2e/standard-release.spec.ts`)

### Journey (fresh): a fresh system has Standard Release with four ordered steps and ETag "1"
- **GIVEN** a freshly migrated deployment (`E2E_FRESH_DB=1`)
- **WHEN** an anonymous client lists workflows and retrieves Standard Release
- **THEN** the list holds only `Standard Release`, its steps are `Dev, Test, Stage, Production` in that order, and its `ETag` is `"1"`
- **Spec:** S01 (and S08, which is asserted in `workflows.spec.ts`)
- **Test:** `tests/e2e/standard-release.spec.ts` :: `fresh system` › `a fresh system has Standard Release with four ordered steps and ETag "1"`

### Journey (fresh): Standard Release steps reference the seeded environments by identifier
- **GIVEN** a freshly migrated deployment (`E2E_FRESH_DB=1`)
- **WHEN** the client retrieves Standard Release and lists environments
- **THEN** each step's `environmentId` equals the `id` of the environment with the same name
- **Spec:** S02
- **Test:** `tests/e2e/standard-release.spec.ts` :: `fresh system` › `Standard Release steps reference the seeded environments by identifier`

### Journey (fresh): the seeded environments are in use by Standard Release
- **GIVEN** a freshly migrated deployment (`E2E_FRESH_DB=1`), in which `Dev` is used by Standard Release
- **WHEN** the client deletes `Dev`
- **THEN** 409 `application/problem+json` whose detail contains `Standard Release`, and `Dev` still exists
- **Spec:** S05
- **Test:** `tests/e2e/standard-release.spec.ts` :: `fresh system` › `the seeded environments are in use by Standard Release`

### Journey: a workflow named STANDARD RELEASE in another letter case is a conflict
- **GIVEN** two environments, and Standard Release as it stands
- **WHEN** the client creates a workflow named `STANDARD RELEASE`
- **THEN** 409 `application/problem+json`, and Standard Release is unchanged (the list holds exactly one workflow with that name ignoring case, equal to its earlier body)
- **Spec:** S03
- **Test:** `tests/e2e/standard-release.spec.ts` :: `a workflow named STANDARD RELEASE in another letter case is a conflict`

### Journey: Standard Release cannot be deleted while Global uses it
- **GIVEN** Standard Release, the default workflow of Global
- **WHEN** the client deletes it
- **THEN** 409 `application/problem+json` with `title` `Workflow in use`, `type` `https://featurix.io/problems/workflow-in-use`, and a detail containing `Global`. Standard Release still exists.
- **Spec:** S04
- **Test:** `tests/e2e/standard-release.spec.ts` :: `Standard Release cannot be deleted while Global uses it`

### Journey: deleting a client workflow leaves Standard Release listed, in name order
- **GIVEN** a client workflow over two environments
- **WHEN** the client deletes it and lists workflows
- **THEN** the delete is 204, Standard Release is listed exactly once, the client workflow is absent, and the list's lower-cased names are non-decreasing
- **Spec:** S07, S09
- **Test:** `tests/e2e/standard-release.spec.ts` :: `deleting a client workflow leaves Standard Release listed, in name order`

### Workflow deletion in use (`tests/e2e/workflows-in-use.spec.ts`)

### Journey: a workflow used as a workspace default cannot be deleted, and the 409 names those workspaces
- **GIVEN** `Release path` as the default of `Payments team` and `Search team`, and `Hotfix path` as the default of `Unrelated team`
- **WHEN** the client deletes `Release path`
- **THEN** 409 `application/problem+json` with `title` `Workflow in use` and `detail` `The workflow is the default workflow of these workspaces: <Payments team>, <Search team>.` (name order, no unrelated workspace). `Release path` is GET 200 with `ETag: "1"` and an unchanged body, and the three workspaces are unchanged.
- **Spec:** S13
- **Test:** `tests/e2e/workflows-in-use.spec.ts` :: `a workflow used as a workspace default cannot be deleted, and the 409 names those workspaces`

### Journey: a stale If-Match cannot delete a workflow in use
- **GIVEN** `Release path` advanced to `ETag: "2"` by an update with `If-Match: "1"`, used by `Payments team`
- **WHEN** the client deletes `Release path` with `If-Match: "1"`
- **THEN** 412 `application/problem+json`, and `Release path` is GET 200 with `ETag: "2"`
- **Spec:** S14
- **Test:** `tests/e2e/workflows-in-use.spec.ts` :: `a stale If-Match cannot delete a workflow in use`

### Journey: a workflow is deletable once no workspace uses it as its default, and its environments stay
- **GIVEN** `Release path` used by `Payments team`, and `Hotfix path`, over the same two environments
- **WHEN** the client moves `Payments team` to `Hotfix path` with `If-Match: "1"`, then deletes `Release path`
- **THEN** the move is 200 with `ETag: "2"`. The delete is 204 with an empty body, and `Release path` is a 404 problem afterwards. Both environments are GET 200, and the workspace's `defaultWorkflow` is `Hotfix path`.
- **Spec:** S16 (the update-to-another-default route; the delete-the-workspace route is not separately journeyed)
- **Test:** `tests/e2e/workflows-in-use.spec.ts` :: `a workflow is deletable once no workspace uses it as its default, and its environments stay`

### Existing journeys retained (`tests/e2e/workflows.spec.ts`, `environments.spec.ts`, `environments-in-use.spec.ts`)

- **Changed:** `fresh system` › `a fresh system lists no workflows` is now `a fresh system lists only Standard Release` (gated). The seed makes an empty list wrong (spec S08, and the MODIFIED "List workflows" requirement). Its assertion is the only change to an existing test.
- **Kept, unchanged:** the 24 journeys in `workflows.spec.ts` (including the malformed `If-Match` on an unknown workflow, which covers S10, and the unknown-workflow 404 journey, which covers S12, and the delete journey, which covers S11), the 12 in `environments.spec.ts`, and the 3 in `environments-in-use.spec.ts`. They use only ledger-created rows, and their assertions hold under the seed. Their `whole list` checks are lower-case ordering checks, which hold with `Standard Release` in the list.

## 2. Environment

- **Target:** read from `BASE_URL`. `tests/e2e/playwright.config.ts` now defaults to `http://localhost:8080` when it is unset (it previously threw). No host, port or token appears in any spec.
- **Seed data:** the journeys create their own environments, workflows and workspaces through the `ledger` fixture (`tests/e2e/support/featurix.ts`). Names carry a per-journey prefix `e2e-<8 random hex>-`, so runs do not collide. The exceptions are the 5-character name (`w` plus four random letters or digits, which cannot carry the prefix) and the two literal names `Everyone team` and `STANDARD RELEASE` / `global`, which are only ever refused and never stored.
  - **Teardown** runs after every journey, including failed ones, in this order: workspaces, then workflows (steps go with them), then environments. A 404 counts as already removed. Any other status fails the test. Workspaces are deleted first so that no workspace blocks a workflow delete.
  - **Seeded rows read by the suite:** `Global` (read by identifier, found through the list, never hardcoded), `Standard Release` (found by name), and the environments `Dev`, `Test`, `Stage`, `Production` (found by name). Seeded rows are never created, deleted or renamed here.
  - **The only mutation of a seeded row:** `Global keeps its name while its description and default workflow change`. It changes Global's description and default workflow and restores both in `finally`. The restore is asserted. Its ETag is no longer `"1"` after it runs, so the fresh-system ETag check must run before it. Within `global-workspace.spec.ts` the fresh-system describe is defined first and the mutating journey last, and `playwright.config.ts` runs one worker, so tests run in that order. The order in which Playwright loads the files (and so where `standard-release.spec.ts` and `workspaces.spec.ts` fall relative to it) is not verified by running. None of those later files depends on Global's ETag. If the restore fails, Global keeps the changed values, and the ledger teardown fails loudly (the ledger workflow is still in use). That is the intended signal, not a silent leak.
- **Fresh-system journeys:** the four describes named `fresh system` (`workflows.spec.ts`, `global-workspace.spec.ts`, `standard-release.spec.ts`) read the seeded state and run only with `E2E_FRESH_DB=1`. Run them alone on a freshly migrated database, before any other run.
- **Secrets:** none. The API has no authentication for this change. The suite sends no `Authorization` header and contains no credential.

## 3. Exit Criteria

**Status: not met. The suite has not been run.**

Commands to run, from `tests/e2e` against a local API built from this repository on a freshly migrated PostgreSQL:

```
BASE_URL=http://localhost:8080 E2E_FRESH_DB=1 npx playwright test --grep "fresh system"
BASE_URL=http://localhost:8080 npx playwright test
```

Exit criteria for this artifact to be satisfied:
- The fresh-system run passes on a freshly migrated database (the gated tests in the four `fresh system` describes).
- The full run has zero failures. The gated tests are skipped without `E2E_FRESH_DB=1`.
- After the full run, `GET /api/v1/workspaces` lists only `Global`, `GET /api/v1/workflows` lists only `Standard Release`, and the environments are exactly `Dev`, `Production`, `Stage`, `Test` (no `e2e-` rows remain), and Global's description and default workflow are the seeded values.

**Verified by reading (not by running):**
- Routes, verbs, status codes and headers: `WorkspaceController` (`/api/v1/workspaces`, `ETag` from the version, `Location` on create, 204 on delete, `If-Match` on update and delete).
- Body shape: `WorkspaceResponse` (six properties, `defaultWorkflow` with `id` and `name`, no version) and `WorkspaceRequest` (`name`, `description`, `defaultWorkflowId` bound as a string, so a malformed value reaches `INVALID_UUID` on that field).
- Field codes and messages: `FieldErrors` (`REQUIRED` for `NotNull`/`NotBlank`, `INVALID_LENGTH` with `5 and 35`, `MAX_LENGTH` with `255`, `INVALID_FORMAT` for name, description NUL and the path, `INVALID_UUID` for `defaultWorkflowId`), `InputErrors` (`UNKNOWN_PROPERTY`, `workspaceId` `INVALID_UUID` with the workspace message), `ApiExceptionHandler` (`UNKNOWN_WORKFLOW` with `No workflow exists with this identifier.`).
- Problem types and details: `ProblemFactory` (`workspace-name-reserved` detail `The name Global is reserved.`, `workspace-name-locked` detail `The name of the Global workspace cannot be changed.`, `global-workspace-undeletable` detail `The Global workspace cannot be deleted.`, `workspace-name-conflict` detail `A workspace with the same name already exists.`, `workflow-in-use` detail `The workflow is the default workflow of these workspaces: <names>.`, `Concurrent update conflict` title, `precondition-failed` 412, unsupported media type mapped to 400).
- Precedence: `WorkspaceService` checks the malformed tag first, then `findById`, the version, the workflow lock, the Global name lock, the reserved name. Delete checks the tag, then the existence, the version, then Global. These match the spec's order for every journey above.
- Seed and existing-test interaction: `Standard Release` and `Global` are seeded by changesets 005 and 006 of `003-create-workspaces.yaml` (confirmed by grep: the names, the fixed Global identifier, and the guard trigger's message; the full changeset bodies were not read). The existing tests were read for assumptions that the seed breaks. The one break was `a fresh system lists no workflows`, and it is corrected. The environment and environment-in-use journeys create their own rows, so they are unaffected.

**Known gaps and limits:**
- **Not run.** Every claim above is by reading, including that the TypeScript transpiles and that Playwright 1.66.x supports `expect(value, message)` (the archived workflow-api plan verified that signature). Run the commands in section 3 before relying on this suite.
- **Spec ids not covered here:** W44 (create precedence, invalid body before an unknown workflow: the contract test covers it), W53 and W64 to W66 (held-transaction races: integration tests), W61 (retry exhaustion: slice test). S06 and S15 (retries, and unknown-before-in-use: slice tests). These are not user journeys, and their evidence is the integration and slice tests named in `test-plan.md`.
- **Title mismatch between design and code:** `design.md` and `test-plan.md` name the reserved-name title `Workspace name reserved` and the locked-name title `Workspace name locked`. The code (`ProblemFactory`) uses `Reserved workspace name` and `Workspace name locked`. The spec does not fix titles, so the e2e suite asserts only `type`, `status` and `detail` for those, and does not assert the title. Surfaced for the design owner to reconcile.
- **Ordering dependency:** the fresh-system ETag `"1"` check depends on running before W33. The file order and one worker provide that. A parallel run is not supported by `playwright.config.ts`.
- **5-character name:** `w` plus four random characters (62^4 values). A leftover row with the same value would make it a 409. The chance is negligible but not zero, as in the workflow suite.
- **Whole-list ordering:** the ordering journeys check the whole list, which assumes stored names are ASCII. The name rules enforce that.
- **Fresh-system ETag after W33:** a `"1"` assertion on Global is only valid before W33 runs in the same deployment, which is why it is gated on `E2E_FRESH_DB`.
- **Type-check:** there is no `tsconfig.json` in `tests/e2e`, so nothing has been type-checked with strict settings. The runtime transpiles the TypeScript.
