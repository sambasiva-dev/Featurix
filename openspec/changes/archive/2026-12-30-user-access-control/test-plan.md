# Test Plan

One test case per spec scenario, in dependency order. Source: the seven delta specs under `specs/`, `design.md`, `interview.md`. Nothing below exists yet; every class named is PLANNED unless marked EXISTING. No figure here is measured.

**Out of scope for this artifact:** Playwright e2e (`tests/e2e/`) and k6 performance (`tests/performance/`) have their own artifacts. The extra per-write lookup is not timed here.

## Conventions

**Layers** (standards.md `## Testing`):
- **U** unit: JUnit 5 + Mockito, JUnit assertions, no DB and no network. Pure rules (`AccessRules`, `UserRules`, effective grants) have NO collaborator, so they get no mocks; a mock there would be a smell, not coverage. Mocks only where a real seam exists: `UserRepository.findAccessRows` and `FeatureFlagRepository` behind `AccessAuthorizer` and the managers.
- **I** API integration: `@Tag("integration")`, Spring Boot Test on a random port, Testcontainers PostgreSQL, the shared `mock-oauth2-server`, signed JWTs from `TestTokens`. Real everything except the identity provider. Package `io.featurix`, flat, like `AuthorizationIT`.
- **P** persistence integration: Testcontainers PostgreSQL, real Liquibase via `LiquibaseTestSupport` (`migrateTo`, `rollback`, `dropAll`), plain JDBC, no Spring.

**IDs:** `UAC-<CAP>-nn` primary test (exactly one per spec scenario; CAP = USR users, AUT api-authentication, ROL roles, FLG feature-flags, ENV environments, WFL workflows, WSP workspaces). `UAC-U-nn` unit companion (a rule-level sub-case that names the scenario it pins; never free-standing). `UAC-D-nn` design-derived test with NO spec scenario (listed separately, with its source). Display names follow the repo habit: `@DisplayName("UAC-USR-03 register a user")`.

**Primary vs companion.** The primary test sits in the narrowest layer that can assert the scenario's THEN as written. Where the THEN is an HTTP outcome the primary is **I**, and a **U** companion pins the rule underneath. Where the THEN is a rule outcome (caller treated as that user, caller unregistered, effective grants) the primary is **U**.

**Fixtures (PLANNED helper `AccessFixtures`, beside `AbstractSecurityIT`):**
- `ADM` = `tokens.admin()` (roles claim holds `featurix-admin`). `NOUSER` = `tokens.noRoles()` whose identity claim matches no user. `BARE` = token of a registered user with no assignments. `as(Role@Env)` = token whose identity claim equals a user registered through the API by `ADM` and assigned that role on that environment. `CC` = client-credentials style token: no `roles`, identity claim only.
- `E` = `fourEnvironments()` (Dev, Test, Stage, Production). Seeded roles (grants read from changelog `005`: every role holds the four `View-*` on all four environments; Developer `Manage-Flag`@Dev; Tester `Edit-Flag`+`Approve-Propagation`@Test; Team-Lead the same on Test and Stage; Manager `Manage-Flag`, `Manage-Workspace`, `Approve-Propagation` everywhere; Admin the other four everywhere) come back through `SeedReset`/`SeededApi`, because `AbstractApiIT.clearAll()` truncates them. `valid(env)` = valid flag create body for workspace `W` and environment `env`.
- Harness identity claim is `oid` (new `featurix.security.identity-claim=oid` in `MockOAuth2Support.register`). `TestTokens` gains `withIdentity(claim, value)`.
- Contexts: default (`oid`, `roles`, `featurix-admin`) plus four small classes with their own `@SpringBootTest(properties=...)`, like `CustomRolesClaimIT`: `groups` roles claim; bootstrap `platform-owner`; identity `preferred_username`; identity `sub`.
- Teardown for every I test: `AbstractApiIT.clearAll()` (UPDATE: also delete `user_role_assignments` and `users`, before roles and environments).
- **Run against the filter.** `POST /api/v1/features` is decided by `FlagCreateGuardFilter` (design Q27), not the controller. The tests that reach it must run through the full chain (real filter, real codec, real DB), never with the filter bypassed: UAC-AUT-06, 20, 23, 34, 35, 42, 43, 45, 46, 47, 48, 49, 50, UAC-USR-24, UAC-FLG-27..34, plus UAC-D-13 and UAC-D-30. Where one of them sends a non-JSON, undecodable or oversize body, the non-administrator answer is 403 (design choice: administrators are never buffered, so their 400/413 is unchanged). No test may call `FeatureFlagController` directly for these scenarios.
- Errors on 401/403/404/409 are asserted with the existing `assertForbidden(reply, path)` / problem-type helpers: status, `application/problem+json`, `instance`, no `stackTrace`/`trace`.

## Test classes (planned, by module)

| Module | Class | Layer |
| :-- | :-- | :-- |
| core `io.featurix.core.access` | `AccessRulesTest` | U |
| core `io.featurix.core.user` | `UserRulesTest`, `UserEffectiveGrantsTest` | U |
| api `io.featurix.security` | `AccessAuthorizerTest`, `FlagUpdateAccessManagerTest`, `UserReadAccessManagerTest`, `AdministrationAccessManagerTest`, `SecurityPropertiesTest` (UPDATE), `SecurityFailureLoggingTest` (UPDATE) | U |
| api `io.featurix.security` | `FlagCreateGuardFilterTest`, `AccessFailClosedTest` | U |
| persistence `io.featurix.user` | `UserMigrationIT`, `UserAccessQueryIT` | P |
| persistence `io.featurix.featureflag` | `FeatureFlagEnvironmentMigrationIT` | P |
| api `io.featurix` | `UserRegistrationIT`, `UserReadIT`, `UserAssignmentIT`, `UserEffectiveGrantsIT`, `UserCascadeIT`, `UserAssignmentCollisionIT`, `UserAccessAuthorizationIT`, `AdministrationWriteAuthorizationIT`, `FlagWriteAuthorizationIT`, `AccessCheckOrderIT`, `AccessLoggingIT`, `BootstrapAccessIT`, `AssignmentFreshnessIT`, `EnvironmentFlagInUseIT`, `FeatureFlagEnvironmentIT`, `FeatureFlagEnvironmentPrecedenceIT`, `RouteCoverageIT`, `AccessFailClosedIT`, `CustomIdentityClaimIT` (+ `PreferredUsernameIdentityIT`, `SubIdentityIT`), `CustomBootstrapRoleIT`, extended `CustomRolesClaimIT`, extended `SecurityStartupIT` | I |

---

## 1. Rule-level unit companions (no spec scenario of their own; each pins the named scenarios)

Class `AccessRulesTest` (core, no mocks, real records). Arrange `AccessProfile` by hand; assert `AccessDecision`.

| ID | Pins | Arrange · Act → Assert |
| :-- | :-- | :-- |
| UAC-U-01 | AUT-08..09, AUT-67..69 | profile with `(ADMIN_ID, Dev)` and no grants → `isAdministrator` true; profile with role named `Admin` but other id → false; unregistered profile → false |
| UAC-U-02 | AUT-41..46 | `Manage-Flag`@Dev: `permits(EDIT_FLAG, Dev)` and `permits(MANAGE_FLAG, Dev)` true, `permits(MANAGE_FLAG, Test)` false; `Edit-Flag`@Test: `permits(MANAGE_FLAG, Test)` false; four `View-*` only: both false |
| UAC-U-03 | AUT-55..60, AUT-17 | `mayReadUsers`: admin true; `Manage-Workspace`@Dev true; role renamed (name differs, grant same) true; `Edit-Flag`@Test false; unregistered false → denial reason `USER_NOT_REGISTERED`; registered without it → `MISSING_GRANT`; administration write by non-admin → `NOT_AN_ADMINISTRATOR` |
| UAC-U-04 | USR-41..44 | `Responsibility.implies`: `Manage-Flag` ⇒ `Edit-Flag`,`View-Flag`; `Manage-Workspace` ⇒ `View-Workspace`; no transitive step; `Approve-Propagation` implies nothing |
| UAC-U-05 | AUT-62..66 | `Approve-Propagation` held on any environment: `isAdministrator` false, `permits` for every write responsibility false |

