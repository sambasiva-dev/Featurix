# End-to-End Test Plan

**Status: written, not run.** The Role API does not exist yet (`design.md`: "none of the role components exist yet"; every task in `tasks.md` is unchecked), so there is nothing deployed to run against. The suite was authored by reading the specs, `design.md`, `test-plan.md`, the existing suite and the archived `workspace-api` plan. It has not been executed or type-checked (no `tsconfig.json` in `tests/e2e`, and this authoring session had no shell). Until the API is implemented and deployed, the journeys are verified only by the unit, contract, slice and integration tests of `test-plan.md`, which run in-process. No e2e coverage is claimed.

## 1. Journeys

Every journey is API-only and uses the Playwright `request` fixture; no browser is launched. Spec ids are the scenario titles in `specs/roles/spec.md` and `specs/environments/spec.md`. Journeys create their own roles (`roles` fixture) and environments, workflows (`ledger` fixture) and never change a seeded role: a seeded role's `ETag` cannot be restored once it moves, so the seeded-role scenarios that mutate (rename `Tester`, delete `Business-Owner`, change Admin's description, add or remove a grant on `Developer` or `Tester`) are covered on a role the journey created, or left to the integration tests. Journeys marked (fresh) run only with `E2E_FRESH_DB=1`.

### Roles (`tests/e2e/roles.spec.ts`)

### Journey (fresh): a fresh system lists the six seeded roles in name order, each at ETag "1"
- **GIVEN** a freshly migrated deployment
- **WHEN** an anonymous client lists roles twice and retrieves each role
- **THEN** 200 `application/json`; exactly `Admin, Business-Owner, Developer, Manager, Team-Lead, Tester` in that order; the same ids on both lists; each has exactly `createdAt, description, effectiveGrants, grants, id, name, updatedAt`, a UUID `id`, a non-blank description of at most 255 characters, ISO-8601 UTC timestamps; each GET is 200 with `ETag: "1"` and a body equal to the list element.
- **Spec:** A fresh system lists the six roles; Seeded roles are retrievable by identifier
- **Test:** `tests/e2e/roles.spec.ts` :: `fresh system` › `a fresh system lists the six seeded roles in name order, each at ETag "1"`

### Journey (fresh): every seeded role holds exactly its documented grants and effective grants
- **GIVEN** a freshly migrated deployment and its four seeded environments (found by name at run time)
- **WHEN** the client lists the roles
- **THEN** each role's `grants` equal, as a set, the four default views on `Dev, Test, Stage, Production` plus its extras (Admin all eight everywhere; Developer `Manage-Flag@Dev`; Tester `Edit-Flag`, `Approve-Propagation` on Test; Team-Lead the same on Test and Stage; Manager `Manage-Flag`, `Manage-Workspace`, `Approve-Propagation` everywhere; Business-Owner `Edit-Flag`, `Approve-Propagation` on Stage and Production). Counts of grants/effective grants: Admin 32/32, Developer 17/18, Tester 18/18, Team-Lead 20/20, Manager 28/32, Business-Owner 20/20. `effectiveGrants` equal the explicit set plus implied grants on the same environment. Every grant has exactly `responsibility` and `environment{id,name}`, its environment id is the seeded one for that name, and both arrays are in the documented order. The expected sets are written in `support/roles.ts` from the spec, not read from the server.
- **Spec:** Admin holds everything; Developer, Tester, Team-Lead, Manager, Business-Owner scenarios; Every seeded role can view everything; No seeded role holds more than listed
- **Test:** `tests/e2e/roles.spec.ts` :: `fresh system` › `every seeded role holds exactly its documented grants and effective grants`

### Journey: the eight responsibilities are a fixed read-only list
- **GIVEN** the deployed API
- **WHEN** an anonymous client lists responsibilities, then `POST`s `{"name":"Delete-Flag"}`
- **THEN** 200 `application/json` with exactly the eight names in order `Approve-Propagation … View-Workspace`, each with exactly `name` and `implies`; `Manage-Flag` implies `["Edit-Flag","View-Flag"]`, `Manage-Workspace` implies `["View-Workspace"]`, the other six `[]`; the POST is a 405 `application/problem+json` with `Allow` containing `GET`; a second list is equal to the first.
- **Spec:** The eight responsibilities are listed; Implications are reported; Responsibilities cannot be written
- **Test:** `tests/e2e/roles.spec.ts` :: `the eight responsibilities are a fixed read-only list`

