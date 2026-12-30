# Test Plan

One test case per spec scenario, in dependency order. Source: the six delta specs under `specs/` (workspace-teams, workspaces, api-authentication, feature-flags, users, roles), `design.md`, `proposal.md`. Modelled on the archived stage 1 plan (`openspec/changes/archive/2026-12-30-user-access-control/test-plan.md`). Nothing below has been run. Every class named is PLANNED unless marked EXISTING. No figure here is measured.

**Out of scope for this artifact:** Playwright e2e (`tests/e2e/`) and k6 performance (`tests/performance/`) have their own artifacts. The extra per-request team-row lookup is not timed here.

## Conventions

**Layers** (`openspec/standards.md` `## Testing`):
- **U** unit: JUnit 5 + Mockito, JUnit assertions, no DB, no network. Pure rules (`AccessRules`, `AccessProfile`, `TeamRules`) have NO collaborator, so they get NO mocks; a mock there is a smell, not coverage. Mocks only at real seams: `UserRepository.findAccessRows`, `FeatureFlagRepository.findPlacementById`, the team and workspace repositories behind `WorkspaceTeamService`.
- **I** API integration: `@Tag("integration")`, Spring Boot Test, Testcontainers PostgreSQL, the shared `mock-oauth2-server`, signed JWTs from `TestTokens`. Real everything except the identity provider. Package `io.featurix`, flat, extending `AbstractAccessIT` (EXISTING; helpers `bootstrap()`, `nouser()`, `bare(id)`, `cc()`, `storedAdmin(id, env)`, `holder(...)`, `environments()`).
- **P** persistence integration: Testcontainers PostgreSQL, real Liquibase via `LiquibaseTestSupport` (EXISTING), plain JDBC, no Spring.
- **C** controller contract: `WebTestClient.bindToController`, service mocked, no security chain (the style of `WorkspaceControllerContractTest`, EXISTING).

**Mock isolation.** In **I** and **P** nothing is mocked except the identity provider; the fail-closed ITs (section 9) are the one exception, using `@MockitoSpyBean` on a repository to inject a failure. In **U** a mock is allowed only where the row names it. Where a row says "no mocks", there is no collaborator to substitute.

**IDs:** `WST-<CAP>-nn` primary test, exactly one per spec scenario (CAP = TEM workspace-teams, WSP workspaces, AUT api-authentication, FLG feature-flags, USR users, ROL roles). `WST-U-nn` rule-level unit companion (names the scenarios it pins; never free-standing). `WST-D-nn` design-derived test with NO spec scenario (source column). `WST-F-nn` fail-closed tests. `WST-B-nn` buffer-release tests. Display names follow the repo habit: `@DisplayName("WST-TEM-10 assign a role on an environment")`.

**Shared scenarios.** Where the same scenario text appears in two specs, one test method serves both and the second row says `= WST-XXX-nn`. This keeps one test per behaviour, not one per spec file.

**Unchanged scenarios.** A row marked `EXISTING` is a scenario whose text is unchanged from stage 1; the stage 1 test (ID `UAC-…`) must keep passing and is not rewritten. I did not re-open each of those tests to confirm its display name; the executor must locate it before ticking the row.

**Primary vs companion.** The primary sits in the narrowest layer that can assert the scenario's THEN as written. HTTP outcomes (status, body, header, ordering) are asserted in **I**; a **U** companion pins the rule underneath. A handler unit test proves nothing about routing order, status codes or serialization.

**Fixtures (PLANNED helper `TeamFixtures`, beside `AbstractAccessIT`):**
- `P` = workspace "Payments team", `S` = "Search team", `G` = Global (seeded id from `SeededApi`). P and S are created by `bootstrap()` with a default workflow. Environments `Dev`, `Test`, `Stage`, `Production` from `fourEnvironments()`. Seeded roles come back through `SeedReset`/`SeededApi` because `AbstractApiIT.clearAll()` truncates them. From changelog `005` (as read by stage 1; re-check): every role holds the four `View-*` on all four environments; Developer `Manage-Flag`@Dev; Tester `Edit-Flag`+`Approve-Propagation`@Test; Manager `Manage-Flag`, `Manage-Workspace`, `Approve-Propagation` on every environment; Admin the other four.
- `team(ws, user, role, env)` = `PUT /workspaces/{ws}/team/assignments/{user}/{role}/environments/{env}` as `bootstrap()`.
- `tm(W: Role@Env)` = token of a registered user whose ONLY assignment is `Role@Env` through W's team (no direct assignment). `dr(Role@Env)` = token of a registered user with that direct assignment only (`holder`/`PUT /users/.../assignments/...`). `nouser()`, `bare()`, `cc()`, `bootstrap()` as EXISTING. `valid(W, env)` = valid flag create body owned by W for env. `validPut(flag, ...)` = valid flag update body for an existing flag with the current `If-Match`.
- Workspace write bodies follow `AbstractWorkspaceIT.workspaceBody`. Whether `If-Match` is optional on a workspace `PUT` is not re-read here; take it from `WorkspaceUpdateIT`.
- Teardown for every I test: `AbstractApiIT.clearAll()` (UPDATE: also delete `workspace_team_assignments`, before `workspaces`, `users`, `roles`, `environments`).
- **Run against the filters.** `POST /features` and `PUT /features/{id}` are decided by filters (`FlagCreateGuardFilter`, `FlagUpdateGuardFilter`), not the controller. Every test that reaches them runs through the full chain (real filters, real codec, real DB). No test may call `FeatureFlagController` directly for these scenarios.
- Errors on 401/403/404/409 are asserted with the existing `assertForbidden(reply, path)` and `assertUnauthorizedNoToken` helpers: status, `application/problem+json`, `instance`, no `stackTrace`/`trace`.

## Test classes (planned, by module)

| Module | Class | Layer |
| :-- | :-- | :-- |
| core `io.featurix.core.access` | `AccessRulesTest` (UPDATE), `AccessProfileTest` | U |
| core `io.featurix.core.team` | `TeamRulesTest` | U |
| api `io.featurix.security` | `AccessAuthorizerTest` (UPDATE), `WorkspaceWriteAccessManagerTest`, `WorkspaceEditAccessManagerTest`, `UserReadAccessManagerTest` (EXISTING name per stage 1; extend), `FlagUpdateGuardFilterTest` (replaces `FlagUpdateAccessManagerTest`), `FlagCreateGuardFilterTest` (UPDATE), `BufferedJsonBodyTest` | U |
| api `io.featurix.team` | `WorkspaceTeamServiceTest`, `WorkspaceTeamControllerContractTest` | U, C |
| api `io.featurix.exception` | `ApiExceptionHandlerTest` or `ProblemFactoryTest` (UPDATE) | U |
| persistence `io.featurix.team` | `WorkspaceTeamMigrationIT`, `WorkspaceTeamCascadeIT`, `TeamRepositoryIT`, `TeamAssignmentWriterIT` | P |
| persistence `io.featurix.user` | `UserAccessQueryIT` (UPDATE) | P |
| persistence `io.featurix.featureflag` | `FeatureFlagPlacementIT` | P |
| persistence `io.featurix.workspace` | `WorkspaceLockIT` | P |
| api `io.featurix` | `WorkspaceTeamReadIT`, `WorkspaceTeamAssignmentIT`, `WorkspaceTeamAccessIT`, `WorkspaceTeamGrantsIT`, `WorkspaceTeamCleanupIT`, `WorkspaceTeamCollisionIT`, `WorkspaceWriteAuthorizationIT`, `FlagMoveAuthorizationIT`, `FlagUpdateBodyGuardIT`, `WorkspaceTeamFreshnessIT`, `FlagUpdateFailClosedIT`, `WorkspaceFailClosedIT`, extended `FlagCreateFailClosedIT`, `FlagWriteAuthorizationIT`, `AccessCheckOrderIT`, `AccessLoggingIT`, `WorkspaceDeleteIT`, `UserDeleteIT`/`UserCascadeIT`, `RouteCoverageIT` | I |

---

## 1. Rule-level unit companions (no spec scenario of their own; each pins the named scenarios)

`AccessRulesTest` (core, no mocks, real records; arrange `AccessProfile` and `TeamAssignedRole` by hand, assert `AccessDecision`):