Class `UserRulesTest` (core, no mocks): identity `""`, `"   "`, `null` rejected; 255 chars accepted; 256 rejected; stored as submitted (padding kept, case kept). Pins USR-04, 05, 06.

Class `AccessAuthorizerTest` (api; Mockito mock of `UserRepository` and real `Jwt` objects built in the test; real `AccessRules`):

| ID | Pins | Arrange · Act → Assert |
| :-- | :-- | :-- |
| UAC-U-06 | AUT-08, 15, 16, 72 | bootstrap value `featurix-admin`: roles `["featurix-admin"]` allowed and `verifyNoInteractions(repository)`; `["Featurix-Admin"]`, `["ROLE_featurix-admin"]`, `["Admin"]`, `["featurix-admin2"]`, claim as the bare string, and no claim: not bootstrap, repository queried once |
| UAC-U-07 | AUT-32..35 | custom `roles-claim=groups`, bootstrap `platform-owner`: value in `groups` allowed; the same value in `roles` ignored; default value with a custom bootstrap ignored |
| UAC-U-08 | USR-20..22, 25 | identity claim `oid`/`preferred_username`/`sub`: `findAccessRows` called with exactly the named claim's value (`verify(repository).findAccessRows("u-400")`), never with another claim's value |
| UAC-U-09 | USR-24 | claim absent, numeric, array, blank string: `verifyNoInteractions(repository)`, decision `USER_NOT_REGISTERED` |
| UAC-U-10 | USR-23 | claim `U-400` while stub holds rows only for `u-400`: query argument is the unchanged `U-400` (no lower-casing in code; case sensitivity itself is pinned in PIT-UAC at the SQL level, UAC-D-04) |

`FlagUpdateAccessManagerTest` (Mockito mocks for `AccessAuthorizer` inputs and `FeatureFlagRepository`): bootstrap allow with no query; unregistered → deny; stored admin → allow and `verify(flagRepository, never())`; registered with no `Edit-Flag`-capable assignment → deny `MISSING_GRANT` and no flag lookup (pins AUT-41, 44, 45; design "Resolve a flag update"); flag lookup empty, path id not a UUID, or environment not held → `MISSING_GRANT` (pins AUT-47 and design D-10).

`UserReadAccessManagerTest` / `AdministrationAccessManagerTest`: bootstrap allow with zero repository calls; reason attributes set on the exchange for `ProblemAccessDeniedHandler` (pins AUT-36..40 reasons).

---

## 2. users (`specs/users/spec.md`)

### 2.1 Migration and persistence (design-derived, run first)
See section 9 (`UAC-D-01..09`); the HTTP tests below depend on migrations `006` and `007`.

### 2.2 Registration, read and delete (`UserRegistrationIT`, `UserReadIT`) — I, real DB, `ADM` unless stated; teardown `clearAll()`

| Requirement · Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| User response body · Body properties of a new user | UAC-USR-01 | I | `POST /users {identity}` then `GET /users/{id}` → both bodies' field names equal exactly `{id,identity,assignments,effectiveGrants,createdAt,updatedAt}`, both arrays `[]` |
| · Assignment and grant elements | UAC-USR-02 | I | assign Developer on Dev, GET → each `assignments` element keys `{role,environment}`, each `effectiveGrants` element keys `{responsibility,environment}`, every `role`/`environment` keys `{id,name}` |
| Register · Register a user | UAC-USR-03 | I | POST identity `3f2a9c1e-0000-4000-8000-000000000001` → 201, `Location` matches `/api/v1/users/{id}`, identity echoed, both arrays `[]`, `createdAt == updatedAt` |
| · Maximum identity length | UAC-USR-04 | I | 255-char identity → 201, identity equal |
| · Over-long identity | UAC-USR-05 | I | 256 chars → 400, `errors[].field == identity`, `SELECT count(*) FROM users` unchanged |
| · Missing, null, blank | UAC-USR-06 | I | parameterized `{}`, `null`, `""`, `"   "` → each 400 with `errors` for `identity`, count unchanged |
| · Assignments cannot be supplied | UAC-USR-07 | I | valid body plus `"assignments":[]` → 400, `errors` for `assignments`, no row |
| · Unknown property | UAC-USR-08 | I | plus `"color":"red"` → 400, `errors` for `color`, no row |
| Unique · Duplicate identity | UAC-USR-09 | I | register `u-100` twice → second 409 problem+json, one row |
| · Differs only in case | UAC-USR-10 | I | `u-abc` then `U-ABC` → 201, two rows |
| · Concurrent registration | UAC-USR-11 | I | two threads released by a `CountDownLatch` post `u-200`; repeat 20 rounds (delete between) → each round statuses sorted `[201,409]`, one row. Nondeterministic interleaving: asserts the invariant, not that the race occurred |
| List · by identity | UAC-USR-12 | I | register `b-user`,`A-user`,`c-user` → identities in order `A-user,b-user,c-user` |
| · Empty registry | UAC-USR-13 | I | no users → 200 `[]` |
| Retrieve · existing | UAC-USR-14 | I | GET → 200 with all six properties, timestamps ISO-8601 UTC |
| · Unknown user | UAC-USR-15 | I | random UUID → 404 problem+json |
| · Malformed id | UAC-USR-16 | I | `/users/not-a-uuid` → 400 problem+json |
| Delete · with assignments | UAC-USR-17 | I | assign Developer@Dev, DELETE → 204, empty body, GET 404, role and environment still GET 200 |
| · Re-register deleted identity | UAC-USR-18 | I | delete `u-300`, register again → 201, new `id`, `assignments == []` |
| · Delete unknown | UAC-USR-19 | I | → 404 problem+json |

### 2.3 Identity matching

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Matching identity value (`oid`) | UAC-USR-20 | U | `AccessAuthorizerTest`: claim `oid`; jwt `oid=u-400`,`sub=other`; stub rows `u-400`: Developer@Dev (`Manage-Flag`@Dev) → decision allowed for update on Dev; `verify(findAccessRows("u-400"))`, never `"other"`. Mocked: repository. Real: `AccessRules` |
| Different configured claim | UAC-USR-21 | U | same with `preferred_username=dev@example.com`, `oid=other` |
| `sub` claim | UAC-USR-22 | U | same with `sub=u-401` |
| Differently cased value | UAC-USR-23 | I | user `u-400` assigned Developer@Dev, flag in Dev; token identity `U-400` → `PUT /features/{id}` 403, flag `version` and body unchanged. Real DB proves the exact-match SQL |
| Token without identity claim | UAC-USR-24 | I | token with no `oid`: `GET /users`, `GET /features`, `POST /features valid(Dev)` → `403, 200, 403` |
| Another claim does not match | UAC-USR-25 | U | claim `oid`; jwt `sub=u-400` and no `oid` → `USER_NOT_REGISTERED`, `verifyNoInteractions(repository)` |