### Journey: a role lives through create, read, list, update and delete
- **GIVEN** the four seeded environments and an unused role name
- **WHEN** the client creates the role, reads it, lists roles, updates it with `If-Match: "1"`, and deletes it
- **THEN** create: 201 `application/json`, `Location` ending `/api/v1/roles/{id}`, `ETag: "1"`, exactly the seven properties, equal `createdAt`/`updatedAt`, and the four default views on each seeded environment as both `grants` and `effectiveGrants` (16 each, ordered). Read and list return the same body; the list is in name order ignoring case. Update: 200, `ETag: "2"`, same `id`/`createdAt`, `updatedAt` not earlier, grants unchanged, and a read agrees. Delete: 204 empty body, then GET is a 404 problem.
- **Spec:** Create a role; A new role's effective grants equal its default grants; Body properties; Retrieve an existing role; Update replaces name and description; Update leaves grants unchanged; Delete an existing role; Matching If-Match; Read without credentials; Write without credentials
- **Test:** `tests/e2e/roles.spec.ts` :: `a role lives through create, read, list, update and delete`

### Journey: adding and removing a grant moves the ETag, and a repeat changes nothing
- **GIVEN** a new role at `ETag: "1"` with 16 default grants on the seeded environments
- **WHEN** the client adds `Manage-Flag` on Dev, repeats it, removes it, repeats the removal, then removes the default `View-Workflow` on Production
- **THEN** add: 200, `ETag: "2"`, 17 grants including `Manage-Flag@Dev`, 18 effective grants adding `Edit-Flag@Dev`. Repeat add: 200, same body, `ETag: "2"`, same `updatedAt`, grant present once. Remove: 200, `ETag: "3"`, back to the 16 defaults (grants and effective). Repeat remove: 200, same body and `ETag: "3"`. Default-view removal: 200, `ETag: "4"`, 15 grants; a read agrees.
- **Spec:** Add a grant; Adding the same grant twice is idempotent; Remove a grant; Removing the same grant twice is idempotent; Removing a default view is allowed; Role optimistic concurrency (version moves only on a change; see also "Adding an existing grant is idempotent" and "Removing a grant is idempotent and isolated")
- **Test:** `tests/e2e/roles.spec.ts` :: `adding and removing a grant moves the ETag, and a repeat changes nothing`

### Journey: implied grants are effective, stay in one environment, and survive removal of the grant that implied them
- **GIVEN** a new role
- **WHEN** the client adds `Manage-Flag` on Dev, then the implied `Edit-Flag` on Dev, then removes `Manage-Flag` on Dev
- **THEN** after the first add, effective grants contain `Edit-Flag`, `Manage-Flag`, `View-Flag` on Dev, nothing implied on Test, Stage or Production, and `Edit-Flag@Dev` is not an explicit grant. Adding `Edit-Flag` records it explicitly, `ETag: "3"`, the effective set is unchanged, and `Edit-Flag@Dev` appears once in it. Removing `Manage-Flag`: 200, `ETag: "4"`, `Edit-Flag@Dev` still explicit, `Manage-Flag@Dev` gone from both arrays.
- **Spec:** Effective grants include implied grants; Implication stays within one environment; Adding an implied grant records it explicitly; Removing a manage grant keeps explicit implied grants
- **Test:** `tests/e2e/roles.spec.ts` :: `implied grants are effective, stay in one environment, and survive removal of the grant that implied them`

### Journey: grant requests for unknown or malformed parts are refused and change nothing
- **GIVEN** a role at `ETag: "1"`, the seeded Dev, a role id and an environment id that match nothing
- **WHEN** the client adds or removes grants with responsibility `Delete-Flag`, `manage-flag`, `MANAGE-FLAG`; with an unknown environment; with an unknown role; and with a malformed role id or environment id
- **THEN** each unknown part is a 404 `application/problem+json` and each malformed id a 400 `application/problem+json`, `instance` equal to the request path; the role then reads with `ETag: "1"` and a body equal to the original.
- **Spec:** Add an unknown responsibility; Responsibility names are case-sensitive; Add on an unknown environment; Add to an unknown role; Malformed identifier in the path; Remove an unknown responsibility; Remove from an unknown role; Remove on an unknown environment
- **Test:** `tests/e2e/roles.spec.ts` :: `grant requests for unknown or malformed parts are refused and change nothing`