| ID | Pins | Arrange · Act → Assert |
| :-- | :-- | :-- |
| WST-U-01 | TEM-25..29, AUT-21..24 | `permitsThroughTeam(profile, MANAGE_FLAG, Dev, P)` with team row `(P, Developer, Dev, [Manage-Flag])` → true; same row asked for `S` → false; asked for `Test` → false; `EDIT_FLAG` on the same row → true (one-step implication); row with only the four `View-*` → false for both write responsibilities; `Approve-Propagation` row → false for both |
| WST-U-02 | AUT-21..27, TEM-30 | `flagWrite(profile, MANAGE_FLAG, Dev, P)`: direct only → allow; team-of-P only → allow; team-of-S only → deny `MISSING_GRANT`; neither → deny; administrator → allow. `workspaceId = null`: direct only → allow, team-of-P only → deny. Unregistered → `USER_NOT_REGISTERED` |
| WST-U-03 | AUT-28 | `flagWriteSomewhere(EDIT_FLAG)`: team row on any workspace and any environment counts → allow; four `View-*` only → deny `MISSING_GRANT`; unregistered → `USER_NOT_REGISTERED`; direct only → allow (unchanged stage 1 case) |
| WST-U-04 | FLG-01..06 | `flagUpdateTarget(profile, EDIT_FLAG, Dev, owner=P, target)`: target `null` → deny; target = P with team-of-P → allow; target = S with teams of P and S → allow; with team of P only → deny; with team of S only → deny; teams on `Test` instead of the flag's `Dev` → deny; `Manage-Flag` row satisfies `EDIT_FLAG` → allow. One row per case, each asserts the `reason` |
| WST-U-05 | WSP-03..06, AUT-01..07 | `workspaceWrite`: administrator → allow; direct `Manage-Workspace` on any one environment → allow; role renamed (same grants) → allow; team-only `Manage-Workspace` → deny; `Manage-Flag` only → deny; unregistered → `USER_NOT_REGISTERED`; registered with no assignments → `MISSING_GRANT`. A hand-built `TeamAssignedRole(Admin id, …)` in the team list: `isAdministrator` false and `workspaceWrite` false (the structural guarantee behind TEM-24) |
| WST-U-06 | AUT-02, WSP-06, TEM-33..34 | `workspaceEdit(profile, workspaceId)`: direct `Manage-Workspace` → allow for any id; team `Manage-Workspace` for P → allow for P, deny for S; team row on any environment counts (the environment does not narrow); `workspaceId = null` with team-only → deny, with direct → allow |
| WST-U-07 | TEM-35..37 | `mayReadUsers` and `workspaceWrite` return identical `AccessDecision` over a table of eight profiles (including team-only manager → deny): one rule, two uses, no copy |
| WST-U-08 | design Team grants | `AccessProfile`: the two-argument constructor yields `teamAssignments == List.of()` (immutable, `UnsupportedOperationException` on `add`); `new AccessProfile(false, …, team rows)` is rejected with `IllegalArgumentException` (mirrors the existing unregistered-with-assignments check at `AccessRulesTest:55`) |

`TeamRulesTest` (core, no mocks):

| ID | Pins | Arrange · Act → Assert |
| :-- | :-- | :-- |
| WST-U-09 | TEM-21..23 | `requireAssignable(RoleRules.ADMIN_ID)` throws `AdminNotAssignableToTeamException`; a random UUID and the three other seeded ids do not throw; the exception is a `FeaturixDomainException` and its message contains no package name |

`AccessAuthorizerTest` (api; Mockito mock of `UserRepository`, real `Jwt` objects, real `AccessRules`):

| ID | Pins | Arrange · Act → Assert |
| :-- | :-- | :-- |
| WST-U-10 | design Team grants | `findAccessRows` stubbed with rows `(workspaceId=null …)` and `(workspaceId=P …)` → the profile has the first as `assignments` and the second as `teamAssignments`; a user with only team rows plus the single direct all-null row is `registered == true` with empty `assignments`; row order does not matter (shuffled input, same profile) |
| WST-U-11 | AUT-01..07, WSP-04 | `workspaceWrite`, `workspaceEdit`, `flagCreate` with roles `["featurix-admin"]` → allowed and `verifyNoInteractions(repository)`; no identity claim → `USER_NOT_REGISTERED` and `verifyNoInteractions`; registered with no right → `MISSING_GRANT`; `workspaceEdit(token, "not-a-uuid")` and `workspaceEdit(token, null)` behave as direct-only (team-only profile denied, direct profile allowed); `verify(repository, times(1))` per call |

`WorkspaceWriteAccessManagerTest`, `WorkspaceEditAccessManagerTest` (api; Mockito mock of `UserRepository`; follow `AdministrationAccessManagerTest`):

| ID | Pins | Arrange · Act → Assert |
| :-- | :-- | :-- |
| WST-U-12 | WSP-02..04, 09 | bootstrap token → allowed, zero repository calls; repository `Flux.empty()` → exactly one explicitly denied `AuthorizationDecision` (`StepVerifier.expectNextCount(1)`), exchange attribute `Denial.ATTRIBUTE` = `USER_NOT_REGISTERED`; registered without the right → `MISSING_GRANT`; neither manager ever sets `NOT_AN_ADMINISTRATOR`. Edit manager: the `workspaceId` path variable of the `AuthorizationContext` reaches `AccessAuthorizer.workspaceEdit` unchanged (captured argument) |
| WST-U-13 | fail closed | `Flux.error(IllegalStateException)` from the repository → the manager's `Mono` errors (`expectError`), no allowed decision is ever emitted. Control: bootstrap with an erroring repository → allowed (no query) |

`UserReadAccessManagerTest` (extend): a team-only `Manage-Workspace` profile → denied `MISSING_GRANT` (this is the manager behind `GET …/team`; pins TEM-35).

---

## 2. workspace-teams (`specs/workspace-teams/spec.md`) — I, real DB, `bootstrap()` unless stated

### 2.1 Existence, body, read (`WorkspaceTeamReadIT`)

| Requirement · Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| One team · A new workspace has an empty team | WST-TEM-01 | I | create `P`; `GET /workspaces/{P}/team` → 200, `workspaceId == P`, `assignments` is an empty JSON array (not absent, not null); `SELECT count(*) FROM workspace_team_assignments` == 0 (nothing inserted on create) |
| · Global and pre-existing workspaces | WST-TEM-02 | I | fresh `SeedReset` state; `GET /workspaces/{G}/team` → 200, `workspaceId == G`, `assignments == []` |
| · A team cannot be created or renamed | WST-TEM-03 | I | `POST` and `PUT /workspaces/{P}/team` with `{"name":"x"}` → 405 each, `application/problem+json`; `GET` team before and after equal; body of GET has no `name` property |
| Body · Body properties | WST-TEM-04 | I | one assignment; GET → body keys exactly `{workspaceId, assignments}`; element keys exactly `{user, role, environment}`; `user` keys `{id, identity}`; `role` and `environment` keys `{id, name}`; `reply.headers().getETag() == null` |
| · Assignments are ordered | WST-TEM-05 | I | `b-user` holds Tester@Test, `A-user` holds Developer@Dev, both through P → identities `[A-user, b-user]` |
| · A rename shows the new name | WST-TEM-06 | I | `A-user` Developer@Dev through P; `PUT /environments/{Dev}` rename to `Development` as `bootstrap()`; GET team → same `environment.id`, `name == "Development"` |
| Retrieve · Retrieve a team | WST-TEM-07 | I | `A-user` Developer@Dev through P → 200, `workspaceId == P`, one element `A-user`/`Developer`/`Dev` |
| · Unknown workspace | WST-TEM-08 | I | random UUID → 404 `application/problem+json` |
| · Malformed workspace identifier | WST-TEM-09 | I | `/workspaces/not-a-uuid/team` → 400 `application/problem+json` |

### 2.2 Assign, idempotent, remove, Admin (`WorkspaceTeamAssignmentIT`)

| Requirement · Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Assign · Assign a role on an environment | WST-TEM-10 | I | registered `dev-1`; PUT Developer on Dev through P → 200; `assignments.size() == 1`; element `dev-1`/`Developer`/`Dev` |
| · One user in two workspaces' teams | WST-TEM-11 | I | `dev-1` Developer@Dev through P, then Tester@Test through S → 200; S team size 1; P team equals its earlier body (same single element) |
| · Assign an unknown user | WST-TEM-12 | I | random user UUID → 404 problem+json; team GET and `count(*)` of team rows unchanged |
| · Unknown role or environment | WST-TEM-13 | I | random role UUID, then Developer on random environment UUID → 404, 404; team unchanged |
| · Unknown workspace | WST-TEM-14 | I | registered user, random workspace UUID → 404 problem+json |
| · Malformed identifier in the path | WST-TEM-15 | I | `not-a-uuid` in each of the four positions in turn (workspace, user, role, environment) → 400 `application/problem+json` each, team unchanged |
| Idempotent · Adding the same assignment twice | WST-TEM-16 | I | PUT twice → 200, 200; `assignments` holds one element; `count(*)` of rows for that key == 1 |
| Removal · Remove an assignment | WST-TEM-17 | I | `dev-1` holds Developer@Dev and Tester@Test through P; DELETE Developer@Dev → 200; exactly one element `dev-1`/`Tester`/`Test` |
| · Removing an assignment not held | WST-TEM-18 | I | DELETE twice with all four parents existing and nothing held → 200, 200; `assignments` equal before and after |
| · A direct assignment is not touched | WST-TEM-19 | I | `dev-1` Developer@Dev directly (`/users/…/assignments/…`) and through P; DELETE team assignment → 200; `GET /users/{dev-1}` `assignments` still contains Developer/Dev; `SELECT count(*) FROM user_role_assignments` == 1 |
| · Remove with an unknown role | WST-TEM-20 | I | random role UUID → 404 problem+json; team unchanged |
| Admin · Assigning Admin through a team is refused | WST-TEM-21 | I | PUT `Admin` on Dev, all four parents existing → 409 `application/problem+json`; `detail` contains `Admin cannot be assigned through a team` (the exact phrase is implied by design, not by the spec; confirm wording before asserting it exactly, else assert `Admin` and `team` both appear); `count(*)` unchanged |
| · Existence is checked before the Admin refusal | WST-TEM-22 | I | `Admin` with random workspace; `Admin` with random user; `Admin` with random environment → 404, 404, 404 (never 409); no team changes |
| · Removing Admin is an idempotent no-op | WST-TEM-23 | I | DELETE `Admin` on Dev, four parents existing → 200; `assignments` unchanged |
| · A team role never makes an administrator | WST-TEM-24 | I | `tm(P: Manager@Dev)`, no direct assignment; `POST /roles` valid → 403; `SELECT count(*) FROM roles` unchanged. Companion WST-U-05 |