### 2.4 Assignments (`UserAssignmentIT`) — I, roles from `SeedReset`

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Assign a role on an environment | UAC-USR-26 | I | `PUT /users/{u}/assignments/{Developer}/environments/{Dev}` → 200, `assignments` has exactly one element `Developer`/`Dev`, `updatedAt > createdAt` |
| Several accumulate | UAC-USR-27 | I | Developer@Dev, Tester@Test, Tester@Dev → `assignments.size() == 3` |
| Unknown user | UAC-USR-28 | I | 404 problem+json |
| Unknown role | UAC-USR-29 | I | 404; GET user shows the same `assignments` |
| Unknown environment | UAC-USR-30 | I | 404; assignments unchanged |
| Malformed identifier | UAC-USR-31 | I | `/users/not-a-uuid/assignments/...` → 400 problem+json |
| Adding twice is idempotent | UAC-USR-32 | I | PUT twice → 200, 200; one element; `updatedAt` after second equals after first |
| Remove an assignment | UAC-USR-33 | I | holds Developer@Dev and Tester@Test; DELETE Developer@Dev → 200, exactly `Tester`@`Test` |
| Remove one not held | UAC-USR-34 | I | DELETE twice → 200, 200; `assignments` and `updatedAt` equal before and after |
| Remove from unknown user | UAC-USR-35 | I | 404 problem+json |
| Remove with unknown role | UAC-USR-36 | I | user holds Developer@Dev → 404; assignments and `updatedAt` unchanged |
| Remove with unknown environment | UAC-USR-37 | I | same → 404, unchanged |
| Last stored administrator can be removed | UAC-USR-38 | I | only `Admin`@Dev assignment removed → 200; then `withRoles("featurix-admin")` `POST /roles` → 201 |
| Assignments are listed | UAC-USR-39 | I | holds Tester@Test and Developer@Dev → 200, order `Developer`/`Dev`, then `Tester`/`Test` |
| List: unknown user | UAC-USR-40 | I | 404 problem+json |

### 2.5 Effective rights

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| A role contributes only the assigned environment | UAC-USR-41 | U | `UserEffectiveGrantsTest` (core, no mocks): role fixture mirroring seeded Developer (four `View-*` on 4 envs, `Manage-Flag`@Dev), assignment Dev → set equals exactly `{Edit-Flag, Manage-Flag, View-Environment, View-Flag, View-Workflow, View-Workspace}`@Dev; none on Test/Stage/Production. SQL join side: UAC-D-10 |
| A role that grants more elsewhere adds nothing | UAC-USR-42 | U | Manager fixture (`Manage-Flag` on 4 envs), assignment Dev → `Manage-Flag`@Dev present; absent on others |
| Different environments combine | UAC-USR-43 | U | Developer@Dev + Tester@Test → `Manage-Flag`@Dev and `Edit-Flag`@Test present, `Manage-Flag`@Test absent |
| Overlapping assignments do not duplicate | UAC-USR-44 | U | Developer@Dev + Tester@Dev → `View-Flag`@Dev count == 1 |
| A change to a role's grants shows in holders | UAC-USR-45 | I | Tester@Test; `DELETE /roles/{Tester}/grants/Edit-Flag/environments/{Test}` as `ADM`; GET user → no `Edit-Flag`@Test |

### 2.6 Cleanup and collisions (`UserCascadeIT`, `UserAssignmentCollisionIT`) — I, real DB

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Deleting a role removes its assignments | UAC-USR-46 | I | Tester@Test, Developer@Dev; `DELETE /roles/{Tester}` → 204; GET user → exactly Developer@Dev |
| Deleting an environment removes its assignments | UAC-USR-47 | I | Developer on a new environment with no workflow; DELETE it → 204; `assignments` and `effectiveGrants` contain nothing with that environment id |
| Assignment collides with role deletion | UAC-USR-48 | I | custom role; deterministic variant: open a JDBC transaction `SELECT … FROM roles … FOR KEY SHARE`, fire the DELETE (blocks), fire the PUT, commit → delete 204, add ∈ {200,404}, `SELECT count(*) FROM user_role_assignments WHERE role_id=?` == 0. Racing variant: latch release, 20 rounds, same assertions. Mocked: nothing |
| Renaming shows the new name | UAC-USR-49 | I | Developer@Dev; `PUT /environments/{Dev}` rename `Development` → GET user: same `environment.id`, `name` `Development`, assignment count unchanged |
| Collision ends with deletion succeeding | UAC-USR-50 | I | 20-round racing loop (as UAC-USR-48): every delete 204, every add 200 or 404, no status ≥ 500. Not independent of UAC-USR-48; see Notes |

### 2.7 Authorization and errors (`UserAccessAuthorizationIT`)

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Unregistered token cannot read | UAC-USR-51 | I | `NOUSER` `GET /users` → 403 problem+json, body has no `identity` text |
| Manager reads the list | UAC-USR-52 | I | `as(Manager@Dev)` → 200 |
| Administrator registers | UAC-USR-53 | I | `ADM` POST → 201 |
| Non-administrator write forbidden | UAC-USR-54 | I | `as(Developer@Dev)`: POST, PUT assignment, DELETE user → three 403 problem+json; user count and assignments unchanged |
| No token | UAC-USR-55 | I | `GET /users` → 401 problem+json |
| Unreadable request | UAC-USR-56 | I | malformed JSON, then `text/plain` → 400 problem+json, `status==400`, no `stackTrace` |
| Not-found has no internals | UAC-USR-57 | I | unknown id → `status 404`, `instance == /api/v1/users/{id}`, no `stackTrace`/`trace`, `detail` matches no `\w+Exception` |

---

## 3. api-authentication (`specs/api-authentication/spec.md`) — all I unless marked; `W` workspace, Dev/Test from `E`

### 3.1 Reads open, writes need a grant (`AdministrationWriteAuthorizationIT`)

| Requirement · Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Any valid token may read · Token without roles reads and writes others | UAC-AUT-01 | I | `NOUSER` `POST /environments` valid, then `GET /features` → 403, 200; environment count unchanged |
| · deletes an unused environment | UAC-AUT-02 | I | `NOUSER` DELETE → 403; GET env → 200 |
| · Workspace writes still valid-token | UAC-AUT-03 | I | `NOUSER` `POST /workspaces` valid → 201 |
| · reads everything | UAC-AUT-04 | I | `NOUSER`: GET features, roles, workflows, workspaces, environments → five 200; `GET /users` → 403 |
| · reads flags of any workspace | UAC-AUT-05 | I | flag owned by `W` (not Global); `NOUSER` GET `/features/{id}` → 200 with that id |
| · Unregistered cannot write a flag | UAC-AUT-06 | I | `NOUSER` POST valid(Dev) → 403; flag count 0 |
| · Stored roles do not affect access | UAC-AUT-07 | I | seeded `Admin` exists, `NOUSER` `POST /roles` → 403 |
| Administration writes · Admin creates a role | UAC-AUT-08 | I | `ADM` POST /roles → 201 |
| · Stored administrator creates a role | UAC-AUT-09 | I | `as(Admin@Dev)` → 201 |
| · Non-admin role write | UAC-AUT-10 | I | token `roles:["reader"]`, no user → 403, role count unchanged |
| · Registered without Admin | UAC-AUT-11 | I | `as(Developer@Dev)` → 403, no role stored |
| · Non-admin grant change | UAC-AUT-12 | I | `reader()` PUT and DELETE on a grant path → 403 each; grants identical before/after |
| · Non-admin role update and delete | UAC-AUT-13 | I | PUT, DELETE `/roles/{id}` → 403 each; role body and `ETag` unchanged |
| · Non-admin reads roles/responsibilities | UAC-AUT-14 | I | GET both → 200, 200 |
| · Token role named Admin | UAC-AUT-15 | I | `withRoles("Admin")` → 403. Companion UAC-U-06 |
| · Role name exact | UAC-AUT-16 | I | `ROLE_featurix-admin` and `Featurix-Admin` → 403 each. Companion UAC-U-06 |
| Client credentials · app role writes roles | UAC-AUT-17 | I | `CC` with `roles:["featurix-admin"]` → 201 |
| · without app role limited | UAC-AUT-18 | I | `CC` no roles: GET features, GET roles, POST roles → 200, 200, 403 |
| · cannot read users | UAC-AUT-19 | I | `CC` `GET /users` → 403 problem+json |
| · matched to a user writes | UAC-AUT-20 | I | user `svc-1`@Developer@Dev; `CC` `oid=svc-1` POST valid(Dev) → 201 |
| 403 shape · 403 response shape | UAC-AUT-21 | I | `reader()` `DELETE /roles/{id}` → 403, `application/problem+json`, `status 403`, `instance` equals path, no `stackTrace`/`trace` |
| · no bearer challenge | UAC-AUT-22 | I | 403 and `headers().get("WWW-Authenticate") == null` |
| · flag write same shape | UAC-AUT-23 | I | `BARE` POST valid(Dev) → 403, problem+json, `instance=/api/v1/features`, no trace properties |