### Journey: role names are validated per field and nothing is stored
- **GIVEN** payloads that each break one rule, and the role names as they stand
- **WHEN** the client creates a role with name `ab`, 36 letters, missing, `null`, `""`, `"   "`, `Team_Lead`, `Team Lead`, `Team.Lead`, `Équipe`; with a missing, `null`, empty, blank or 256-character description; with `grants`, with `effectiveGrants`, and with `color`
- **THEN** each is a 400 `application/problem+json` (`instance` `/api/v1/roles`) whose `errors` array has an entry for the named field with a non-blank `code` and `message`; the role names afterwards equal the names before. The suite does not assert the specific code strings: the spec requires only non-empty values and `test-plan.md` §0 marks them unconfirmed.
- **Spec:** Name that is too short / too long; Missing, null, or blank name; Disallowed characters; Missing, null, or blank description; Over-long description; Grants cannot be supplied on create; Unknown property is rejected
- **Test:** `tests/e2e/roles.spec.ts` :: `role names are validated per field and nothing is stored`

### Journey: names and descriptions at their limits are stored exactly as submitted
- **GIVEN** a 3-character name, a 35-character name of letters, digits and hyphens, a mixed-case name with digits and hyphens, and a 255-character description
- **WHEN** the client creates the three roles
- **THEN** each is 201 and returns the name (and description) exactly as submitted, and a GET returns the same values.
- **Spec:** Boundary lengths are accepted; Hyphens and digits are accepted; Name is stored as submitted; Maximum length is accepted
- **Test:** `tests/e2e/roles.spec.ts` :: `names and descriptions at their limits are stored exactly as submitted`