### 2.3 Team grants (`WorkspaceTeamGrantsIT`)

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| A team grant allows a flag write in its workspace | WST-TEM-25 | I | `tm(P: Developer@Dev)`; `POST /features valid(P, Dev)` → 201. Companions WST-U-01, WST-U-02 |
| A team grant allows a flag update in its workspace | WST-TEM-26 | I | `tm(P: Tester@Test)`; flag owned by P in Test; valid `PUT` with `If-Match` → 200. Runs through `FlagUpdateGuardFilter` branch 8 (team-only caller) |
| A team grant does not reach another workspace | WST-TEM-27 | I | `tm(P: Developer@Dev)`; `POST valid(S, Dev)` → 403; valid `PUT` on a flag owned by S in Dev (same `workspaceId`) → 403; flag count and the S flag's `version` and body unchanged |
| A team grant does not reach a shared flag | WST-TEM-28 | I | `tm(S: Developer@Dev)`; flag owned by P in Dev, shared with S; valid `PUT` keeping `workspaceId = P` → 403; flag `version`, body, `sharedWorkspaces` unchanged |
| A team grant does not reach another environment | WST-TEM-29 | I | `tm(P: Developer@Dev)`; `POST valid(P, Test)` → 403; flag count 0 |
| Team rights add to direct rights | WST-TEM-30 | I | user `dr(Tester@Test)` plus team-of-P `Developer@Dev`; valid `PUT` on a flag owned by S in Test → 200; `POST valid(P, Dev)` → 201 |
| The user body does not show team assignments | WST-TEM-31 | I | `dev-1` Developer@Dev through P only; `GET /users/{dev-1}` → `assignments == []`, `effectiveGrants == []` |

### 2.4 Team access rules (`WorkspaceTeamAccessIT`)

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Administrator writes and reads | WST-TEM-32 | I | `bootstrap()` PUT then GET → 200, 200 |
| A direct manager writes any workspace's team | WST-TEM-33 | I | `dr(Manager@Dev)` PUT on S's team → 200 |
| A team-only manager writes only its own team | WST-TEM-34 | I | `tm(P: Manager@Dev)` PUT on P's team → 200; PUT on S's team → 403; S's team (read by `bootstrap()`) unchanged. This also proves the matcher order (team routes before the generic workspace rule) |
| A team-only manager cannot read teams | WST-TEM-35 | I | `tm(P: Manager@Dev)` GET P's team → 403 `application/problem+json`. Companion WST-U-07 |
| A direct manager reads a team | WST-TEM-36 | I | `dr(Manager@Dev)` GET P's team → 200 |
| A renamed role holding Manage-Workspace still counts | WST-TEM-37 | I | `PUT /roles/{Manager}` rename to `Workspace-Lead` as `bootstrap()`; user directly assigned it on Dev → GET P's team → 200 |
| Other callers are refused | WST-TEM-38 | I | `nouser()`, `dr(Developer@Dev)`, `bare()` each: `GET` team and `PUT` assignment → six 403 `application/problem+json`; team unchanged |
| Forbidden beats validation and not-found | WST-TEM-39 | I | `dr(Developer@Dev)`: GET team of random workspace → 403; PUT with `not-a-uuid` as user → 403. `bootstrap()` same requests → 404, 400 |
| Request without a token is rejected | WST-TEM-40 | I | GET team, no header → 401 `application/problem+json` (`assertUnauthorizedNoToken`) |

### 2.5 Cleanup and collisions (`WorkspaceTeamCleanupIT`, `WorkspaceTeamCollisionIT`) — real DB

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Deleting a user removes its team assignments | WST-TEM-41 | I | `dev-1` Developer@Dev through P; `DELETE /users/{dev-1}` → 204; GET P's team has no element for `dev-1` |
| Deleting a role removes its team assignments | WST-TEM-42 | I | `tester-1` Tester@Test and Developer@Dev through P; `DELETE /roles/{Tester}` → 204; team is exactly `tester-1`/`Developer`/`Dev`. Also serves WST-USR-07 |
| Deleting an environment removes its team assignments | WST-TEM-43 | I | new environment with no flag and no workflow; `dev-1` Developer on it through P; DELETE environment → 204; team body contains no element with that environment id. Also serves WST-USR-09 |
| Deleting a workspace removes its team | WST-TEM-44 | I | P owns and shares no flag; team holds `dev-1`; DELETE P → 204; GET P's team → 404; `GET /users/{dev-1}` 200; the role GET 200; `count(*)` of team rows for P == 0. Same method as WST-WSP-24 |
| A refused delete keeps team assignments | WST-TEM-45 | I | P owns flag `PAY-API`; team holds `dev-1`; DELETE P → 409; GET P's team still holds the assignment |
| Assignment collides with role deletion | WST-TEM-46 | I | custom role; deterministic variant: JDBC transaction `SELECT … FROM roles WHERE id=? FOR KEY SHARE`, fire team `PUT` and the role `DELETE`, `awaitLockWaiters(…)`, commit → delete 204, add ∈ {200, 404}, `count(*)` of team rows for the role == 0. Racing variant: latch release, 20 rounds, same assertions, no status ≥ 500. Mocked: nothing. Nondeterministic interleaving: asserts outcomes, not that the race occurred or that deadlock cannot happen |
| (freshness) A new team assignment allows the next write | WST-TEM-47 | I | `bootstrap()` PUT team assignment `dev-1` Developer@Dev through P; `dev-1`'s first `POST valid(P, Dev)`, sent after the PUT response → 201 (`WorkspaceTeamFreshnessIT`) |
| A removed team assignment stops the next write | WST-TEM-48 | I | `tm(P: Developer@Dev)`; `bootstrap()` DELETE the assignment; same token `POST valid(P, Dev)` → 403; flag count 0 |

### 2.6 Errors

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Not-found error has no internals | WST-TEM-49 | I | GET team of random workspace → `status == 404`, `instance == "/api/v1/workspaces/{id}/team"`, no `stackTrace`/`trace`, `detail` matches no `\w+\.\w+Exception` |
| Invalid identifier | WST-TEM-50 | I | `DELETE …/team/assignments/{user}/not-a-uuid/environments/{env}` → 400 `application/problem+json` |

---

## 3. workspaces (`specs/workspaces/spec.md`) — `WorkspaceWriteAuthorizationIT`, `WorkspaceDeleteIT`

### 3.1 Valid token, writes need Manage-Workspace

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Read with a valid token succeeds | WST-WSP-01 | I | `nouser()` `GET /workspaces` → 200 |
| Write with a valid token and no stored grant is forbidden | WST-WSP-02 | I | `nouser()` `POST /workspaces` valid → 403 `application/problem+json`; `SELECT count(*) FROM workspaces` unchanged (Global only) |
| A manager by grant creates a workspace | WST-WSP-03 | I | `dr(Manager@Dev)` POST valid → 201 |
| Bootstrap token writes a workspace | WST-WSP-04 | I | `bootstrap()` POST valid → 201 |
| A role without Manage-Workspace cannot write | WST-WSP-05 | I | `dr(Developer@Dev)`; two existing workspaces; POST valid, `PUT` one, `DELETE` the other unused → 403, 403, 403; count unchanged; both existing workspaces' bodies and `ETag` unchanged |
| A team-only manager edits only its own workspace | WST-WSP-06 | I | `tm(P: Manager@Dev)`: valid `PUT` P, valid `PUT` S, `DELETE` P, `POST` valid → 200, 403, 403, 403; S's `ETag` unchanged; P still exists. Proves chain order: `PUT /workspaces/{id}` rule before `POST,PUT,PATCH,DELETE /workspaces/**` |
| Forbidden beats validation and not-found | WST-WSP-07 | I | `nouser()`: `POST` with `{}`, `PUT` random id valid body, `DELETE` random id, `DELETE` Global with `If-Match: abc` → 403 ×4 |
| A permitted caller reaches validation and not-found | WST-WSP-08 | I | `bootstrap()`: `POST {}` → 400; `DELETE` random id → 404 |
| A refused write is logged with its reason | WST-WSP-09 | I | Logback `ListAppender` (as `AccessLoggingIT`); `nouser()` POST valid → exactly one WARN event containing `user not registered`, request id, `POST`, `/api/v1/workspaces`; no event text contains the token string or the identity value |
| Read without a token is rejected | WST-WSP-10 | I | `GET /workspaces` no header → 401 problem+json |
| Write without a token is rejected | WST-WSP-11 | I | `POST` valid no header → 401; count unchanged |
| Wrong-tenant token is rejected | WST-WSP-12 | I | `tokens.wrongTenant()` `GET /workspaces` → 401 |

### 3.2 Delete a workspace (MODIFIED requirement)