### 3.2 Fixed check order (`AccessCheckOrderIT`)

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Missing token beats validation and 404 | UAC-AUT-24 | I | no header: `POST /roles {}`, `GET /environments/{unknown}` → 401, 401 |
| Missing admin beats validation and 404 | UAC-AUT-25 | I | `reader()`: `POST /roles {}`, `DELETE /roles/{unknown}` → 403, 403 |
| Forbidden flag write beats validation | UAC-AUT-26 | I | `NOUSER` `POST /features {}` → 403 |
| Forbidden env/workflow write beats validation and 404 | UAC-AUT-27 | I | `NOUSER`: `POST /environments {}`, `DELETE /environments/{unknown}`, `PUT /workflows/{unknown}` → 403 ×3 |
| Forbidden user read beats not-found | UAC-AUT-28 | I | `as(Tester@Test)` `GET /users/{unknown}` → 403; `ADM` same → 404 |
| Admin reaches validation and 404 | UAC-AUT-29 | I | `ADM`: `POST /roles {}`, `DELETE /roles/{unknown}` → 400, 404 |

### 3.3 Configurable claims (own contexts, `CustomRolesClaimIT` pattern)

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Custom roles claim honored | UAC-AUT-30 | I | context `roles-claim=groups`; `withRolesClaim("groups","featurix-admin")` `POST /roles` → 201 (EXISTING I-45, keep) |
| Default roles claim ignored | UAC-AUT-31 | I | same context; `admin()` (value in `roles`) → 403 (EXISTING I-46, UPDATE: no user matches) |
| Custom bootstrap value honored | UAC-AUT-32 | I | context `bootstrap-role=platform-owner`; `roles:["platform-owner"]` → 201 |
| Default bootstrap value ignored | UAC-AUT-33 | I | same context; `roles:["featurix-admin"]`, no user → 403 |
| Custom identity claim name | UAC-AUT-34 | I | context `identity-claim=preferred_username`; user `dev@example.com`@Developer@Dev; POST valid(Dev) → 201 |
| Different identity claim name | UAC-AUT-35 | I | context `identity-claim=sub`; user `u-500` → 201 |

### 3.4 Logging (`AccessLoggingIT`, Logback `ListAppender` as in `SecurityFailureLoggingTest`)

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Expiry logged | UAC-AUT-36 | I | EXISTING (locate in the auth/log tests; not re-verified here); `expired(120)` → WARN-or-higher line contains `expired` |
| Token never in logs | UAC-AUT-37 | I | EXISTING; `Bearer abc.def.ghi` → no event text contains `abc.def.ghi` |
| Forbidden role write | UAC-AUT-38 | I | `reader()` POST /roles → one WARN contains `not an administrator`, request id, method, path; no token text |
| Forbidden flag write | UAC-AUT-39 | I | `NOUSER` POST /features → WARN contains `user not registered`; no token text and no identity value |
| Missing grant | UAC-AUT-40 | I | `as(Tester@Test)` POST valid(Test) → WARN contains `missing grant`; no token text |

### 3.5 Flag writes need a stored grant (`FlagWriteAuthorizationIT`)

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Edit-Flag allows update on its environment | UAC-AUT-41 | I | flag in Test; `as(Tester@Test)` valid PUT with `If-Match` → 200. Companions UAC-U-02, FlagUpdateAccessManagerTest |
| Edit-Flag does not allow create | UAC-AUT-42 | I | `as(Tester@Test)` POST valid(Test) → 403, flag count unchanged |
| Manage-Flag allows create and update | UAC-AUT-43 | I | `as(Developer@Dev)` POST valid(Dev) → 201, then PUT → 200 |
| Other environment does not count for update | UAC-AUT-44 | I | flag in Test; `as(Developer@Dev)` PUT → 403; flag `version`/body unchanged. Asserts `FlagUpdateAccessManagerTest` order |
| ... for create | UAC-AUT-45 | I | `as(Developer@Dev)` POST valid(Test) → 403, none stored |
| Views alone do not allow writes | UAC-AUT-46 | I | `as(Developer@Test)` POST valid(Test) → 403 |
| Existence not revealed | UAC-AUT-47 | I | `as(Developer@Dev)`: `PUT /features/{unknown}`, POST with unknown `environmentId` → 403, 403; `ADM` same requests → 404, 400 |
| Missing or malformed environment is 403 | UAC-AUT-48 | I | `as(Developer@Dev)`: body without `environmentId`, `environmentId:"not-a-uuid"` → 403, 403; `ADM` → 400 with `errors[].field == environmentId` |
| Registered user without assignments is view-only | UAC-AUT-49 | I | `BARE`: GET features, POST valid → 200, 403 |
| Revoking an assignment stops writes | UAC-AUT-50 | I | Developer@Dev removed by `ADM`; same token POST valid(Dev) → 403, none stored |

### 3.6 Environment, user-read and workflow rules (`AdministrationWriteAuthorizationIT`, `UserAccessAuthorizationIT`)

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Administrator creates an environment | UAC-AUT-51 | I | `as(Admin@Dev)` POST → 201 |
| Bootstrap deletes unused environment | UAC-AUT-52 | I | `ADM` DELETE → 204 |
| Manage-Flag does not allow environment writes | UAC-AUT-53 | I | `as(Developer@Dev)` PUT → 403; env body unchanged |
| Registered without assignments cannot write environments | UAC-AUT-54 | I | `BARE`: GET, POST → 200, 403 |
| Bootstrap lists users | UAC-AUT-55 | I | `ADM` → 200 |
| Stored administrator reads one user | UAC-AUT-56 | I | `as(Admin@Dev)` GET `/users/{id}` → 200 |
| Manage-Workspace allows reading users | UAC-AUT-57 | I | `as(Manager@Dev)`: list, one, assignments → 200 ×3. Companion UAC-U-03 |
| Renamed role still reads | UAC-AUT-58 | I | rename Manager → `Workspace-Lead` via `PUT /roles`; user assigned it on Dev lists users → 200 |
| Other roles cannot read users | UAC-AUT-59 | I | `as(Tester@Test)` → 403 problem+json |
| Unregistered and unassigned cannot read | UAC-AUT-60 | I | `NOUSER`, `BARE` → 403, 403 |
| Reading users without a token | UAC-AUT-61 | I | → 401 problem+json |
| Administrator writes a workflow | UAC-AUT-62 | I | `ADM` DELETE unused workflow → 204 |
| Stored administrator creates a workflow | UAC-AUT-63 | I | `as(Admin@Dev)` POST → 201 |
| Approve-Propagation plays no part | UAC-AUT-64 | I | `as(Tester@Test)`, `as(Team-Lead@Stage)` POST /workflows → 403, 403; workflow count unchanged. Companion UAC-U-05 |
| A role without admin rights cannot write workflows | UAC-AUT-65 | I | `as(Developer@Dev)` POST → 403, none stored |
| Unregistered cannot write workflows | UAC-AUT-66 | I | `NOUSER` GET, DELETE → 200, 403; workflow still GET 200 |