### Journey: names are unique ignoring case, and a role may change the case of its own name
- **GIVEN** roles A and B (B's body and `ETag` recorded), and the seeded `Admin` and `Developer`
- **WHEN** the client creates A's name in upper case, creates `admin`, creates `DEVELOPER`, renames B to A's name in lower case, then changes only the case of A's own name with `If-Match: "1"`
- **THEN** the three creates and the rename are 409 `application/problem+json`; B reads unchanged (body and `ETag`); the list holds exactly one role for each of A's name, `admin` and `developer` ignoring case; the case-only change is 200 with the new case and `ETag: "2"`.
- **Spec:** Name differing only in case is rejected on create; Creating a role named Admin in any case is rejected; Renaming to another role's name is rejected; A role can change the case of its own name
- **Test:** `tests/e2e/roles.spec.ts` :: `names are unique ignoring case, and a role may change the case of its own name`

### Journey: concurrent creates of one name in different case produce one 201 and one 409
- **GIVEN** an unused name
- **WHEN** the client sends two creates at the same time, the name and its upper-case form
- **THEN** the statuses are exactly `[201, 409]`, the 409 is an `application/problem+json`, and one role has that name ignoring case. Probabilistic: it can miss a race, it cannot fail falsely.
- **Spec:** Concurrent creation of one name
- **Test:** `tests/e2e/roles.spec.ts` :: `concurrent creates of one name in different case produce one 201 and one 409`

### Journey: a stale If-Match cannot change or delete a role, and the current one is honoured
- **GIVEN** a role advanced to `ETag: "2"` by an update with `If-Match: "1"`
- **WHEN** the client updates, deletes, adds a grant, and removes a grant, each with `If-Match: "1"`; then adds, removes and deletes with `"2"`, `"3"`, `"4"`
- **THEN** the four stale requests are 412 `application/problem+json`, and the role reads with `ETag: "2"` and an unchanged body. The current-tag requests are 200 (`ETag: "3"`), 200 (`ETag: "4"`) and 204.
- **Spec:** Stale If-Match on update / delete / grant addition / grant removal; Matching If-Match
- **Test:** `tests/e2e/roles.spec.ts` :: `a stale If-Match cannot change or delete a role, and the current one is honoured`

### Journey: Admin cannot be renamed, deleted or stripped of a grant, but accepts a grant it holds
- **GIVEN** the seeded Admin (body and `ETag` recorded), an environment created after initialization on which Admin holds nothing, and the seeded Dev. Admin is not changed by this journey.
- **WHEN** the client deletes Admin; renames it to `Administrator` and to `ADMIN`; removes `Manage-Flag` on Dev; removes a grant on the new environment; deletes it with a non-matching `If-Match`; and adds `Manage-Flag` on Dev
- **THEN** delete is 409 with a `detail` matching `Admin cannot be deleted`; both renames 409 matching `name of Admin cannot be changed`; both removals 409 matching `Admin cannot lose grants` (held or not); the non-matching-tag delete is 412, not 409; the add is 200 with the unchanged body and `ETag`; Admin then reads exactly as before.
- **Spec:** Delete Admin; Rename Admin; Changing only the case of Admin's name is refused; Remove a grant from Admin; Remove a grant Admin does not hold; Add a grant to Admin is accepted; Stale If-Match on Admin. Not journeyed (it would mutate Admin and its `ETag` cannot be restored): Admin's description can change.
- **Test:** `tests/e2e/roles.spec.ts` :: `Admin cannot be renamed, deleted or stripped of a grant, but accepts a grant it holds`

### Journey: a role keeps its grants when an environment is renamed, and shows the new name
- **GIVEN** an environment, then a role created after it (so it holds the four default views there) at `ETag: "1"`
- **WHEN** the environment is renamed and the role is read
- **THEN** the rename is 200; the role has the same number of grants, the four views on the same environment id now show the new name, no grant shows the old name, and `ETag` is still `"1"` with an unchanged `updatedAt`.
- **Spec:** Renaming an environment keeps grants; A rename does not change the role's version. Not journeyed (mutates seeded Dev): the seeded Dev rename and "A new environment named Dev gets no seeded grants".
- **Test:** `tests/e2e/roles.spec.ts` :: `a role keeps its grants when an environment is renamed, and shows the new name`

### Journey: unknown, malformed and oversized role requests are 4xx problems and store nothing
- **GIVEN** an identifier that matches no role, and the role names as they stand
- **WHEN** the client reads, updates and deletes it; sends malformed JSON, a `text/plain` body, and `GET /api/v1/roles/not-a-uuid`; and posts a body of more than 256 KB (asserted in the test)
- **THEN** the first three are 404 problems with `instance` equal to the path; the next two are 400 problems; the path request is 400 with an `errors` entry `roleId` `INVALID_UUID`; the oversized body is a 4xx (never 5xx) `application/problem+json` whose `status` equals the response status. The exact oversize status is not fixed by the spec (`design.md`: unverified), so only the 4xx range is asserted. The role names afterwards equal those before.
- **Spec:** Unknown role; Unreadable request is rejected; Not-found error has no internals; Oversized request body is rejected
- **Test:** `tests/e2e/roles.spec.ts` :: `unknown, malformed and oversized role requests are 4xx problems and store nothing`

### Journey: the role API needs no credentials and does not restrict other APIs
- **GIVEN** a client that sends no `Authorization` header, a role holding no `Manage-Flag` anywhere, and an unused environment
- **WHEN** the client lists roles, creates a role, and deletes the unused environment
- **THEN** the list is 200, the create 201, the delete 204.
- **Spec:** Read without credentials; Write without credentials; Roles do not restrict other APIs
- **Test:** `tests/e2e/roles.spec.ts` :: `the role API needs no credentials and does not restrict other APIs`

### Environments (`tests/e2e/environments-grants.spec.ts`)

### Journey (fresh): deleting the seeded Test environment is refused, names Standard Release, and keeps every seeded grant
- **GIVEN** a freshly migrated deployment in which Standard Release uses Test, and every role as listed
- **WHEN** the client deletes Test
- **THEN** 409 `application/problem+json` whose `detail` contains `Standard Release`; Test is GET 200; the role list is deep-equal to the list before; Tester has 18 grants including `Edit-Flag@Test`.
- **Spec:** Deleting a seeded environment used by Standard Release is refused and keeps grants
- **Test:** `tests/e2e/environments-grants.spec.ts` :: `fresh system` › `deleting the seeded Test environment is refused, names Standard Release, and keeps every seeded grant`

### Journey: deleting an environment removes the grants that refer to it and nothing else
- **GIVEN** two new roles created before the environment `Sandbox` (so neither holds anything on it), `View-Flag` and `Manage-Flag` granted to the first (`ETag: "3"`) and `Edit-Flag` to the second (`ETag: "2"`) on Sandbox; Sandbox is used by no workflow
- **WHEN** the client deletes Sandbox
- **THEN** 204 with an empty body and Sandbox is a 404 problem. Both roles still exist with the same name and description; their `grants` and `effectiveGrants` equal the earlier ones minus Sandbox (16 default views on the seeded environments remain); `ETag` and `updatedAt` equal the values before the delete. Every environment id in every role's `grants` and `effectiveGrants` is still in `GET /api/v1/environments`.
- **Spec (environments):** Delete removes the grants that refer to the environment; Delete keeps grants on other environments and the roles; Cascade does not change role versions. **Spec (roles):** No grant is left pointing at a missing environment. Deviation: the spec scenario names `Tester`; this journey uses roles it created, because the cascade would leave the seeded Tester at a different `ETag` than the seed.
- **Test:** `tests/e2e/environments-grants.spec.ts` :: `deleting an environment removes the grants that refer to it and nothing else`

### Journey: an environment used by a workflow is not deleted, and every grant on it is kept
- **GIVEN** environments dev and stage used by workflow `Release path`, and a role created after them and granted `Edit-Flag` on stage (`ETag: "2"`)
- **WHEN** the client deletes stage
- **THEN** 409 `application/problem+json` whose `detail` contains the workflow name; stage is GET 200; the role (body and `ETag`) equals what it was before, with its grants on stage.
- **Spec:** Delete of an environment in use by a workflow still keeps its grants
- **Test:** `tests/e2e/environments-grants.spec.ts` :: `an environment used by a workflow is not deleted, and every grant on it is kept`

### Journey: a stale If-Match cannot delete an environment with grants, and the current one removes them
- **GIVEN** a role, then an environment created after it and advanced to `ETag: "2"`, on which the role holds `Edit-Flag`
- **WHEN** the client deletes the environment with `If-Match: "1"`, then with `"2"`
- **THEN** the first is a 412 problem and the role is unchanged (grant kept); the second is 204, the environment is a 404, and the role keeps its `ETag` and `updatedAt` and loses only the grant on that environment.
- **Spec:** Delete with a stale If-Match keeps its grants
- **Test:** `tests/e2e/environments-grants.spec.ts` :: `a stale If-Match cannot delete an environment with grants, and the current one removes them`

### Retained and not journeyed

- **Retained, unchanged:** `environments.spec.ts` (delete 204/404 and the unknown-id 404 already journeyed) and `environments-in-use.spec.ts` are not edited; they are the regression check that the environment delete still returns 204, 404, 409 and 412. Their assertions hold under the roles seed (they use their own rows).
- **Not journeyed (evidence is in `test-plan.md`):** grant-add versus environment-delete races (CC01, CC02), retry exhaustion (O07), error-precedence scenarios (PR01 to PR05), body-property and validation details at contract level (B01, N03 to N06 are partly repeated above as journeys, not as unit assertions), and the seeded-role mutations listed above.
- **Existing specs touched:** `playwright.config.ts` only gains `environments-grants.spec.ts` and `roles.spec.ts` in `FRESH_SPECS`. No other capability's spec is edited.

## 2. Environment

- **Target:** read from `BASE_URL` through `playwright.config.ts` (default `http://localhost:8080`). No host, port or token appears in any spec.
- **Seed data:** the seeded roles are read and never changed. The suite reads the four seeded environments by name at run time and never copies an id. Everything else is created by the journeys:
  - Names carry the per-journey prefix `e2e-<8 random hex>-` (13 characters), which satisfies the role name rule (letters, digits, `-`). The one exception is the 3-character name `x` + 2 random hex characters in the limits journey.
  - **Teardown** runs after every journey, including failed ones. The `roles` fixture deletes every role the server accepted (a 404 means already removed; roles go first, which also removes their grants). The `ledger` fixture then deletes workspaces, workflows, environments. The only mutation of a shared row besides these is none: no seeded role, environment or workflow is changed, and refused requests (Admin, seeded Test) change nothing.
  - Grants the journeys add to their own roles disappear with the role. Grants on journey environments disappear with the environment.
- **Fresh-system journeys:** the three `fresh system` tests run only with `E2E_FRESH_DB=1`, on a freshly migrated database, in the `fresh` project (both new files are listed in `FRESH_SPECS`, so the `default` project excludes them, as it does `environments.spec.ts`). The remaining journeys in those files hold on any database that still has the seeded roles and environments, but they also run only in the `fresh` project.
- **Journeys assume no other client is writing** (one worker, one database), consistent with the existing suite. Grant assertions are limited to the four seeded environments or to the journey's own environment ids, so a leaked row from another run does not change them.
- **Secrets:** none. The Role API is unauthenticated (spec: "Unauthenticated access to the Role API"); the suite sends no `Authorization` header and holds no credential.

## 3. Exit Criteria

**Status: not met. The suite has not been run, and cannot be until the Role API is implemented (tasks 1 to 7 in `tasks.md`) and deployed with the `005-create-roles` migration applied.**

Commands, from `tests/e2e`, against a local API built from this repository on a freshly migrated PostgreSQL (the migration must have run, so the six roles are seeded):

```
BASE_URL=http://localhost:8080 E2E_FRESH_DB=1 npx playwright test --project=fresh
BASE_URL=http://localhost:8080 npx playwright test --project=default
```

This artifact is satisfied when:
- [ ] The `fresh` project passes on a freshly migrated database, including the three `fresh system` tests of these two files, with zero failures.
- [ ] The `default` project passes with zero failures (no role-api journey lives there; it confirms the existing journeys still pass with the roles seed and the new cascade).
- [ ] After both runs, `GET /api/v1/roles` lists exactly the six seeded roles with their seeded grants and `ETag: "1"`, the environments are exactly `Dev`, `Production`, `Stage`, `Test`, and no `e2e-` role, environment or workflow remains.
- [ ] Observed (not assumed) results are recorded here for the items left open by the design: the status the deployed API returns for a body over 256 KB; whether the concurrent-create journey stays at one 201 and one 409 over repeated runs; the exact `detail` strings of the three Admin refusals (the suite matches the spec's wording case-insensitively).

**Verified by reading (not by running):** routes and verbs against `design.md` (Endpoints table); header and body shapes, status codes and precedence against `specs/roles/spec.md` and `specs/environments/spec.md`; helper tables (`support/roles.ts`) against the seed matrix and the implication table in the spec.

**Known gaps and limits:**
- **Not run, not type-checked.** Any of the following could fail on the first run and must be checked then: the `request[method](path)` typing in the grant-refusal journey, `expect(value, message)` use (the archived plan verified Playwright's signature), and `Buffer.from` as an unparsable JSON body (copied from `environments.spec.ts`).
- **Unconfirmed strings:** field-error `code` values are not asserted (only non-blank), except `roleId` / `INVALID_UUID`, taken from `test-plan.md` H02 and the existing `environmentId` precedent. If `RoleController` binds the path differently, that one assertion changes.
- **Interpretation to confirm (design.md):** adding an already-implied grant moves the `ETag` (journey "implied grants …" asserts `"3"`). The spec scenario is silent on the tag; the design reads "changes the grants" as the explicit `grants` array. If that reading is rejected, the journey's `"3"` and `"4"` change.
- **Ordering:** whole-array order is asserted only on grants limited to the four seeded environments (all ASCII names), so the secondary sort on environment name is not exercised with mixed-case names.
- **Create-time grants:** a new role holds default views on every environment that exists then. Journeys that count 16 grants filter to the seeded environments; journeys about a journey environment create the role before or after it deliberately, as stated in each GIVEN.
- **Not covered at all here:** grant-versus-environment-delete collisions, retry exhaustion, the Admin database trigger, migration halt and rollback. These need held transactions or database access and stay in the integration tests.