Scenarios 13 to 23 have unchanged text from stage 1 and run on the default `bootstrap()` client, so they are EXISTING and must stay green: stage 1 `UAC-WSP-01..11` in `WorkspaceDeleteIT`, `WorkspaceFeatureFlagDeleteIT` and `WorkspaceDeleteFeatureFlagTest` (not re-opened). They are listed so no scenario is unmapped.

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Malformed If-Match on an unknown workspace | WST-WSP-13 | I | EXISTING `UAC-WSP-01`: `If-Match: abc` on a random id → 412 |
| Delete an existing workspace | WST-WSP-14 | I | EXISTING `UAC-WSP-02`: 204, GET 404, `Standard Release` GET 200 |
| Delete of an unknown workspace | WST-WSP-15 | I | EXISTING `UAC-WSP-03`: 404 problem+json |
| Unknown before stale | WST-WSP-16 | I | EXISTING `UAC-WSP-04`: `If-Match "1"` on random id → 404 |
| Owns a feature flag | WST-WSP-17 | I | EXISTING `UAC-WSP-05`: 409, `detail` contains `PAY-API (Dev)` |
| Has a flag shared with it | WST-WSP-18 | I | EXISTING `UAC-WSP-06`: 409, contains `SHARED-TOGGLE (Test)` |
| Name held in two environments | WST-WSP-19 | I | EXISTING `UAC-WSP-07` |
| Environment's current name | WST-WSP-20 | I | EXISTING `UAC-WSP-08` |
| Stale tag before in-use | WST-WSP-21 | I | EXISTING `UAC-WSP-09` |
| Global before in-use | WST-WSP-22 | I | EXISTING `UAC-WSP-10` |
| Retries exhausted | WST-WSP-23 | U | EXISTING `UAC-WSP-11` (`WorkspaceDeleteFeatureFlagTest`, Mockito): 11 attempts, 409 `Concurrent update conflict`. Unchanged: `WorkspaceService.delete` does not change (design) |
| Deleting a workspace deletes its team | WST-WSP-24 | I | P owns and shares no flag; team holds `dev-1`; DELETE → 204; `GET /workspaces/{P}/team` → 404; `dev-1` and the role still GET 200. Same method as WST-TEM-44 |
| A team with assignments does not block the delete | WST-WSP-25 | I | P with three team assignments, no flags → DELETE → 204 (not 409) |
| A caller who may not delete is refused first | WST-WSP-26 | I | `dr(Developer@Dev)`: `DELETE` Global with `If-Match: abc`; `DELETE` random id → 403, 403 |

---

## 4. api-authentication (`specs/api-authentication/spec.md`)

### 4.1 Workspace writes (`WorkspaceWriteAuthorizationIT`)

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Administrator writes a workspace | WST-AUT-01 | I | `storedAdmin("a-1", Dev)` POST valid → 201 |
| Manage-Workspace on one environment allows every workspace | WST-AUT-02 | I | `dr(Manager@Test)`; two workspaces; valid `PUT` each → 200, 200 |
| A renamed role still writes | WST-AUT-03 | I | rename Manager to `Workspace-Lead`; user directly assigned it on Dev POST valid → 201 |
| Team Manage-Workspace allows editing its own workspace only | WST-AUT-04 | I | = WST-WSP-06 |
| Manage-Flag does not allow workspace writes | WST-AUT-05 | I | `dr(Developer@Dev)` POST valid → 403; count unchanged |
| A registered user without assignments is view-only on workspaces | WST-AUT-06 | I | `bare()`: `GET /workspaces`, `POST` valid → 200, 403 |
| A client-credentials token cannot write a workspace | WST-AUT-07 | I | `cc()` POST valid → 403 (replaces EXISTING `UAC-AUT-07`, which asserted 201) |

### 4.2 Reads open, every write needs a stored grant

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Token without roles reads and writes other resources | WST-AUT-08 | I | EXISTING `UAC-AUT-01`: `nouser()` `POST /environments` then `GET /features` → 403, 200 |
| Token without roles deletes an unused environment | WST-AUT-09 | I | EXISTING `UAC-AUT-02` |
| Workspace writes need a stored grant | WST-AUT-10 | I | = WST-WSP-02 |
| Token without roles reads everything | WST-AUT-11 | I | `nouser()`: GET features, roles, workflows, workspaces, environments → five 200; `GET /users` → 403; `GET /workspaces/{P}/team` → 403 (extends `UAC-AUT-04`) |
| Any valid token reads the flags of any workspace | WST-AUT-12 | I | EXISTING `UAC-AUT-05` |
| Unregistered token cannot write a feature flag | WST-AUT-13 | I | EXISTING `UAC-AUT-06`: `nouser()` POST valid(Dev) → 403, count 0 |
| Stored roles do not affect access | WST-AUT-14 | I | EXISTING `UAC-AUT-07`'s sibling for roles: `nouser()` `POST /roles` → 403 while `Admin` exists |

### 4.3 Feature flag writes (MODIFIED) — `FlagWriteAuthorizationIT`, `WorkspaceTeamGrantsIT`, `FlagMoveAuthorizationIT`

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Edit-Flag allows update on its environment | WST-AUT-15 | I | EXISTING `UAC-AUT-41`: `dr(Tester@Test)` valid `PUT` of a Test flag → 200. Regression guard for the direct-holder path of the new `FlagUpdateGuardFilter` (step 7, body unread) |
| Edit-Flag does not allow create | WST-AUT-16 | I | EXISTING `UAC-AUT-42` |
| Manage-Flag allows create and update | WST-AUT-17 | I | EXISTING `UAC-AUT-43` |
| A grant on another environment does not count for update | WST-AUT-18 | I | EXISTING `UAC-AUT-44`: `dr(Developer@Dev)` PUT Test flag → 403, `version` unchanged |
| …for create | WST-AUT-19 | I | EXISTING `UAC-AUT-45` |
| Views alone do not allow writes | WST-AUT-20 | I | EXISTING `UAC-AUT-46` |
| A team grant allows create in its workspace | WST-AUT-21 | I | = WST-TEM-25 |
| A team grant allows update of its workspace's flag | WST-AUT-22 | I | = WST-TEM-26 |
| A team grant does not reach another workspace | WST-AUT-23 | I | = WST-TEM-27 (its create half) |
| A team grant on another environment does not count | WST-AUT-24 | I | = WST-TEM-29 |
| Moving a flag needs the right in the target workspace too | WST-AUT-25 | I | = WST-FLG-01 |
| A shared flag is decided by its owner's team only | WST-AUT-26 | I | = WST-TEM-28 |
| Team and direct grants combine | WST-AUT-27 | I | = WST-TEM-30 |
| Existence is not revealed to a non-administrator | WST-AUT-28 | I | `tm(P: Developer@Dev)`: `PUT /features/{random}` valid body, `POST` with `workspaceId` = random UUID → 403, 403; `bootstrap()` same → 404, 400. The PUT is refused at placement (flag missing), the POST at the create filter |
| A missing or malformed workspace is 403 without a direct grant | WST-AUT-29 | I | `tm(P: Developer@Dev)`: `POST` body without `workspaceId`; `workspaceId = "not-a-uuid"` → 403, 403; `bootstrap()` → 400 each with an `errors[]` entry whose `field == "workspaceId"` |
| A direct grant keeps today's validation answers | WST-AUT-30 | I | `dr(Developer@Dev)` POST env Dev, `workspaceId` random UUID → 400, `errors[0].field == "workspaceId"`, `code == "UNKNOWN_WORKSPACE"` |
| A missing or malformed environment is 403 for a non-administrator | WST-AUT-31 | I | EXISTING `UAC-AUT-48`: `dr(Developer@Dev)` no `environmentId`, `environmentId: "not-a-uuid"` → 403, 403; admin 400 |
| Registered user without assignments is view-only | WST-AUT-32 | I | EXISTING `UAC-AUT-49` |
| Revoking an assignment stops writes | WST-AUT-33 | I | EXISTING `UAC-AUT-50` (direct). The team counterpart is WST-TEM-48 |

### 4.4 Fixed check order (`AccessCheckOrderIT`, extend)

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Missing token beats validation and not-found | WST-AUT-34 | I | no header: `POST /roles {}`, `GET /environments/{unknown}`, `POST /workspaces {}` → 401 ×3 (extends `UAC-AUT-24` with the workspace case) |
| Missing admin role beats validation and not-found | WST-AUT-35 | I | EXISTING `UAC-AUT-25` |
| Forbidden feature flag write beats validation | WST-AUT-36 | I | EXISTING `UAC-AUT-26` |
| Forbidden environment or workflow write | WST-AUT-37 | I | EXISTING `UAC-AUT-27` |
| Forbidden workspace write beats validation, not-found and preconditions | WST-AUT-38 | I | `dr(Developer@Dev)`: `POST {}`, `PUT` random id valid, `DELETE` random id, `DELETE` Global `If-Match: abc` → 403 ×4 |
| Forbidden team write beats not-found and validation | WST-AUT-39 | I | `dr(Developer@Dev)`: team assignment `PUT` on a random workspace; with `not-a-uuid` as user → 403, 403 |
| Forbidden user read beats not-found | WST-AUT-40 | I | EXISTING `UAC-AUT-28` |
| Admin reaches validation and not-found | WST-AUT-41 | I | EXISTING `UAC-AUT-29` |

### 4.5 View-only callers

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Unregistered token reads and cannot write | WST-AUT-42 | I | `nouser()`: `GET /workspaces`, `POST /users` valid, `POST /workspaces` valid → 200, 403, 403 |
| A role lacking View grants still reads | WST-AUT-43 | I | EXISTING `UAC-AUT-71` |

---

## 5. feature-flags (`specs/feature-flags/spec.md`)