### 3.7 Bootstrap, view-only, startup, freshness

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Bootstrap writes a flag before any user exists | UAC-AUT-67 | I | empty `users`; `ADM` POST valid(Dev) → 201 (`BootstrapAccessIT`) |
| Not limited by matching user's assignments | UAC-AUT-68 | I | `ADM` token with identity of `BARE` user → 201 |
| Still works after a stored admin exists | UAC-AUT-69 | I | user `Admin`@Dev exists; `ADM` DELETE user → 204 |
| Unregistered reads and cannot write | UAC-AUT-70 | I | `NOUSER`: GET workspaces, POST users → 200, 403 |
| Role lacking View grants still reads | UAC-AUT-71 | I | `ADM` removes the four `View-*` grants of Developer on Dev; `as(Developer@Dev)` GET features → 200 |
| Missing identity claim stops startup | UAC-AUT-72 | U | `SecurityPropertiesTest`: bind all other settings, no `identity-claim` → validation fails, message contains `identity-claim`. Companion I: add `identity-claim` to `SecurityStartupIT` parameter list → context fails, port never bound |
| No default identity claim assumed | UAC-AUT-73 | U | same binder; also `AccessAuthorizer` with blank claim and a jwt having `sub` and `oid` → `verifyNoInteractions(repository)` |
| Configured identity claim starts the API | UAC-AUT-74 | I | `SecurityStartupIT` with `identity-claim=oid` and the other three settings → `GET /actuator/health` 200, `status == UP` |
| New assignment allows the next write | UAC-AUT-75 | I | `ADM` PUT assignment; token's first POST valid(Dev), sent after the PUT response → 201 (`AssignmentFreshnessIT`) |
| Deleted user refused on the next write | UAC-AUT-76 | I | `ADM` DELETE user; token's POST valid(Dev) → 403 |

---

## 4. roles (`specs/roles/spec.md`) — `AdministrationWriteAuthorizationIT`

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Read with a valid token | UAC-ROL-01 | I | `NOUSER` GET /roles → 200 |
| Admin write | UAC-ROL-02 | I | `ADM` POST → 201 |
| Stored administrator write | UAC-ROL-03 | I | `as(Admin@Dev)` POST → 201 |
| Non-admin write | UAC-ROL-04 | I | `NOUSER` POST → 403 problem+json, none created |
| Read without a token | UAC-ROL-05 | I | 401 problem+json |
| Write without a token | UAC-ROL-06 | I | 401, none created |
| Roles do not restrict other APIs | UAC-ROL-07 | I | `as(Developer@Dev)`: GET features, POST /workspaces, DELETE /environments/{Dev} → 200, 201, 403 |
| Deleting an environment without a token | UAC-ROL-08 | I | 401; environment GET 200 |

## 5. feature-flags (`specs/feature-flags/spec.md`)

Shared: `FeatureFlag*IT` with `AbstractFeatureFlagIT.flagBody(...)` UPDATED to take `environmentId` (see Existing tests). Default client is `ADM` unless stated.

### 5.1 Create, body, rename (`FeatureFlagEnvironmentIT`)

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Create a feature flag | UAC-FLG-01 | I | POST name `payments-api`, `environmentId` Dev → 201, `ETag "1"`, `Location`, `name PAYMENTS-API`, `environment == {id:Dev,name:"Dev"}`, `sharedWorkspaces []`, `status false`, `createdAt == updatedAt` |
| Create without workspace rejected | UAC-FLG-02 | I | no `workspaceId` → 400 `errors[].field workspaceId`, none stored |
| Body properties | UAC-FLG-03 | I | create then GET → both key sets equal the eleven listed, `environment` keys `{id,name}`, no `version` |
| Renamed environment shows its new name | UAC-FLG-04 | I | rename Dev → `Development`; GET flag → same `environment.id`, `name Development` |

### 5.2 Uniqueness and sharing (`FeatureFlagUniquenessIT`, `FeatureFlagSharingIT`, `FeatureFlagConcurrencyIT`, all UPDATE)

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Same name, same workspace rejected | UAC-FLG-05 | I | `PAYMENTS-API` Payments/Dev; create `payments-api` Payments/Dev → 409, one row |
| Same name, other workspace accepted | UAC-FLG-06 | I | Search/Dev → 201 `PAYMENTS-API` |
| Share clashing with target name | UAC-FLG-07 | I | Search owns `PAYMENTS-API`/Dev; share Payments flag with Search → 409, `sharedWorkspaces` and `ETag` unchanged |
| Concurrent creation, one workspace | UAC-FLG-08 | I | `canary-flag` and `CANARY-FLAG`, Payments/Dev, latch, 20 rounds → `[201,409]`, one row per round |
| Same name, two environments accepted | UAC-FLG-09 | I | Dev flag exists; create Payments/Test → 201, `environment.name Test`, Dev flag body equal |
| Same name twice in one environment | UAC-FLG-10 | I | `Payments-Api` over `PAYMENTS-API` in Test → 409, one row |
| Concurrent creation, one environment | UAC-FLG-11 | I | two `canary-flag` Payments/Test → `[201,409]`, one row. Real constraint `ux_feature_flags_workspace_env_name` |
| Create refused, workspace owns the name | UAC-FLG-12 | I | 409; one `PAYMENTS-API` in Payments/Dev |
| Create refused, name shared in | UAC-FLG-13 | I | Payments shares to Search; Search creates `payments-api`/Dev → 409; Search sees one |
| Update changing owner refused | UAC-FLG-14 | I | `CORE-SWITCH` setup; update Billing flag to owner Search, env Dev → 409; owner and `ETag "1"` kept |
| Update changing name refused (kept share holds name) | UAC-FLG-15 | I | `ORDERS` renamed `payments-api` with kept share to Billing → 409; name and `ETag "1"` kept |
| Share refused, target owns name | UAC-FLG-16 | I | 409; `sharedWorkspaces` and `ETag` kept |
| Share refused, target already shared the name | UAC-FLG-17 | I | 409; unchanged |
| Duplicate re-share in one request | UAC-FLG-18 | I | `sharedWorkspaces` holds Search twice → 400, `errors[]` `field sharedWorkspaces[1]`, `code DUPLICATE`; flag unchanged |
| Kept share unchanged is not a repeat | UAC-FLG-19 | I | PUT same fields and environment → 200, `ETag "2"` |
| Same name, different workspace accepted | UAC-FLG-20 | I | Billing creates `payments-api`/Dev → 201 |
| Same name, different environment accepted | UAC-FLG-21 | I | Search creates it in Test → 201; Search's visible list contains both |
| Share into workspace holding the name elsewhere | UAC-FLG-22 | I | Search owns `RATE-LIMIT`/Test; share Payments' Dev flag → 200, `sharedWorkspaces` holds Search |

### 5.3 Error precedence (`FeatureFlagEnvironmentPrecedenceIT`)

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Invalid body before unknown workspace | UAC-FLG-23 | I | 2-char `name`, unknown `workspaceId` → 400, `errors` has `name` |
| Unknown owner before sharing rule | UAC-FLG-24 | I | unknown `workspaceId`, `sharedWorkspaces=[Global]` → 400, `errors` has `workspaceId` |
| Sharing rule before name clash | UAC-FLG-25 | I | owner in own `sharedWorkspaces` and same name in same env → 400 `sharedWorkspaces[0]` |
| Name clash last | UAC-FLG-26 | I | valid body, same name/env → 409 problem+json |

### 5.4 Authorization (`FlagWriteAuthorizationIT`)

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Read with valid token | UAC-FLG-27 | I | `NOUSER` GET → 200 |
| Write, no stored grant | UAC-FLG-28 | I | `NOUSER` POST valid → 403 problem+json, none created |
| Write with a valid token succeeds | UAC-FLG-29 | I | token with no `roles`, user Developer@Dev, POST valid(Dev) → 201 |
| Update with Edit-Flag, create forbidden | UAC-FLG-30 | I | `as(Tester@Test)` PUT flag in Test, then POST valid(Test) → 200, 403 |
| Bootstrap writes | UAC-FLG-31 | I | `ADM` POST valid → 201 |
| Read without a token | UAC-FLG-32 | I | 401 problem+json |
| Write without a token | UAC-FLG-33 | I | 401, none created |
| Bad signature | UAC-FLG-34 | I | `TestTokens.tampered(valid())` GET → 401 |

### 5.5 Environment rules (`FeatureFlagEnvironmentIT`), admin token

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Create without environment | UAC-FLG-35 | I | absent and `null` → 400 each, `errors[].field environmentId`, `count(*)` unchanged |
| Malformed environment | UAC-FLG-36 | I | `not-a-uuid` → 400, `errors` has `environmentId` |
| Unknown environment | UAC-FLG-37 | I | random UUID → 400, `field environmentId`, `code UNKNOWN_ENVIRONMENT`, none stored |
| `environment` object not accepted | UAC-FLG-38 | I | extra `environment:{}` → 400, `errors` has `environment` |
| Update without environment | UAC-FLG-39 | I | PUT lacking `environmentId` → 400 `environmentId`; flag fields and `ETag` equal before |
| Changing environment on update | UAC-FLG-40 | I | Dev flag `ETag "1"`; PUT Test → 400 `ENVIRONMENT_IMMUTABLE`; GET shows Dev, `ETag "1"` |
| Different unknown environment on update | UAC-FLG-41 | I | random UUID → 400 `ENVIRONMENT_IMMUTABLE`, not `UNKNOWN_ENVIRONMENT` |
| Repeating the same environment | UAC-FLG-42 | I | PUT Dev → 200, `environment` Dev, `ETag "2"` |
| Malformed environment reported with invalid body | UAC-FLG-43 | I | 2-char name and unknown env → 400, `errors` has `name` |
| Unknown owner before unknown environment | UAC-FLG-44 | I | unknown workspace and environment → 400, `code UNKNOWN_WORKSPACE` |

### 5.6 Placement of existing flags

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Existing flag shows Dev after upgrade | UAC-FLG-45 | P | `FeatureFlagEnvironmentMigrationIT`: `migrateTo` through changeset 016, insert flag (with `version=3`, known `created_at`/`updated_at`), `migrate()` → row `environment_id == 01a2afa5-ac00-7000-9573-f3341b7b3b4e`; `version`, timestamps, name, value unchanged. The HTTP `ETag` is derived from `version`, so asserting `version` stands in for it |

## 6. environments (`specs/environments/spec.md`)

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Read with valid token | UAC-ENV-01 | I | `NOUSER` GET → 200 |
| Write with valid token succeeds | UAC-ENV-02 | I | no `roles` claim, user Admin@Dev, POST → 201 |
| Write, no stored grant | UAC-ENV-03 | I | `NOUSER` POST → 403 problem+json, none created |
| Read without a token | UAC-ENV-04 | I | 401 |
| Write without a token | UAC-ENV-05 | I | 401, none created |
| Expired token | UAC-ENV-06 | I | `expired(120)` GET → 401 |
| Delete refused, used by flags | UAC-ENV-07 | I | `EnvironmentFlagInUseIT`: `Sandbox` holds Payments and Search `PAYMENTS-API`; DELETE → 409, `detail` contains `PAYMENTS-API (Payments team)` and `PAYMENTS-API (Search team)`; env and both flags GET 200 |
| Refusal keeps grants and assignments | UAC-ENV-08 | I | `Tester` grant `View-Flag`@Sandbox, user assigned; DELETE → 409; `SELECT count(*)` on `role_grants` and `user_role_assignments` for that environment unchanged |
| Stale If-Match | UAC-ENV-09 | I | env `ETag "2"`, `If-Match "1"` → 412, still exists |
| No flags, deletable | UAC-ENV-10 | I | DELETE → 204 |

## 7. workflows (`specs/workflows/spec.md`)

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Read with valid token | UAC-WFL-01 | I | `NOUSER` GET → 200 |
| Write with valid token succeeds | UAC-WFL-02 | I | user Admin@Dev, no `roles` → POST → 201 |
| Write, no stored grant | UAC-WFL-03 | I | `NOUSER` → 403, none created |
| Approve-Propagation does not allow | UAC-WFL-04 | I | `as(Tester@Test)` POST → 403 problem+json, none created |
| Read without a token | UAC-WFL-05 | I | 401 |
| Write without a token | UAC-WFL-06 | I | 401, none created |
| Wrong audience | UAC-WFL-07 | I | `wrongAudience()` GET → 401 |

## 8. workspaces (`specs/workspaces/spec.md`) — `WorkspaceFeatureFlagDeleteIT` UPDATED, `WorkspaceDeleteFeatureFlagTest` UPDATED

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Malformed If-Match on unknown workspace | UAC-WSP-01 | I | `If-Match: abc` → 412 |
| Delete an existing workspace | UAC-WSP-02 | I | no flags; DELETE → 204, GET 404, `Standard Release` GET 200 |
| Unknown workspace | UAC-WSP-03 | I | 404 problem+json |
| Unknown before stale | UAC-WSP-04 | I | `If-Match "1"` on unknown → 404 |
| Owns a feature flag | UAC-WSP-05 | I | `PAY-API`/Dev; DELETE → 409, `detail` contains `PAY-API (Dev)`; both unchanged |
| Shared flag | UAC-WSP-06 | I | `SHARED-TOGGLE`/Test shared into Search → 409, contains `SHARED-TOGGLE (Test)`; Search exists |
| Name held in two environments | UAC-WSP-07 | I | `PAY-API` in Dev and Test → `detail` contains both qualified names |
| Environment's current name | UAC-WSP-08 | I | rename Dev → `Development` → `detail` contains `PAY-API (Development)`, not `PAY-API (Dev)` |
| Stale tag before in-use | UAC-WSP-09 | I | `ETag "2"`, `If-Match "1"` → 412, exists |
| Global before in-use | UAC-WSP-10 | I | Global owns `CORE-TOGGLE`; DELETE → 409 `detail` states Global cannot be deleted |
| Retries exhausted | UAC-WSP-11 | U | `WorkspaceDeleteFeatureFlagTest` (Mockito): repository delete refuses 11 times (initial + 10), names query returns `[]` each time → `verify(times(11))`, result is 409 with `title "Concurrent update conflict"`, `detail` names no flag. HTTP form is not reachable without a seam; see Notes |

---

## 9. Design-derived tests (no spec scenario; source in column)