### 5.1 Moving a flag (`FlagMoveAuthorizationIT`) — I, full chain, real DB. Flag `F` owned by P in Dev (or Test where stated), `ETag "1"`

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| A team member cannot move a flag to a workspace where they hold nothing | WST-FLG-01 | I | `tm(P: Developer@Dev)`; valid `PUT F` with `workspaceId = S` → 403 problem+json; `GET F` → owner P, fields equal, `ETag "1"`. Companion WST-U-04 |
| A move within the caller's rights succeeds | WST-FLG-02 | I | user with Developer@Dev through P and through S; valid `PUT` with `workspaceId = S` → 200, `workspaceId == S` |
| Edit-Flag in both workspaces is enough | WST-FLG-03 | I | Tester@Test through P and S; flag in Test; move to S → 200 |
| A right only in the target workspace does not allow the move | WST-FLG-04 | I | `tm(S: Developer@Dev)`; F owned by P; move to S → 403; F still P's |
| A direct grant on the environment allows a move to any workspace | WST-FLG-05 | I | `dr(Developer@Dev)`; move to S → 200 |
| A direct grant is not refused for an unknown target workspace | WST-FLG-06 | I | `dr(Developer@Dev)`; `workspaceId` random UUID → 400, `errors[0].field == "workspaceId"`, `code == "UNKNOWN_WORKSPACE"` |
| The refusal comes before validation and lookup | WST-FLG-07 | I | `tm(P: Developer@Dev)`: `PUT` with 2-character `name` and `workspaceId = S`; valid `PUT` with `workspaceId` random UUID → 403, 403; `bootstrap()` → 400 for each |
| A team-only caller without a readable workspace is refused | WST-FLG-08 | I | `tm(P: Developer@Dev)`: otherwise valid `PUT` with no `workspaceId`; with `"not-a-uuid"` → 403, 403; `bootstrap()` → 400 with `errors` for `workspaceId` |
| Updating without moving is not affected | WST-FLG-09 | I | `tm(P: Developer@Dev)` valid `PUT` with `workspaceId = P` → 200 |
| An administrator moves a flag | WST-FLG-10 | I | `bootstrap()` valid `PUT` with `workspaceId = S` → 200 |

### 5.2 Modified requirement (`FlagWriteAuthorizationIT`)

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Read with a valid token succeeds | WST-FLG-11 | I | EXISTING `UAC-FLG-27` |
| Write with a valid token and no stored grant is forbidden | WST-FLG-12 | I | EXISTING `UAC-FLG-28` |
| Write with a valid token succeeds | WST-FLG-13 | I | EXISTING `UAC-FLG-29` |
| Write through the owning workspace's team succeeds | WST-FLG-14 | I | token with no `roles` claim, `tm(P: Developer@Dev)`: `POST valid(P, Dev)` then `PUT` it → 201, 200 |
| A team grant in another workspace is forbidden | WST-FLG-15 | I | `tm(P: Developer@Dev)` `POST valid(S, Dev)` → 403 `application/problem+json`; count 0 |
| Update with an Edit-Flag assignment succeeds and create is forbidden | WST-FLG-16 | I | EXISTING `UAC-FLG-30` |
| Bootstrap token writes | WST-FLG-17 | I | EXISTING `UAC-FLG-31` |
| Read without a token is rejected | WST-FLG-18 | I | EXISTING `UAC-FLG-32` |
| Write without a token is rejected | WST-FLG-19 | I | EXISTING `UAC-FLG-33` |
| Token with a bad signature is rejected | WST-FLG-20 | I | EXISTING `UAC-FLG-34` |

---

## 6. users (`specs/users/spec.md`)

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Delete a user with assignments | WST-USR-01 | I | EXISTING `UAC-USR-17` |
| Delete a user with team assignments | WST-USR-02 | I | `dev-1` Developer@Dev through P and Tester@Test through S; DELETE → 204; P's and S's teams hold nothing for `dev-1`; P, S, Developer, Tester all GET 200 |
| Deleted identity can be registered again | WST-USR-03 | I | EXISTING `UAC-USR-18` |
| A re-registered identity does not regain team rights | WST-USR-04 | I | `u-301` Developer@Dev through P; delete; register `u-301` again; its token `POST valid(P, Dev)` → 403; flag count 0 |
| Delete of an unknown user | WST-USR-05 | I | EXISTING `UAC-USR-19` |
| Deleting a role removes its assignments | WST-USR-06 | I | EXISTING `UAC-USR-46` |
| Deleting a role removes its team assignments | WST-USR-07 | I | = WST-TEM-42 |
| Deleting an environment removes its assignments | WST-USR-08 | I | EXISTING `UAC-USR-47` |
| Deleting an environment removes its team assignments | WST-USR-09 | I | = WST-TEM-43 |
| Assignment collides with role deletion | WST-USR-10 | I | EXISTING `UAC-USR-48` (direct assignments; `UserAssignmentCollisionIT`); the team form is WST-TEM-46 |
| Renaming shows the new name | WST-USR-11 | I | EXISTING `UAC-USR-49` |
| Collision ends with the deletion succeeding | WST-USR-12 | I | EXISTING `UAC-USR-50` |

## 7. roles (`specs/roles/spec.md`)