| ID | L | Source | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| UAC-D-01 | P | design Data model | `UserMigrationIT`: fresh `migrate()`; `users` and `user_role_assignments` exist with the listed columns; insert `identity ''`/`'   '`/256 chars rejected by `ck_users_identity` (SQLState 23514); duplicate identity 23505; same identity different case accepted |
| UAC-D-02 | P | design Data model | assignment PK is all three columns (duplicate triple 23505); FKs refuse an unknown user, role or environment (23503) |
| UAC-D-03 | P | design Data model | deleting a user, a role, an environment each removes its assignment rows (CASCADE) and no other table's rows |
| UAC-D-04 | P | design Per-request lookup | `UserAccessQueryIT`: `findAccessRows('u-400')` finds rows, `'U-400'` finds none (exact, case-sensitive) |
| UAC-D-05 | P | design Migration plan | migration 017 with flags present and `Dev` absent: `migrate()` throws, message names `Dev` and "nothing was changed"; afterwards no `environment_id` column, old key `ux_feature_flags_workspace_name` present, flag rows unchanged |
| UAC-D-06 | P | Q19 | same with zero flags and no `Dev` → succeeds (empty install not blocked) |
| UAC-D-07 | P | design Migration plan | after 017: old key gone; `(ws, env, name)` unique `ux_feature_flags_workspace_env_name`; same name in two environments accepted, repeated triple 23505; `fk_feature_flags_environment` refuses deleting a used environment (23503); `environment_id` NOT NULL |
| UAC-D-08 | P | design Rollback | `rollback` 017: with no cross-environment duplicates → old key restored, column dropped; with the same name in two environments of one workspace → rollback throws and the schema (new key, column) is unchanged |
| UAC-D-09 | P | design Rollback | rollback 016 then 015 drops both tables |
| UAC-D-10 | P | USR-41/42 join side | `UserAccessQueryIT`: Developer on Dev only returns grant rows with `environment_id == Dev`; the role's grants on Test never appear; assigned role with no grant on the environment returns a row with null `responsibility` |
| UAC-D-11 | I | design Risks | `RouteCoverageIT`: enumerate every POST/PUT/DELETE/PATCH mapping from `RequestMappingHandlerMapping`; each is in the table {admin-only, flag-update, flag-create (filter), workspace (open)}, else the test fails with the route; for each admin-only and flag route: no token → 401, `NOUSER` → 403 |
| UAC-D-12 | U | design `FlagCreateGuardFilter` (Q27) | `FlagCreateGuardFilterTest` (`io.featurix.security`; Mockito mock of `AccessAuthorizer` and a stub `WebFilterChain` that records the exchange; real `MockServerWebExchange`, real `AccessRules`, real `JsonMapper`). Non-administrator: `Content-Type` not `application/json`, undecodable body (malformed JSON, empty, no body, a JSON array), `environmentId` missing, `null`, `"not-a-uuid"`, a UUID with no `Manage-Flag` held, and a body of 256 KB + 1 byte → each denied with 403 (`ProblemAccessDeniedHandler` invoked, reason `USER_NOT_REGISTERED` for an unregistered caller else `MISSING_GRANT`), chain never invoked, no exception thrown, and every `DataBuffer` released (pooled `DataBufferFactory` with `isAllocated()` leak check; also after a failed parse). Administrator (bootstrap and stored): chain invoked with the original request, body never read (`getBody()` not subscribed). Allowed non-administrator (`Manage-Flag` on the named environment): chain invoked with a decorated request whose `getBody()` yields bytes equal to the original, and the downstream `@RequestBody JsonNode` decodes the same tree as without the filter. Non-matching routes (`PUT /features/{id}`, `GET /features`, `POST /workspaces`) pass through with no authorizer call |
| UAC-D-13 | I | design `FlagCreateGuardFilter`, spike | `ADM` vs `NOUSER` (and `as(Developer@Dev)` with an unheld environment) on `POST /features`: malformed JSON, `text/plain`, empty body, no body, body over 256 KB → admin keeps today's status and problem `type` (400 for the first four, 413 for oversize, each equal to the pre-change response recorded in the test); non-administrator 403 problem+json for each, and no flag stored. The `text/plain` row is the spike's failing case (plain codec answered 400 before the handler) |
| UAC-D-14 | I | feature-flags spec text (no scenario) | stale `If-Match` plus a different `environmentId` → 412, not `ENVIRONMENT_IMMUTABLE`; different `environmentId` plus unknown workspace → `ENVIRONMENT_IMMUTABLE` |
| UAC-D-15 | I | design Concurrency | assignment add vs environment delete (same blocked-lock technique as UAC-USR-48) → delete 204, add ∈ {200,404}, no assignment to the environment, no 5xx; add vs user delete likewise |
| UAC-D-16 | U | design Concurrency (FK backstop) | `ApiExceptionHandler`: an `AssignmentForeignKey` violation (23503) maps to 404 problem+json. (`WriteForbiddenException` is dropped from the design; the filter calls `ProblemAccessDeniedHandler` itself) |
| UAC-D-17 | I | design API surface | `/users` responses carry no `ETag`; `If-Match: "9"` on user DELETE is ignored (204) |
| UAC-D-18 | I | users spec text (no scenario) | delete the only registered user → 204 |
| UAC-D-19 | U | users spec "User response body" ordering | `UserEffectiveGrantsTest`: `assignments` ordered by role name ignoring case then environment name; `effectiveGrants` by responsibility name then environment name |
| UAC-D-20 | U | design EnvironmentService | `EnvironmentServiceTest`: refused delete whose flag and workflow name lists are both empty retries 10 times, then generic 409 |
| UAC-D-21 | U | design fail-closed (Q27) | `AccessFailClosedTest`, `AdministrationAccessManager`: Mockito mock of `AccessAuthorizer` returning `Mono.empty()` → `check()` emits exactly one explicitly denied `AuthorizationDecision` (never empty; `StepVerifier.expectNextCount(1)`) and the exchange denial-reason attribute is set (`NOT_AN_ADMINISTRATOR`); authorizer returning `Mono.error(DataAccessResourceFailureException)` → the error propagates (`expectError`), no allowed decision is ever emitted |
| UAC-D-22 | U | design fail-closed (Q27) | same for `UserReadAccessManager`: empty → denied decision with reason attribute (`USER_NOT_REGISTERED` if no profile, else `MISSING_GRANT`); repository error propagates, never allowed. Bootstrap token with a failing repository (`verifyNoInteractions`) → allowed (control: no query, no failure) |
| UAC-D-23 | U | design fail-closed (Q27) | same for `FlagUpdateAccessManager`: empty profile result → denied; empty flag-environment read (`FeatureFlagRepository` mock returns `Mono.empty()`) → denied `MISSING_GRANT`; error in profile load or in the flag-environment read → propagates, never allowed |
| UAC-D-24 | U | design fail-closed (Q27) | `FlagCreateGuardFilterTest`, non-administrator path: profile load returns empty → 403 via `ProblemAccessDeniedHandler`, chain not invoked, buffers released; profile load or body join errors → the filter's `Mono` errors (not completes, not passes the request on), chain not invoked, buffers released (pooled-buffer leak check) |
| UAC-D-25 | U | design fail-closed (Q27), 500 shape | `ProblemFactoryTest` (extend): `internalServerError` → `application/problem+json`, `status 500`, `title`, `detail`, `instance` = request path, no `stackTrace`/`trace` property, no class name (`\w+\.\w+Exception`) in any text, no token or identity value in `detail` |
| UAC-D-26 | U | spike (c) regression | `AccessFailClosedTest`, WebTestClient on a minimal in-process `SecurityWebFilterChain` with no DB (the existing `*ContractTest` style): (1) a stub manager returning `Mono.empty()` placed raw in the chain → 200 (records the framework fact the spike found, so a Spring Security upgrade that changes it fails the test and the design is revisited); (2) the same stub wrapped by the project's fail-closed `defaultIfEmpty(deny)` pipeline → 403 problem+json and the handler behind it is never invoked; (3) a stub that errors → 500, handler not invoked |
| UAC-D-27 | I | design fail-closed (Q27) | `AccessFailClosedIT`: `@MockitoSpyBean` `UserRepository.findAccessRows` throws; `NOUSER`-style registered token on `POST /roles` → 500 `application/problem+json` (`status 500`, no `stackTrace`), role count unchanged, role service never reached (`verify(never())`); control: `ADM` (bootstrap, no query) → 201 in the same context. One WARN/ERROR line with request id, method, path, no token text and no identity value |
| UAC-D-28 | I | design fail-closed (Q27) | same spy, `GET /users` with a non-bootstrap token → 500 problem+json, user service never reached; `ADM` → 200 |
| UAC-D-29 | I | design fail-closed (Q27) | parameterized: (a) `findAccessRows` throws; (b) the flag-environment read throws (spy on `FeatureFlagRepository`, caller registered with `Edit-Flag` on some environment). `PUT /features/{id}` → 500 problem+json, flag `version` and body unchanged, flag service never reached. Stored administrator with (b) throwing → 200 (step 3 never reads the flag) |
| UAC-D-30 | I | design fail-closed (Q27) | `findAccessRows` throws; non-bootstrap token `POST /features valid(Dev)` → 500 problem+json, none stored, flag service and controller never reached; the request body was never passed on. Bootstrap token with the same spy → 201. Real filter and codec; the buffer-release half is asserted in UAC-D-24, not here |

---

## 10. Existing tests that must be UPDATED (grounded in grep of `server/featurix-*/src/test/java`)

- **Harness:** `AbstractApiIT.clearAll()` (delete `user_role_assignments`, `users`); `MockOAuth2Support.register` (add `featurix.security.identity-claim`); `TestTokens` (`withIdentity`). Every test that boots the app with a hand-written property list needs `identity-claim` or it will now fail to start: `SecurityStartupIT`, `JwksResilienceIT` (lines 73-76, 177-179), `ProfileAuthenticationIT` (62-64).
- **Writes that used a token with no grant and now get 403:** `EnvironmentAnonymousAccessIT:21`, `AuthorizationIT:32,44`, `WorkflowAnonymousAccessIT:22`, `FeatureFlagAnonymousAccessIT:57`, `RoleAnonymousAccessIT:52` (still 403, new reason text). Expect 403, not 201/204. `WorkspaceAnonymousAccessIT:25` stays 201.
- **Role-write tests keep passing on `admin()` (bootstrap):** `RoleTokenAccessIT`, `CheckOrderIT`, `ProblemResponseIT`, `AuthorizationIT` role cases; reasons change in assertions that read the 403 reason (`FailureReasonMapperTest`, `SecurityProblemHandlersTest`, `SecurityFailureLoggingTest` assert `MISSING_ADMIN_ROLE`; replace with `NOT_AN_ADMINISTRATOR` and add the other two).
- **Flag tests need `environmentId`:** `AbstractFeatureFlagIT.flagBody` and every IT built on it (`FeatureFlagUniquenessIT`, `FeatureFlagSharingIT`, `FeatureFlagListIT`, `FeatureFlagConcurrencyIT`, `WorkspaceFeatureFlagDeleteIT`); `FeatureFlagControllerContractTest`, `FeatureFlagServiceTest`, `FeatureFlagMapperTest`, core `FeatureFlagRequests` helper and `FeatureFlag*Test`; persistence `FeatureFlagSql`, `FeatureFlagRepositoryIT`, `FeatureFlagKeyIT`, `FeatureFlagVisibilityIT`, `FeatureFlagListQueryIT`, `FeatureFlagValueJsonIT`, and `FeatureFlagMigrationIT` (its `FEATURE_FLAG_CHANGESETS = 2 + 5` rollback count gains the three new changesets 015-017 and the key assertion changes), `LiquibaseMigrationIT` changeset counts.
- **Environment and workflow suites:** `EnvironmentDeleteIT`, `EnvironmentDeleteCollisionIT`, `EnvironmentConcurrencyIT`, `EnvironmentGrantCascadeIT`, `SeededEnvironmentMutationIT`, `WorkflowInUseIT`, `WorkflowUpdateIT` and the contract/slice tests (`EnvironmentControllerContractTest`, `EnvironmentDeleteSliceTest`, `EnvironmentServiceTest`, `WorkflowControllerContractTest`, `WorkflowServiceSliceTest`, `WorkflowDeleteSliceTest`) keep the default `ADM` client, so they still pass; add the flag-in-use 409 branch to the delete tests and the two-name-list exception to `EnvironmentInUseException` tests. Contract tests that mount the security chain need the new managers' mocks.
- **Workspace delete 409 text:** `WorkspaceFeatureFlagDeleteIT`, `WorkspaceDeleteFeatureFlagTest`, `WorkspaceServiceSliceTest` assert `NAME (Environment)`.
- **Extended:** `SecurityPropertiesTest`, `CustomRolesClaimIT` (I-46 now sees a no-user token), `RouteMatrixIT`.

## 11. Order (dependency)

1. Core units `UAC-U-01..05`, `UserRulesTest`, `UAC-USR-41..44`, `UAC-D-19`. 2. API units (`AccessAuthorizerTest`, managers, `FlagCreateGuardFilterTest`, `AccessFailClosedTest`, startup properties: `UAC-U-06..10`, `UAC-USR-20..22,25`, `UAC-AUT-72,73`, `UAC-D-12,16,20,21,22,23,24,25,26`, `UAC-WSP-11`); fail-closed ITs `UAC-D-27..30` run with the authorization ITs in step 5. 3. Persistence ITs (`UAC-D-01..10`, `UAC-FLG-45`). 4. Users API ITs (§2.2 to §2.7), then assignments, because every authorization IT registers users through them. 5. Authorization ITs (§3, §4, §6 to §7). 6. Flag ITs (§5), then workspace delete (§8). 7. `UAC-D-11` last, once every route exists.

## 12. Scenarios not (fully) mechanically assertable, and spec conflicts

- **UAC-USR-48 / UAC-USR-50** are one harness; the second adds nothing except the repeated rounds. Interleaving cannot be forced through the API alone; the plan holds a real row lock from JDBC to get one deterministic order and keeps a racing loop for the other. It shows allowed outcomes, not deadlock freedom (design says the lock order is reasoned, not measured). Suggest the spec merge them.
- **UAC-USR-11, UAC-FLG-08, UAC-FLG-11** assert an invariant over repeated rounds; a pass does not prove the race happened.
- **UAC-WSP-11** can only be asserted as a unit test with a stubbed repository, since a blocker "removed between refusal and read" has no HTTP seam.
- **UAC-FLG-45** is asserted at `version` and column level; the HTTP `ETag` of an upgraded flag is not read through the API (the changeset runs before the app starts).
- **UAC-AUT-36, 37** are existing tests; I did not locate and re-verify them.
- **UAC-AUT-38..40 "no token text"** is a negative assertion over the tokens the test sends only.
- **Provisional:** the Manager reading of Q22 (UAC-AUT-57, 58, UAC-U-03) is asserted as specified; if the owner changes it, only these and `mayReadUsers` change.
- **Spec check:** UAC-AUT-71 removes the four `View-*` grants from `Developer`; they can be removed because only `Admin`'s grants are protected.
- Seeded `Developer` grants were read from changelog `005` and match the scenario's six-grant list for UAC-USR-41; I have not run any test.