| Scenario | ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| Read with a valid token | WST-ROL-01 | I | EXISTING `UAC-ROL-01` |
| Admin write succeeds | WST-ROL-02 | I | EXISTING `UAC-ROL-02` |
| Stored administrator write succeeds | WST-ROL-03 | I | EXISTING `UAC-ROL-03` |
| Non-admin write is forbidden | WST-ROL-04 | I | EXISTING `UAC-ROL-04` |
| Read without a token | WST-ROL-05 | I | EXISTING `UAC-ROL-05` |
| Write without a token | WST-ROL-06 | I | EXISTING `UAC-ROL-06` |
| Roles restrict workspace writes but not reads | WST-ROL-07 | I | `dr(Developer@Dev)`: `GET /features` → 200; `POST /workspaces` valid → 403 and none created; `DELETE /environments/{Dev}` → 403 (replaces EXISTING `UAC-ROL-07`, which asserted 201 for the workspace) |
| Manage-Workspace in a stored role allows workspace writes | WST-ROL-08 | I | `dr(Manager@Dev)` POST valid → 201 |
| Removing Manage-Workspace from a role removes the workspace write | WST-ROL-09 | I | user holds `Manager@Dev`; `bootstrap()` `DELETE /roles/{Manager}/grants/Manage-Workspace/environments/{Dev}` (200; only `Admin`'s grants are protected); the user's `POST /workspaces` valid → 403; none created |
| Deleting an environment without a token | WST-ROL-10 | I | EXISTING `UAC-ROL-08` |

---

## 8. Design-derived tests (no spec scenario; source in column)

| ID | L | Source | Arrange · Act → Assert |
| :-- | :-- | :-- | :-- |
| WST-D-01 | P | design Decision "One table" | `WorkspaceTeamMigrationIT`: fresh `migrate()`; table has exactly the four columns; PK `pk_workspace_team_assignments` over all four (duplicate row → SQLState 23505); each of the four FKs refuses an unknown parent (23503); `ck_workspace_team_assignments_not_admin` refuses `role_id = fb7de667-1ce0-42a8-9cf3-1f6b48bde174` (23514) and accepts another role id; indexes `ix_workspace_team_assignments_user/_role/_environment` exist; no row exists after migrating a database that already holds workspaces (no data migration) |
| WST-D-02 | P | design Cleanup | `WorkspaceTeamCascadeIT`: deleting a workspace, a user, a role, an environment each removes exactly the matching team rows and nothing else (other rows and other tables' counts unchanged). Refusal keeps rows: environment used by a flag → `DELETE` fails 23503, team rows intact; workspace owning a flag → `DELETE` fails 23503, team rows intact. The refusal's constraint name is a `feature_flags` FK, never a team FK |
| WST-D-03 | P | design Migration | rollback one changeset (018) drops `workspace_team_assignments` and its rows; `migrate()` again succeeds; changeset ids continue 017 → 018 (`LiquibaseMigrationIT`, `FeatureFlagMigrationIT` counts: see section 12) |
| WST-D-04 | P | design Team grants (the one statement) | `UserAccessQueryIT`: user with direct + team rows → direct rows carry `workspace_id` NULL, team rows carry the workspace id; registered user with only team rows still returns the single direct all-null row (so `registered` is true); registered user with nothing returns one all-null row; unknown identity returns zero rows; team row for a role with no grant on that environment returns a row with null `responsibility`; `'U-400'` finds nothing for `'u-400'` (still case-sensitive); the query is one statement (assert one `findAccessRows` call, no second query) |
| WST-D-05 | P | design Team API (read) | `TeamRepositoryIT`: unknown workspace → zero rows; empty team → one row with null assignment columns; rows ordered by `lower(identity COLLATE "C")`, `id`, `lower(role COLLATE "C")`, environment name — including a tie case: one user holding `tester`/`Developer` and a second user with the same identity ignoring case; names are the current names after a rename |
| WST-D-06 | P | design Add/Remove | `TeamAssignmentWriterIT`: `INSERT … ON CONFLICT DO NOTHING` returns 1 then 0; `DELETE` of the exact row returns 1 then 0; deleting one key leaves rows differing in any single column; `TeamAssignmentForeignKey.isViolatedBy` is true for each of the four team FK names and false for `fk_feature_flags_*` and `fk_user_role_assignments_*` |
| WST-D-07 | P | design Update step 6 | `FeatureFlagPlacementIT`: `findPlacementById` returns (environment, owner) from the owner column; a flag shared with S reports P, never S; unknown id → empty |
| WST-D-08 | P | design Lock order | `WorkspaceLockIT`: transaction A `lockSharedById(P)`; transaction B `lockAllByIdIn([P])` (`FOR NO KEY UPDATE`) completes within a short `lock_timeout` (no block); transaction C `DELETE FROM workspaces WHERE id=P` blocks (`pg_stat_activity` shows a Lock wait) until A commits. Proves adds do not contend with flag writers and that a delete waits for an add |
| WST-D-09 | I | design Team API (404 before 409, remove) | `DELETE` `Admin` with unknown workspace, user or environment → 404 each (remove follows the same existence rules as add) |
| WST-D-10 | I | design Collisions | `WorkspaceTeamCollisionIT`: team add against delete of workspace, user, environment (the WST-TEM-46 technique, one row-lock holder per parent) → delete 204, add ∈ {200, 404}, no team row refers to the deleted parent, no 5xx. Role is WST-TEM-46. Residual: two cascading deletes hitting the same team rows in different orders (user delete vs role delete) could deadlock (40P01 → 500); not asserted, stated in design |
| WST-D-11 | I | design Update step 8 | `FlagUpdateBodyGuardIT`: `tm(P: Developer@Dev)` `PUT` of P's flag with each of: malformed JSON, `Content-Type: text/plain`, empty body, no body, a body over 256 KB, a JSON array, `workspaceId: null`, `workspaceId: 5`, `workspaceId` = `"1-1-1-1-1"` (accepted by `UUID.fromString`, not canonical) → 403 each; flag `version` and body unchanged; `bootstrap()` gets today's status for each (the test records the pre-change status per row and asserts it equal) |
| WST-D-12 | I | design Update step 7 | the direct holder is not buffered and not re-answered: `dr(Developer@Dev)` `PUT` with malformed JSON, `text/plain`, missing `workspaceId` → the same statuses as stage 1 (400 for each, recorded before the change; never 403); `dr(Developer@Dev)` and `storedAdmin` and `bootstrap()` `PUT` of an unknown flag → 403 for the direct holder (placement missing), 404 for both administrators |
| WST-D-13 | I | design Data & Contracts | `PUT` and `POST` on `/workspaces/{P}/team` (any body) as `nouser()` → 403; as `bootstrap()` → 405; `PATCH` → 403 / 405; no 404 for either |
| WST-D-14 | I | design Decision "read asymmetry" (accepted risk) | `tm(P: Manager@Dev)`: `PUT` team assignment → 200 and the response body shows the identities of P's team; `GET` the same team → 403. Pins the exposure the owner accepted, so closing it later breaks a test deliberately |
| WST-D-15 | I | design Risks (escalation, accepted) | `tm(P: Manager@Dev)` assigns `Manager@Dev` to `dev-2` through P → 200; `dev-2` can then `PUT` P → 200 and still cannot `PUT` S → 403, `POST /workspaces` → 403, `POST /roles` → 403 |
| WST-D-16 | I | design Goal "impossible by construction" | `tm(P: Manager@Dev)`: `GET /users` → 403; `POST /roles` → 403; `POST /environments` → 403; `POST /workflows` → 403; `DELETE /workspaces/{P}` → 403; `POST /workspaces` → 403. A team grant is counted by none of these rules |
| WST-D-17 | I | design Team API (no body change) | `GET /workspaces/{P}` `ETag` and body, and `GET /users/{dev-1}` `updatedAt`, are equal before and after a team add and a team remove; the workspace `ETag` is the same string |
| WST-D-18 | I | design Reasons logged | `AccessLoggingIT` extended: `cc()` and `nouser()` on a team `GET`, team `PUT`, workspace `POST`, `PUT`, `DELETE` → one WARN each containing `user not registered`, request id, method, path; `dr(Developer@Dev)` on the same → `missing grant`; no log line for these routes contains `not an administrator`; no event text contains a token or an identity value |
| WST-D-19 | I | design chain rules | `PATCH /workspaces/{id}` (no handler): `nouser()` → 403; `bootstrap()` → not 401 and not 403 |
| WST-D-20 | I | design malformed id in path | `PUT /workspaces/not-a-uuid`: `dr(Developer@Dev)` → 403; `tm(P: Manager@Dev)` → 403 (null workspace means direct only); `dr(Manager@Dev)` and `bootstrap()` → the status stage 1 returns for a malformed workspace id (expected 400; confirm against the current build and record it) |
| WST-D-21 | U | design Team API order | `WorkspaceTeamServiceTest` (Mockito repositories): add with unknown workspace / user / role / environment each → 404 exception and `verify(writer, never()).insert`, even when `roleId == ADMIN_ID`; all four exist and role is Admin → `AdminNotAssignableToTeamException`; locks are taken in the order workspace, user, role, environment (`InOrder`); the insert result 1 or 0 does not change the returned team; remove never calls `TeamRules` |
| WST-D-22 | U | design Status mapping | `ApiExceptionHandler` / `ProblemFactoryTest`: `AdminNotAssignableToTeamException` → 409 `application/problem+json`, `detail` mentions Admin and team, no class name, `instance` = request path; a 23503 recognised as `TeamAssignmentForeignKey` → 404 problem+json; an unrelated 23503 is not mapped to 404 |
| WST-D-23 | U | design Cleanup (workspace delete) | `WorkspaceServiceSliceTest` / `WorkspaceDeleteFeatureFlagTest`: a 23503 whose constraint is `fk_workspace_team_assignments_workspace` is NOT recognised by `FeatureFlagWorkspaceForeignKey.isViolatedBy`, so the retry loop is not entered (`verify(times(1))`); the existing flag-FK cases are unchanged |
| WST-D-24 | C | design Team API | `WorkspaceTeamControllerContractTest` (`WebTestClient.bindToController`, service mocked): `GET /workspaces/{id}/team` → 200 and the JSON keys equal exactly `{workspaceId, assignments}`; `PUT` / `DELETE …/assignments/{u}/{r}/environments/{e}` delegate with the four parsed UUIDs; a non-UUID in each of the four path positions → 400 problem+json and the service is never called; no `ETag` header. The controller holds no rule: `verifyNoMoreInteractions` after the single service call |
| WST-D-25 | I | design Data (empty-team read) | `GET /workspaces/{P}/team` after the last assignment is removed → 200 with `assignments == []` (the one-row-with-nulls case, not 404) |

---

## 9. Fail closed: HTTP 500 for both filters and the new managers

Rule for every row: a failed lookup is never an allow, never a 403, never a pass-through. It is `500 application/problem+json` (`status 500`, `instance` = request path, no `stackTrace`/`trace`, no cause text such as the injected message, no token or identity value), the controller and service are not reached, and nothing is stored or changed. A bootstrap token in the same context is the control (no query, so no failure).

| ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- |
| WST-F-01 | U | `FlagUpdateGuardFilterTest`, every step of the design's check order ends in an explicit decision. Profile `Flux.empty()` → 403 through `ProblemAccessDeniedHandler`, reason `USER_NOT_REGISTERED`, chain never invoked. Placement `Mono.empty()` → 403 `MISSING_GRANT`. Profile `Flux.error` → `assertThrows(AccessCheckFailedException)`, response status still `null`, chain never invoked. Placement `Mono.error` → same. Body `Flux` errors after its first chunk → same. Each case also checks buffers (WST-B-02) |
| WST-F-02 | U | `FlagCreateGuardFilterTest` (EXISTING cases `anEmptyProfileResultIsADenialAnd…`, kept): add: team-only profile + body `Flux.error` after the first chunk → throws, chain never invoked, buffer released |
| WST-F-03 | I | **Create filter, HTTP 500 — `FlagCreateFailClosedIT` (EXISTING; extend).** Existing: `@MockitoBean UserRepository.findAccessRows` errors; `POST /features` → 500 problem+json, no `stackTrace`, no `down`, flag count 0. Add: `instance == "/api/v1/features"`; the body text holds no identity value; one WARN/ERROR line with request id, method, path and no token text; control: `bootstrap()` valid `POST` in the same context → 201. Add a second case for a team-only request body (`workspaceId` = P) with the same failing lookup → 500, count 0 |
| WST-F-04 | I | **Update filter, HTTP 500 — `FlagUpdateFailClosedIT` (new).** `@MockitoSpyBean` on `UserRepository` and on `FeatureFlagRepository`. (a) `findAccessRows` throws; non-bootstrap token `PUT /features/{id}` on a real flag → 500 problem+json, `instance == "/api/v1/features/{id}"`; flag `version`, name, `workspace_id` unchanged; `verifyNoInteractions` on `FeatureFlagService`. (b) profile loads normally (`tm(P: Tester@Test)` or `dr(Tester@Test)`); `findPlacementById` throws → 500, flag unchanged. (c) same lookup failure for a team-only caller with a movable body → 500, not 403. Controls: `bootstrap()` → 200 (no query); `storedAdmin` with `findPlacementById` throwing → 200 (step 3 never reads the flag); `dr(Tester@Test)` with `findPlacementById` throwing → 500 (placement is read at step 6 for direct holders) |
| WST-F-05 | I | **New managers, HTTP 500 — `WorkspaceFailClosedIT`.** `@MockitoSpyBean UserRepository.findAccessRows` throws; non-bootstrap token on `POST /workspaces`, `PUT /workspaces/{P}`, `DELETE /workspaces/{P}`, `GET /workspaces/{P}/team`, `PUT` and `DELETE` team assignment → 500 problem+json each; `count(*)` of workspaces, the P row, `ETag`, and team rows unchanged; `verifyNoInteractions` on `WorkspaceService` and `WorkspaceTeamService` (`@MockitoSpyBean`). Control: `bootstrap()` on all six → no 5xx (201, 200, 200 or 404 as the data dictates; assert `< 500` and `!= 403`) |
| WST-F-06 | I | `FlagUpdateFailClosedIT` / `WorkspaceFailClosedIT` also assert exactly one WARN/ERROR event per failed request containing request id, method and path, and none containing the injected message's secret-looking marker string (use `"leak-canary-7"` in the exception message and assert it appears in no response and no log event at WARN or above beyond the standard stack-trace-free line) |

### Buffer release (counted, not argued)

The stage 1 test `theBufferIsReleasedOnceWhenAllowedAndWhenRefused` (EXISTING) wraps one unretained Netty `ByteBuf` per case and asserts `refCnt() == 0`. It cannot detect a double release (it would throw `IllegalReferenceCountException` only if the filter released twice and the test then read the buffer), a leak on the oversize or failed-join path, or a multi-chunk body. These rows count releases.

Method (all rows, both filters; `NettyDataBufferFactory` over `UnpooledByteBufAllocator`): for every chunk `buf`, call `buf.retain()` before the filter runs, so `refCnt() == 2`. A filter that releases exactly once leaves `refCnt() == 1`; assert `1`, then release it in the test. `0` means a double release; `2` means a leak; a thrown `IllegalReferenceCountException` fails the test. An untouched body keeps `2` and its `Flux` has a subscription counter (`Flux.defer` + `AtomicInteger`) of `0`.

| ID | L | Arrange · Act → Assert |
| :-- | :-- | :-- |
| WST-B-01 | U | `FlagCreateGuardFilterTest`, body of 1 chunk unless stated. Ends at `refCnt == 1` for every chunk in: allowed (and the downstream request's body bytes equal the original; the downstream body is a fresh array, never the tracked buffer); refused env not held; refused team-of-S for P's workspace; malformed JSON; JSON array; `environmentId` missing; `workspaceId` malformed with a team-only profile; a 3-chunk body (all three chunks `== 1`); oversize 256 KB + 1 byte split over two chunks (both `== 1`; if the framework keeps one chunk, this test fails and shows the leak); body `Flux` that errors after chunk 1 (chunk 1 `== 1`). Untouched (counter `0`, `refCnt == 2`): bootstrap, stored administrator, wrong `Content-Type` (`text/plain`), unregistered caller, profile load error |
| WST-B-02 | U | `FlagUpdateGuardFilterTest`, same method. Read and released once (`== 1`): team-only caller with same-owner body, move allowed by both teams, move refused (target without a team right), `workspaceId` missing / null / numeric / non-canonical, malformed JSON, JSON array, oversize two-chunk body, 3-chunk body, body `Flux` erroring after chunk 1. Untouched (counter `0`, `refCnt == 2`): bootstrap; stored administrator; direct holder (step 7); early refusal (step 4); path id not a UUID; placement `Mono.empty()`; wrong `Content-Type`; profile or placement error |
| WST-B-03 | U | `BufferedJsonBodyTest`: the shared helper alone: `join` with limit exactly 256 KB passes; 256 KB + 1 throws and both chunks `== 1`; undecodable bytes yield an empty `Optional` and the chunk `== 1`; the replay decorator's `getBody()` yields bytes equal to the original and does not alias the tracked buffer; replay of an empty body is an empty body, not `null` |
| WST-B-04 | U | Pool balance: one dedicated `PooledByteBufAllocator` (`new PooledByteBufAllocator(false)`, not the JVM default, so no other test affects it) feeds both filters through the full outcome matrix of WST-B-01 and WST-B-02 (about 40 runs); afterwards the sum of `numActiveAllocations()` over its heap and direct arenas (`allocator.metric()`) equals `0` once the test has released its own references. The metric API names are to be confirmed at implementation |
| WST-B-05 | U | Regression guard for the extraction: the EXISTING `FlagCreateGuardFilterTest` cases, unedited except for the `AccessRow`/constructor changes in section 12, pass against `FlagCreateGuardFilter` rebuilt on `BufferedJsonBody` before any team behaviour is added (task order, section 11) |

HTTP-level buffer leaks cannot be counted from the IT side (the server owns the buffers). The ITs (WST-F-03, WST-F-04, WST-D-11) prove status and no state change only; the release counts are the unit rows above. Running the ITs with `-Dio.netty.leakDetection.level=paranoid` is a useful extra but asserts nothing and is not a test.

---

## 10. `RouteCoverageIT` reclassification (EXISTING class, UPDATE)

Today (`RouteCoverageIT`, read in full): `Route.workspace()` routes are skipped (`if (route.workspace()) continue;`), the classes are administrator-only and flag, `guarded >= 15`, and the last assertion is `assertEquals(guarded, routes.stream().filter(r -> !r.workspace()).count())`. The workspace exemption is the documented hole this change closes.

| ID | L | Change and assertions |
| :-- | :-- | :-- |
| WST-D-26 | I | Remove the `continue` and the `!r.workspace()` filter. Classes: **administrator-only** (roles, users, environments, workflows, as now); **flag** (`/features`, `/features/{id}`; `PUT /features/{id}` is now guarded by `FlagUpdateGuardFilter` with no chain rule of its own, so it must still answer 401 and 403 below); **workspace-write** (`POST /workspaces`, `DELETE /workspaces/{id}`); **workspace-edit** (`PUT /workspaces/{id}` and every write mapping under `/workspaces/{id}/team/`); and a separate list of **guarded reads** (`GET /users/**`, `GET /workspaces/{id}/team`). For every write route: no token → 401; `nouser()` with a `{}` body → 403 (so 403 precedes validation and 404); a positive control per class: `bootstrap()` with a `{}` body answers neither 401 nor 403. For every guarded read: no token → 401, `nouser()` → 403, `bootstrap()` neither. An unclassified write mapping still fails with `unclassified write route: …`. Final assertion becomes `assertEquals(guarded, routes.size())` (no exemption) and the floor `guarded >= 15` rises by the five new write routes (`POST`, `PUT`, `DELETE` on workspaces, `PUT` and `DELETE` on a team assignment) to `>= 20`; the real count is not known until measured |
| WST-D-27 | U | Anti-vacuity for the classifier: extract `classify(method, pattern)` to a package-private static in the test and assert `POST /api/v1/workspaces/{id}/team/anything` is workspace-edit, `DELETE /api/v1/workspaces/{id}` is workspace-write, `PUT /api/v1/workspaces/{id}` is workspace-edit, `POST /api/v1/other` is unclassified. A classifier that returns "classified" for everything fails this |

Note: the route list is read from `RequestMappingHandlerMapping`, so `POST`/`PUT` on `/workspaces/{id}/team` (no handler) are not enumerated; they are covered by WST-D-13 and WST-TEM-03, and `PATCH` by WST-D-19.

---

## 11. Test-per-task mapping for the tech lead

`tasks.md` does not exist yet. These are proposed task groups in dependency order; the test IDs are the stable key if the tech lead renumbers. Every task runs the full suite (conventions: harness first), so no task is done on a suite that does not run. Tests that break because workspace writes become gated (section 12) are fixed in the task that causes the break, not afterwards.

| Task (proposed) | Code | Tests to write, with pass condition |
| :-- | :-- | :-- |
| T1 Harness | `clearAll()` deletes `workspace_team_assignments`; `TeamFixtures` (`P`, `S`, `team`, `tm`, `dr`) | `TeamFixtures` self-check: `tm(P: Developer@Dev)` token has an empty `GET /users/{id}` `assignments` and a team row. Suite green |
| T2 Migration 018 | `008-create-workspace-team-assignments.yaml`, master registration | WST-D-01, WST-D-02, WST-D-03; update migration counts (section 12) |
| T3 Core rules | `TeamAssignedRole`, `AccessProfile.teamAssignments`, `AccessRules` (five new rules), `io.featurix.core.team` | WST-U-01..09, WST-D-27 not yet; UPDATE `AccessRulesTest` |
| T4 Persistence | `AccessRow.workspaceId`, union query, `FlagPlacement`/`findPlacementById`, `lockSharedById`, team repository, writer, FK recogniser | WST-D-04, D-05, D-06, D-07, D-08 |
| T5 Buffer extraction (no behaviour change) | `BufferedJsonBody`; `FlagCreateGuardFilter` rebuilt on it | WST-B-03, WST-B-05 (existing create-filter tests pass unedited, proving no behaviour change) |
| T6 Workspace gate | `AccessAuthorizer` new methods, `WorkspaceWriteAccessManager`, `WorkspaceEditAccessManager`, `SecurityConfiguration` rules | WST-U-10..13; I: WST-WSP-01..12, 26; WST-AUT-01..07, 38, 42; WST-ROL-07..09; WST-D-13, D-16, D-18, D-19, D-20; WST-F-05. Fix the section 12 workspace-write tests in this task |
| T7 Create filter, team-aware | `FlagCreateGuardFilter` reads `workspaceId`, `flagWrite(…, workspace)` | WST-AUT-21, 23, 24, 29, 30 (via TEM-25/27/29); WST-FLG-14, 15; WST-B-01, WST-F-02, WST-F-03 (extend) |
| T8 Update filter | `FlagUpdateGuardFilter`, remove `FlagUpdateAccessManager` and `AccessAuthorizer.flagUpdate`, drop the `PUT /features/{id}` chain rule | `FlagUpdateGuardFilterTest` replaces `FlagUpdateAccessManagerTest` (port its cases first, then add): WST-F-01, WST-B-02, WST-B-04; I: WST-FLG-01..10, WST-AUT-22, 25, 26, 28, WST-TEM-26, 28; WST-D-11, D-12; WST-F-04; WST-AUT-15..20 (EXISTING regression guards) |
| T9 Team API | `io.featurix.team` (core exception and rules, service, controller, mapper), `ApiExceptionHandler`/`ProblemFactory` mapping | WST-D-21, D-22, D-24, D-25; WST-TEM-01..24, 49, 50; WST-D-09 |
| T10 Team access, grants and freshness | none new (rules wired in T6) | WST-TEM-25..40, 47, 48; WST-D-14, D-15, D-17; WST-AUT-11, 39 |
| T11 Cleanup and collisions | none new (cascades are DB) | WST-TEM-41..46; WST-USR-02, 04, 07, 09; WST-WSP-24, 25 (+ EXISTING WSP-13..23, USR-01, 03, 05, 06, 08, 10..12); WST-D-10, D-23 |
| T12 Route coverage | none | WST-D-26, WST-D-27 (last, once every route exists) |
| T13 Contract docs | `docs/api/featurix.openapi.yaml` | No automated test exists for the OpenAPI file in this plan: not covered. Review by diff against the table in design "Data & Contracts" |

## 12. Existing tests that must be UPDATED (grounded in a read and grep of `server/featurix-*/src/test/java`; not run)

**Break because workspace writes become gated (assert a new answer):**
- `WorkspaceAnonymousAccessIT` `I-56` (line 22 to 28, `postAs(tokens.noRoles(), WORKSPACES, …)` asserts 201): now 403 with `application/problem+json` and workspace count unchanged. Rename to the behaviour (WST-WSP-02 / WST-AUT-10). `I-57..I-59` (no token, wrong tenant) stay.
- `AdministrationWriteAuthorizationIT` `UAC-AUT-07` `workspaceWritesStayOpen` (line 87 to 95, `postAs(cc(), "/api/v1/workspaces", body)` asserts 201): now 403 (WST-AUT-07). `UAC-AUT-08` `readsStayOpen` stays.
- Stage 1 `UAC-ROL-07` ("Roles do not restrict other APIs", a `Developer` creating a workspace → 201; I did not locate the method): becomes WST-ROL-07 (403).
- `RouteCoverageIT`: section 10.

**Replaced or changed by the flag update guard:**
- `FlagUpdateAccessManagerTest` (whole class; cases at lines 79 to 143 cover bootstrap, administrator, Edit-Flag, other environment, empty, error): deleted, each case ported into `FlagUpdateGuardFilterTest` first (T8). `findEnvironmentIdById` becomes `findPlacementById`; `AccessAuthorizer.flagUpdate` is removed.
- `AccessAuthorizerTest` and `FlagCreateGuardFilterTest`: `AccessAuthorizer` is constructed with a `FeatureFlagRepository` (`FlagCreateGuardFilterTest:49`); if `flagUpdate` is removed the constructor may lose that argument. Update every constructor call.
- `AccessRow` gains `workspaceId`. Every four-argument `new AccessRow(…)` must change, or the design keeps a four-argument convenience constructor (design is silent; prefer the convenience constructor to keep stage 1 tests untouched): `AccessAuthorizerTest` (lines 147, 156, 157, 170, 178, 187), `AdministrationAccessManagerTest` (83, 113, 115), `FlagCreateGuardFilterTest` (84, 105), and `UserAccessQueryIT` in persistence (not opened).
- `AccessRulesTest` (lines 27 and 55 build `AccessProfile`): compile-compatible through the kept two-argument constructor; add the team cases (WST-U-01..08).
- `FlagCreateFailClosedIT`: extend (WST-F-03). `AdministrationFailClosedIT`: unchanged.
- `AccessCheckOrderIT`: add the workspace and team rows (WST-AUT-34, 38, 39). `AccessLoggingIT`: add WST-D-18, WST-WSP-09.

**Run on the default `bootstrap()` client and keep passing (regression guards, listed so nobody edits them):** every `AbstractWorkspaceIT` subclass (`WorkspaceCreateIT`, `WorkspaceUpdateIT`, `WorkspaceDeleteIT`, `WorkspaceReadIT`, `WorkspaceUniquenessIT`, `WorkspaceErrorIT`, `WorkspaceConcurrencyIT`, `WorkspaceFeatureFlagDeleteIT`, `WorkspaceWorkflowCollisionIT`, `WorkspaceWorkflowRenameIT`, `GlobalUpdateIT`, `WorkspaceDatabaseRulesIT`), because `AbstractApiIT:69` sets the default header to `MockOAuth2Support.tokens().admin()`. Also `FlagWriteAuthorizationIT:28`, `FeatureFlagAnonymousAccessIT:33`, `BootstrapAccessIT:21`, `AssignmentFreshnessIT:21`, which create their workspace through that default client. `SeededTokenAccessIT:92` only reads. `WorkspaceControllerContractTest` binds the controller with no security chain and is unaffected. `WorkspaceServiceSliceTest` and `WorkspaceDeleteFeatureFlagTest` are unaffected (the service does not change) apart from WST-D-23. I confirmed these by reading the cited lines, not by running them.

**Counts that may move with a new changeset 018 (not opened; check each):** `LiquibaseMigrationIT`, `FeatureFlagMigrationIT` (`FEATURE_FLAG_CHANGESETS` rollback count), `UserMigrationIT`, `WorkspaceMigrationIT`, `RoleMigrationIT`, `FeatureFlagEnvironmentMigrationIT` — any test that rolls back "N changesets from the head" now rolls back one fewer or needs +1.

**Other suites named by the proposal, not edited here:** Playwright `tests/e2e/workspaces.spec.ts` (`request.put`/`request.delete` at lines 101, 120, 358, 372, 415, 427, 466, 475, among others) and `tests/e2e/global-workspace.spec.ts` write workspaces; which token they use was not read. They belong to the e2e-test artifact.

## 13. Order (dependency)

1. Core units: WST-U-01..09, `AccessProfileTest` (T3). 2. Persistence: WST-D-01..08 (T2, T4). 3. Buffer extraction regression: WST-B-03, WST-B-05 (T5). 4. API units: WST-U-10..13, `WorkspaceTeamServiceTest` (WST-D-21), WST-D-22, D-23, D-24, WST-F-01, F-02, WST-B-01, B-02, B-04 (T6 to T9). 5. Workspace gate ITs (T6), then flag filter ITs (T7, T8). 6. Team API ITs (T9), then team access, grants, freshness (T10), then cleanup and collisions (T11). 7. Fail-closed ITs WST-F-03..06 alongside T6 to T8. 8. `RouteCoverageIT` WST-D-26, D-27 last (T12).

## 14. Not (fully) mechanically assertable, conflicts and gaps

- **Conflict with `design.md`.** The design says the stage 1 filter's HTTP-level 500 "was only tested as throws, chain not invoked". The repository already has `FlagCreateFailClosedIT` (HTTP 500 for create) and `AdministrationFailClosedIT`. So the new HTTP 500 work is the update filter and the new managers (WST-F-04, F-05); the create case is an extension (WST-F-03). The design's "release-counting test is added for both filters" stands: the existing buffer test counts only to `0` on an unretained buffer, which is weaker than WST-B.
- **WST-TEM-21** asserts a `detail` phrase that the spec only paraphrases ("states that Admin cannot be assigned through a team"). If the owner prefers other wording, only that assertion changes.
- **WST-TEM-46, WST-D-10** assert outcomes of a race, not that it happened and not deadlock freedom. The deterministic variant uses a held row lock to force one order; the other order stays a racing loop. A user delete against a role delete over the same team rows is not tested (design: possible 40P01 → 500, unasserted).
- **WST-FLG-08 and WST-D-11** pin a behaviour change for team-only callers: a bad update body is now 403, not 400 (design Risks). The spec scenario covers only two of the nine inputs; the rest are design-derived.
- **Spec gap.** The spec has no scenario for `DELETE` of a team assignment with an unknown workspace, user or environment (only role), nor for PATCH; WST-D-09 and WST-D-19 cover them from the design and from "same path rules as adding".
- **Duplicated scenarios.** TEM-44 = WSP-24, AUT-04 = WSP-06, AUT-10 = WSP-02 and about ten more across specs share one test method each (marked `=`). If the reviewer wants one method per spec file, the cost is duplicate setup, not new coverage.
- **EXISTING rows** (about 45) rely on stage 1 tests whose display names I did not re-open. If one is missing the row is unmapped until located.
- **WST-D-20** and the `If-Match` optionality on workspace `PUT` depend on current behaviour I did not re-read; both say to record the actual answer before asserting.
- **Performance.** The extra team branch of the access query and the buffering of team-only update bodies are not timed here (perf artifact).
- **OpenAPI** (`docs/api/featurix.openapi.yaml`): no test in this plan checks it.
- I have not run any test, so no pass counts or timings exist. Seeded grants are taken from the stage 1 reading of changelog `005`, not re-read.
