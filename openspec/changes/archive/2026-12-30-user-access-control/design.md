# Design

## Context

Motivation, scope and the owner's decisions are in `proposal.md` and `interview.md` (Q1 to Q26); this document does not restate them. Current state, read from the code:

- **Authorization today** is one `SecurityWebFilterChain` in `io.featurix.security.SecurityConfiguration`. Role writes need the authority `featurix-admin` (a constant, `ADMIN_AUTHORITY`); everything else under `/api/v1/**` needs only a valid token. `RolesAuthorityConverter` turns the configured roles claim into authorities. 401 and 403 are written by `ProblemAuthenticationEntryPoint` and `ProblemAccessDeniedHandler`; the 403 reason comes from `FailureReasonMapper`, which maps every `AccessDeniedException` to `MISSING_ADMIN_ROLE`. Rules sit in the chain so a rejection precedes body binding.
- **No user entity exists.** `roles` and `role_grants` exist (changelog `005`, changesets 010 to 014). `Admin` has the fixed id `RoleRules.ADMIN_ID`, cannot be deleted or renamed, and its grants cannot be removed through the API. `Responsibility.implies()` is flat and one step (`Manage-Flag` implies `Edit-Flag` and `View-Flag`). `Role.effectiveGrants()` expands it.
- **Flags** (`feature_flags`, changeset 008) have `UNIQUE (workspace_id, name)` and no environment. `FeatureFlagController` binds `@RequestBody JsonNode` and `@PathVariable UUID` before its method runs, so a bad body or id is answered 400 before any code in the controller. `FeatureFlagService` locks workspace rows (`FOR NO KEY UPDATE`, ascending id), then checks, then saves.
- **Environment delete** is one statement; the FK `fk_workflow_steps_environment` (23503) becomes 409. `role_grants` cascades from `environments` and `roles`.
- `featurix-core` has no Spring; `featurix-persistence` holds no business rules (`standards.md`, Structure and layering).

`openspec instructions design` could not be run in this session (no shell); the template and instruction text were read from `openspec/schemas/sdlc-workflow`. The proposal's Artifact Plan lists only post-apply artifacts; it already names auth, persistence and production configuration as risk triggers with Review Depth `escalated`, so no plan amendment is needed.

## Goals / Non-Goals

**Goals:**
- Decide every write by stored data on the very next request, in the fixed order 401, 403, validation or 404, without revealing existence to non-administrators.
- Keep decisions in `featurix-core` as pure rules; keep SQL rows in persistence; keep the wiring in `featurix-api`.
- One reviewable access policy: the chain lists every guarded route, with one documented exception.
- A migration that either places every existing flag in `Dev` and finishes, or changes nothing.

**Non-Goals:**
- Caching and audit of assignment changes (Q17, deferred to future specs); teams and workspace gating (stage 2); `Approve-Propagation`; a dashboard; caller-identity audit trail.
- Changing flag evaluation, responsibilities, or role/grant rules.

## Decisions

### Decision: One `AccessAuthorizer`, thin chain managers, pure rules in core
- **Choice:** Three parts.
  - **`featurix-core`**, package `io.featurix.core.access`: `AccessProfile` (is the identity registered; its assignments as (roleId, environmentId); the explicit grants those roles hold on exactly the assigned environment) and `AccessRules` with `isAdministrator(profile)` (an assignment whose role id is `RoleRules.ADMIN_ID`) and `permits(profile, responsibility, environmentId)` (explicit grant equals the responsibility or implies it through `Responsibility.implies()`), and `permitsOnAnyEnvironment(profile, responsibility)` (same test, any assigned environment). `mayReadUsers(profile)` is `isAdministrator || permitsOnAnyEnvironment(MANAGE_WORKSPACE)`: decided by grant, never by role name, so a renamed `Manager` still reads (Q22; "Manager" means holding `Manage-Workspace`, confirmed Q24). Results are `AccessDecision` (allowed, or denied with a `DenialReason`: `NOT_AN_ADMINISTRATOR`, `USER_NOT_REGISTERED`, `MISSING_GRANT`). No Spring.
  - **`featurix-persistence`**: a query that returns raw rows for one identity (Decision "Per-request lookup"). No rule in it.
  - **`featurix-api`**, `io.featurix.security`: `AccessAuthorizer` (concrete, no interface; the only caller of the query) turns a token into a decision: bootstrap check, identity claim, profile load, core rules. Three thin `ReactiveAuthorizationManager`s call it from the chain: `AdministrationAccessManager`, `UserReadAccessManager` and `FlagUpdateAccessManager`.
- **Chain rules, first match wins:**
  1. `GET /actuator/health` open.
  2. POST/PUT/DELETE on `/api/v1/roles/**`, `/api/v1/users/**`, `/api/v1/environments/**`, `/api/v1/workflows/**`: `AdministrationAccessManager`.
  3. GET on `/api/v1/users/**` (list, one user, a user's assignments): `UserReadAccessManager`. Bootstrap token, allow with no query; otherwise load the profile; unregistered, deny `USER_NOT_REGISTERED`; `mayReadUsers`, allow; else deny `MISSING_GRANT`. It runs in the chain, so a forbidden caller gets 403 for an unknown user id too (spec "Forbidden user read beats not-found"), and a client-credentials token with no matching user is always 403.
  4. `PUT /api/v1/features/{id}`: `FlagUpdateAccessManager`.
  5. Everything else under `/api/v1/**`: authenticated only. This covers every other GET (roles, flags, environments, workflows, workspaces stay open to any valid token), workspace writes (still open, Q12), `DELETE /features/{id}` (405 as today) and `POST /api/v1/features`, which is authenticated by the chain and then guarded by the filter below.
- **The one body-dependent rule: `POST /api/v1/features` is guarded by `FlagCreateGuardFilter` (Q27, Option B),** a `WebFilter` registered in the security chain after the authorization step (`addFilterAfter(..., SecurityWebFiltersOrder.AUTHORIZATION)`), matching only `POST /api/v1/features`. It runs after the 401 and before routing, so nothing is bound or decoded first. Order:
  1. Bootstrap token or stored administrator (profile load): pass the request on **without reading the body**; the admin's body errors then surface as today's 400s from the codec and handlers.
  2. Anyone else: if `Content-Type` is not `application/json`, deny. Otherwise buffer the body with `DataBufferUtils.join(body, 256 KB)`, the existing `spring.codec.max-in-memory-size`. A body over the limit is **denied 403** for a non-administrator (chosen: they never learn anything about the body, and the filter does not have to replay a half-read stream); an administrator is never buffered, so the existing codec path (413) is unchanged.
  3. Parse leniently with the application `JsonMapper` into a tree and read `environmentId` only: it must be a text value that is a UUID. Anything undecodable (malformed JSON, empty body, no body, not an object), or `environmentId` missing, null, not a UUID, or an environment on which the caller does not hold `Manage-Flag`, is denied. An environment that does not exist needs no lookup: the caller holds no grant on it.
  4. Allowed: replay the buffered bytes through a `ServerHttpRequestDecorator` whose `getBody()` returns them, so the controller keeps its plain `@RequestBody JsonNode` and is unchanged. Buffers are released on deny and on a failed parse; on allow the decoder releases them.
  5. Denial reasons are the chain's: unregistered `USER_NOT_REGISTERED`, otherwise `MISSING_GRANT`. The filter stores the reason in the same exchange attribute and calls `ProblemAccessDeniedHandler.handle` itself, so the 403 problem and the WARN line are identical to the chain's. It does not throw, so no new exception type and no `ApiExceptionHandler` mapping exist: **`WriteForbiddenException` is dropped from the design.**
- **Rationale:** The chain keeps the "reject before binding" property that enable-jwt-auth chose over method security; the filter extends it to the one rule that needs the body. The spike (see Spike results) showed the alternative, `@RequestBody Mono<JsonNode>` in the controller, still lets the codec reject a wrong `Content-Type` with 400 before the method runs, so a non-administrator would get 400 where the spec requires 403. Core rules are unit-testable with no mocks. The persistence query returns facts, core decides, so layering holds.
- **Alternatives considered:**
  - *`@PreAuthorize`/method security:* runs after body and path binding, so a non-admin with a bad body gets 400 (enable-jwt-auth already rejected it).
  - *A controller guard with `@RequestBody Mono<JsonNode>` (the first design):* rejected by the spike: a `text/plain` body is answered 400 `unsupported-media-type` before the handler runs, in either form of the argument (Q27). *A buffering `WebFilter`* was first rejected for parsing twice and owning buffer release; it is now chosen because it is the only form that decides before the codec, and the cost is one route and a body parsed twice only for non-administrators.
  - *Authorize inside `FeatureFlagService`:* the controller has already bound and decoded; malformed JSON would answer 400 first.
  - *Default-deny for every unlisted write (`PATCH`, unknown paths):* would turn today's 404 and 405 for a valid token into 403 and break workspace writes. Instead a route-coverage test lists every write mapping and fails on an unclassified one (see Risks).
  - *An `Authorizer` interface with implementations per resource:* one caller, one implementation (role rule 6).

### Decision: Per-request lookup, no cache, one seam
- **Choice:** For a non-bootstrap caller `AccessAuthorizer` reads the identity claim and runs one statement, `findAccessRows(identity)`: `users` left-joined to `user_role_assignments`, left-joined to `role_grants` on `(role_id, environment_id)` of the assignment, `WHERE users.identity = :identity` (exact equality, deterministic collation, so case matters). Rows carry `user_id`, `role_id`, `environment_id`, `responsibility`, all nullable below `user_id`. Zero rows: unregistered. A row with null `role_id`: registered, no assignments. A row with `role_id` and null `responsibility`: assigned but the role holds nothing there (still counts for the Admin test). Implications are expanded in core, not SQL (as platform.md "Role implication logic").
- **Cost:** reads cost nothing except `/api/v1/users/**` reads, which now cost the same one statement as a guarded write; a bootstrap token costs nothing (the roles claim is already in the authorities); one indexed statement for any other guarded write or user read (`ux_users_identity`, the assignment primary key), plus one more for a flag update by a registered non-administrator who holds an `Edit-Flag`-capable grant somewhere (stored flag environment). Rows per call are bounded by assignments times eight responsibilities. No figure is measured; the performance-test artifact sets the baseline and any target stays PROPOSED until it runs.
- **Freshness:** the decision reads committed rows, so a change that has returned decides the next request ("Assignment changes apply to the next request"). A request already past its check when a revocation commits may finish; the spec only constrains later requests.
- **Seam for a future cache:** `AccessAuthorizer.loadProfile(identity)` is the only call site of `findAccessRows`. A cache wraps that method. It would have to be invalidated by writes to users, assignments, `role_grants`, roles (delete cascade), environments (delete cascade), and across instances; that cost is why it is deferred to its own spec (Q17).
- **Alternatives considered:** *Cache with a short TTL:* breaks "next request" without cross-instance invalidation. *Put roles into the token at login:* breaks the same requirement and makes the IdP the source of truth, against Q2. *Load all users at start-up:* stale, and memory grows with the registry.

### Decision: Resolve a flag update against the stored flag's environment without revealing existence
- **Choice:** `FlagUpdateAccessManager` order, stopping at the first answer: (1) bootstrap token, allow, no query; (2) load the profile; unregistered, deny `USER_NOT_REGISTERED`; (3) stored administrator, allow without looking up the flag (an unknown flag then gets its normal 404 from the service); (4) if no assignment holds `Edit-Flag` (directly or through `Manage-Flag`) on any environment, deny `MISSING_GRANT` without touching `feature_flags`; (5) otherwise read the flag's environment (`SELECT environment_id FROM feature_flags WHERE id = :id`, a persistence projection, no rule); a missing flag, a path id that is not a UUID, or an environment the caller does not hold `Edit-Flag` on, all deny `MISSING_GRANT`. A non-administrator therefore sees the same 403 for an unknown flag, a malformed id, a flag elsewhere, and a flag with no grant.
- **Rationale:** the environment is immutable after create (feature-flags spec), so the checked environment cannot change between the check and the write. Step 4 means most callers never cause a flag lookup, and a caller without any edit right cannot probe ids.
- **Alternatives considered:** *Check the environment named in the body:* a caller could name an environment they hold and edit a flag elsewhere. *Check after the service's 404:* reveals existence. *Always look the flag up first:* an extra query for every caller and a timing difference between known and unknown ids for non-holders.

### Decision: Effective rights and the administrator
- **Choice:** An assignment contributes only the role's explicit grants on the assigned environment, plus their one-step implications; assignments are unioned. `permits` for create needs `Manage-Flag`; for update `Edit-Flag`, which `Manage-Flag` satisfies. A role's grant on another environment never counts, because the access query joins grants on the assignment's own environment. An administrator is: a token whose roles claim (named by `featurix.security.roles-claim`) contains the bootstrap role value, exactly, or a registered user with an assignment of `Admin` on at least one environment (accepted, Q21; confirmed Q25: `Admin` is organization-wide, not specific to an environment or workspace, so one `Admin` assignment makes a user an administrator everywhere. The assignment still carries an environment because that is the table's shape; for `Admin` it has no narrowing effect, and `isAdministrator` ignores the environment). The bootstrap check precedes and bypasses stored data, so stored rows can never reduce it. A stored administrator may write flags on any environment, even one the `Admin` role holds no grant on (a new environment has no `Admin` grants, so the test is the role id, not the grants). The user body's `effectiveGrants` come from the same rule, computed in core from joined rows with names (a `User` record beside `Role`).
- **Rationale:** one rule serves authorization and display; role id, not name, is the test because `Admin`'s id is fixed and its name is guarded.
- **Alternatives considered:** *Compute grants in SQL:* rules in persistence (rejected for roles already). *Administrator = holds every responsibility:* a role edited to have everything would become an administrator. *Stored-admin-only after the first admin exists:* contradicts "bootstrap acts as Admin always" (Q7 default).

### Decision: Data model and migrations
- **Choice:** Two changelog files after `005`, numbering continuing from changeset 014:
  - `006-create-users.yaml`
    - `015-create-users`: `users(id uuid PK, identity varchar(255) NOT NULL, created_at, updated_at timestamptz)`; unique `ux_users_identity`; CHECK `ck_users_identity` (not blank). No `version`: the user API has no ETag (see API).
    - `016-create-user-role-assignments`: `user_role_assignments(user_id, role_id, environment_id)`, PK of all three, FKs `fk_user_role_assignments_user`, `_role`, `_environment` each `ON DELETE CASCADE`, indexes on `role_id` and `environment_id` (cascade scans and the Admin test). Rollback of 016 then 015 drops both tables and every assignment.
  - `007-feature-flag-environment.yaml`, one changeset `017-place-feature-flags-in-environments`, atomic because PostgreSQL DDL is transactional:
    1. Precondition `HALT`: the seeded `Dev` (pinned id `01a2afa5-ac00-7000-9573-f3341b7b3b4e`, by id never name) exists, **or no flag exists** (accepted, Q19: an empty install is never blocked; the check is that no flag lacks a `Dev` to go to). Message names `Dev` and says nothing was changed.
    2. Add `environment_id uuid` nullable; `UPDATE feature_flags SET environment_id = <Dev>`; set `NOT NULL`.
    3. FK `fk_feature_flags_environment` to `environments`, `NO ACTION` (a delete of a used environment is refused, 23503, recognised like the workflow FK); index `ix_feature_flags_environment`.
    4. Drop `ux_feature_flags_workspace_name`; add `UNIQUE (workspace_id, environment_id, name)` as `ux_feature_flags_workspace_env_name`. The old key is weaker than the new one, so the data cannot violate it.
    - `version`, `created_at`, `updated_at` and other columns are untouched, so `ETag` is unchanged (spec "placed in Dev").
- **Rollback of 017:** drop the new key, restore the old one, drop FK, index and column. Restoring `(workspace_id, name)` fails if the same name now exists in two environments of one workspace; PostgreSQL then rolls the changeset back and nothing changes, and the operator must resolve the duplicates. Dropping the column discards each flag's environment.
- **Rationale:** the FK `NO ACTION` for flags matches the existing workflow and workspace refusal pattern, so "delete refusal removes nothing" holds for the new cascades too (a failed statement aborts its cascades). Assignment FKs cascade so deletion needs no service code, as for grants.
- **Alternatives considered:** *Nullable `environment_id` for legacy flags:* leaves an unspecified "no environment" state. *Backfill in application code at start-up:* race with writes, not atomic. *Several changesets:* a failure after the `UPDATE` would leave a half-migrated table unless every step is guarded. *`ON DELETE CASCADE` from environments to flags:* silently destroys flags; the spec refuses with 409. *Assignment rows named by role/environment name:* names change; ids are stable (spec "Renaming shows the new name").

### Decision: Configuration and start-up validation
- **Choice:** `SecurityProperties` (`featurix.security.*`) gains `identityClaim` (`@NotBlank`, no default, `FEATURIX_SECURITY_IDENTITY_CLAIM` through relaxed binding) and `bootstrapRole` (blank or absent becomes `featurix-admin`, like the claim-name defaults). The existing roles claim stays. `SecurityConfiguration.ADMIN_AUTHORITY` is removed; the managers compare against `properties.bootstrapRole()`. A missing identity claim fails binding at start-up with a message that names `featurix.security.identity-claim`, before any request is served, and no fallback claim is consulted. Dev values live only in `application-local.yml`, compose and test configuration, never in `application.yml` (as enable-jwt-auth did for issuer, audience and tenant).
- **Matching:** `AccessAuthorizer` reads `jwt.getClaim(identityClaim)`; anything other than a non-blank `String` (absent, array, number) is unregistered and no query runs. No other claim is read.
- **Alternatives considered:** *Default `sub`:* rejected by the owner (Q14). *A runtime-editable setting in the database:* a second place to attack the identity mapping and a circular bootstrap. *Allow disabling the bootstrap role:* not specified; break-glass is the point (Q7).

### Decision: Concurrency of assignment writes against deletes
- **Choice:**
  - *Add assignment*, one transaction: lock the user row `FOR NO KEY UPDATE` (absent: 404); lock the role row `FOR KEY SHARE` (absent: 404); lock the environment row `FOR KEY SHARE` via `lockAllByIdIn` (absent: 404); `INSERT ... ON CONFLICT DO NOTHING`; if one row was written, set `users.updated_at`; return the joined read. Role before environment matches the existing grant-add order. A violation of any of the three assignment FKs (23503, recognised by a new `AssignmentForeignKey` through the shared `ForeignKeyViolation`) is mapped to 404 as a backstop.
  - *Remove assignment:* lock the user row, `DELETE` the row, touch `updated_at` only if a row went. Unknown user, role or environment are 404, checked before the delete (Q20, as for add); only a not-held assignment of existing parents is an idempotent 200. The role and environment existence checks take `FOR KEY SHARE` like add, so a collision with a role or environment delete ends 200 or 404.
  - *Role, environment and user delete* stay single statements; the cascade removes assignments in the same statement. A role delete waits for a concurrent add's `KEY SHARE` and then cascades the new row away (add returned 200, delete 204, no assignment left); a delete that committed first makes the add's lock find nothing (404). No path takes assignment rows before a parent row, so no wait cycle: reasoned from lock modes, not measured. Integration tests assert the allowed outcomes (200 or 404, delete 204, never 5xx) as `RoleEnvironmentCollisionIT` does for grants; that shows outcomes, not deadlock freedom.
  - *Registration race:* the unique key refuses the second insert; `DuplicateKeyException` becomes 409.
  - *Environment delete refused* (workflow or flag still uses it) aborts the statement, so grants and assignments stay (spec "Delete refusal keeps role grants and user assignments").
- **Alternatives considered:** *`SERIALIZABLE`:* retries and 40001 to handle; the locks already give the outcomes. *Application-level delete of assignments before the parent delete:* a window for a new row and non-atomic. *Advisory locks:* do not cover the FK checks.

### Decision: Flag environment inside the existing flag flow
- **Choice:** Core `FeatureFlag` gains `environmentId`; request parsing adds `environmentId` (required, UUID; `environment` rejected as an unknown property). Create: after the workspace locks and the unknown-workspace check, lock the environment row (`lockAllByIdIn`, `FOR KEY SHARE`); absent gives 400 `UNKNOWN_ENVIRONMENT`; then sharing rules, then name clash (spec precedence). A violation of `fk_feature_flags_environment` is mapped to the same 400 as a backstop. Update: after the stale `If-Match` check, a differing `environmentId` gives 400 `ENVIRONMENT_IMMUTABLE`, before workspace checks; so an update naming a different environment is always reported as immutability, never as unknown (accepted, Q23). A non-administrator's bad or missing `environmentId` on create is 403 (accepted, Q23; see the guard above). The visible-name query and the owned-name key both add the environment. The read queries join `environments` for `environment {id, name}`, so a rename shows with no flag write. Names in 409 texts: `FeatureFlagService.namesUsingWorkspace` returns `NAME (Environment)`; a new `namesUsingEnvironment` returns `NAME (Workspace)`; `EnvironmentInUseException` carries both the workflow and the flag names, and `EnvironmentService.delete` recognises either FK and retries (10 times, then the generic 409) when neither name list finds a blocker.
- **Alternatives considered:** *Skip the environment lock and rely on the FK:* works, but the lock gives a clean 400 and matches the workflow-save pattern. *Check environments in the controller:* controllers hold no rules.

### Decision: API surface for users, and no ETag
- **Choice:** `io.featurix.user` in api (`UserController`, `UserService`, request/response models, MapStruct mapper, as for roles) and persistence (`UserEntity`, `UserRepository`, `AssignmentWriter`). `POST /api/v1/users` takes a `UserRequest` with `identity` only; the strict codec rejects `assignments` and unknown properties with an `errors` entry for the field, as `RoleRequest` does for `grants`. Identity limits (not blank, at most 255) live once in core `UserRules`, mirrored by `ck_users_identity`. Responses carry no `ETag`; `If-Match` is not read on any `/users` route, because the users spec defines no version and `updatedAt` only. Idempotent add and remove return 200 with the unchanged body.
- **Alternatives considered:** *A version column and ETag for users:* not in the specs; speculative. *Accept `If-Match` and ignore failures:* a header that appears to protect and does not.

### Decision: Denial reasons and logging
- **Choice:** `FailureReason` replaces `MISSING_ADMIN_ROLE` with `NOT_AN_ADMINISTRATOR` ("not an administrator"), `USER_NOT_REGISTERED` ("user not registered") and `MISSING_GRANT` ("missing grant"); the closed set stays closed. Chain denials store the `DenialReason` in an exchange attribute that `ProblemAccessDeniedHandler` reads (exception types alone cannot carry it); the create filter sets the same attribute and calls the same handler, so the line is identical. Administration routes always log "not an administrator"; flag writes and user reads log "user not registered" or "missing grant". Each line has request id, method, path and reason; never the token, never the identity value (not PII, Q26; left out as a least-exposure choice, and a log line needs only the request id and reason).
- **Alternatives considered:** *A subclass of `AccessDeniedException` carrying the reason:* depends on how the authorization filter wraps manager results, unverified. *Logging the identity for supportability:* not forbidden (the identity is not PII), but it adds exposure for no gain; the request id already finds the request.

### Decision: Every manager and the filter fail closed (Q27)
- **Choice:** `AdministrationAccessManager`, `UserReadAccessManager`, `FlagUpdateAccessManager` and `FlagCreateGuardFilter` each end in an explicit decision: allow or deny with a `DenialReason`. Each pipeline finishes with `defaultIfEmpty(deny)` (for a manager, an explicit denied `AuthorizationDecision` with the reason attribute set), so an empty result can never reach the framework. A repository error (profile load, flag environment read) is not caught into an allow: it propagates, the request is answered 500 `application/problem+json` through `ProblemFactory.internalServerError` (no stack trace, WARN/ERROR line with request id, no token or identity), and the write is not performed. Failures inside the filter are handled the same way and its buffers are released.
- **Rationale:** the spike showed a manager that returns `Mono.empty()` allows the request (200) and a manager error is an unhandled 500; for an authorization step an empty or failed lookup must mean "not allowed" or "cannot decide", never "allowed".
- **Alternatives considered:** *Treat a lookup error as deny (403):* hides outages as permission problems and misleads clients that would stop retrying. *Rely on the framework default for empty:* it allows (spike). *A shared base class that enforces the default:* three managers and one filter; one small helper that applies `defaultIfEmpty` suffices.
- **Test requirement:** each manager and the filter has a unit test where the collaborator returns empty (deny, reason set), one where it errors (error propagates, 5xx, no allow, controller and service not reached), and the route-coverage test asserts no guarded route can be allowed by an empty decision.

## Structure

```mermaid
flowchart TD
    Req([Request with bearer token]) --> Chain["SecurityWebFilterChain<br/>token check, 401"]
    Chain -->|"writes on roles, users, environments, workflows"| AdminMgr["AdministrationAccessManager"]
    Chain -->|"PUT features by id"| FlagMgr["FlagUpdateAccessManager"]
    Chain -->|"GET users"| UserMgr["UserReadAccessManager"]
    Chain -->|"POST features"| CreateFilter["FlagCreateGuardFilter<br/>buffers body, 256 KB bound"]
    Chain -->|"other reads, workspace writes"| Ctl["Controllers"]
    CreateFilter -->|"allowed: body replayed"| Ctl
    AdminMgr --> Auth["AccessAuthorizer<br/>featurix-api security"]
    UserMgr --> Auth
    FlagMgr --> Auth
    CreateFilter --> Auth
    Auth -->|"bootstrap role in roles claim: allow, no query"| Allow([allowed])
    Auth -->|"identity claim, one statement"| Repo["UserRepository.findAccessRows<br/>featurix-persistence"]
    Auth -->|"flag update, stored environment"| FlagRepo["FeatureFlagRepository<br/>environment by id"]
    Auth -->|"profile and request facts"| Rules["AccessRules<br/>featurix-core, no Spring"]
    Rules --> Allow
    Rules -->|"denied with reason"| Deny([403 problem, reason logged])
    Allow --> Svc["Services: validation, 404, write"]
    classDef newc stroke-dasharray:5 5,stroke:#888,fill:#fafafa;
    class AdminMgr,UserMgr,FlagMgr,CreateFilter,Auth,Repo,Rules newc;
```

Dashed boxes are NEW in this change (none is built yet); `SecurityWebFilterChain`, the controllers, services and `FeatureFlagRepository` exist and are modified.

Module touch list:
- **featurix-core:** `io.featurix.core.access` (`AccessProfile`, `AccessRules`, `AccessDecision`, `DenialReason`); `io.featurix.core.user` (`User`, `UserAssignment`, `UserRules`, `UserNotFoundException`, `DuplicateUserIdentityException`); `FeatureFlag` plus `UnknownFeatureFlagEnvironmentException` and `FeatureFlagEnvironmentChangeException`; `EnvironmentInUseException` carries flag names.
- **featurix-persistence:** the user and assignment entity, repository and writer; `FeatureFlagRepository` queries (environment filter, joins, name lists, environment by id); `FeatureFlagEnvironmentForeignKey`, `AssignmentForeignKey`; changelogs 006 and 007.
- **featurix-api:** security package changes above; `UserController` and service; `FlagCreateGuardFilter` (the flag controller keeps its `@RequestBody JsonNode`), flag service, DTOs and mapper; `EnvironmentService.delete`; `WorkspaceService` message text; `ApiExceptionHandler` mappings; `docs/api/featurix.openapi.yaml`.
- **Layering check:** `featurix-api` calls core and persistence; persistence imports nothing from api; core imports nothing from Spring or persistence. `EnvironmentService` depends on `FeatureFlagService` and `WorkflowService`; `FeatureFlagService` does not depend on `EnvironmentService`, so there is no cycle.

## Data & Contracts

**Tables (new):** as in "Data model and migrations". **Changed:** `feature_flags` (`environment_id` NOT NULL, FK, new unique key, index).

| Route | Method | Result |
| :-- | :-- | :-- |
| `/api/v1/users` | POST | 201, `Location`, user body; 400 (identity rules, `assignments` or unknown property), 409 duplicate identity |
| `/api/v1/users` | GET | Administrator or `Manage-Workspace` on any environment, else 403; 200 array ordered by `lower(identity)`, then id; no paging |
| `/api/v1/users/{userId}` | GET / DELETE | GET as the list (403 before 404); DELETE administrator only; 200 body / 204 and cascade; 400 malformed id, 404 |
| `/api/v1/users/{userId}/assignments` | GET | Same read rule; 200 array in the body's `assignments` order; 404 |
| `/api/v1/users/{userId}/assignments/{roleId}/environments/{environmentId}` | PUT / DELETE | 200 user body, idempotent; 400 malformed id, 404 unknown user, role or environment |

User body: `id`, `identity`, `assignments` (`role`, `environment`, each `{id, name}`), `effectiveGrants` (`responsibility`, `environment`), `createdAt`, `updatedAt`. One joined statement reads user, assignments, current names and grants, so a body is one snapshot (as role reads). Flag body gains `environment {id, name}`; flag create/update request gains required `environmentId`. All statuses 401 and 403 precede these (fixed order).

## Risks / Trade-offs

- **Privilege escalation through the identity mapping:** a token whose identity claim a user can edit (a display name, an unverified email) could impersonate a registered administrator. -> Document that the claim must be immutable and unique per tenant (`oid`, `sub`); matching is exact, never fuzzy; the issuer, audience and tenant validators already bound the token source. The real IdP is still unconfirmed (config.yaml OPEN), so production stays blocked until the claim is chosen.
- **Privilege escalation inside Featurix:** every administration write needs an administrator (chain rule 2), and role and grant edits are administration. A stored administrator can grant `Admin` to anyone: accepted, it is what administrator means. `Admin` on one environment is global administrator (accepted, Q21); an operator assigning it casually grants everything. -> The rule is explicit in the specs; the user body shows the assignment, so it is visible to those who may read users.
- **A new write route left unguarded** (especially `POST /features`, which relies on the filter, not a chain manager). -> A route-coverage test enumerates every write mapping and fails on one not classified as administrator-only, flag-update, flag-create (filter), or workspace (open); a contract test per write route asserts 401 and 403.
- **Lock-out:** removing the last stored administrator, or deleting an environment that holds the only `Admin` assignments, leaves no stored admin. -> Bootstrap always works (Q7); it needs a token carrying the configured role, so the IdP must be able to issue one. If the bootstrap value or claim is misconfigured at the same time, nobody can administer: deploy checks in Migration Plan.
- **Bootstrap is permanent break-glass:** anyone who can mint a token with the role value is a full administrator, and the default `featurix-admin` is public. -> The value is configuration; the IdP restricts who gets the app role; no audit trail exists yet (deferred, Q17), so use of it is only visible in request logs.
- **Breaking flag contract:** old clients that omit `environmentId` get 400; writers of flags, environments and workflows get 403 until assigned. -> Documented in the OpenAPI file and the proposal; the dashboard and SDK are not built; test suites that send admin-style tokens must send the bootstrap token or an assigned user (proposal Impact).
- **Existing data:** flags go to `Dev` although their real environment is unknown (provisional). -> Atomic migration, placement is reversible only by editing flags (environment is immutable by API), so confirm `Dev` is right for the deployed data before release (a deploy-time check; the placement itself is the spec's rule).
- **Buffering filter on `POST /features`:** non-administrators' bodies are buffered (at most 256 KB) and parsed twice; a decorator or release mistake could leak buffers or deliver an empty body to the controller. An administrator's request is never buffered, so their error statuses are unchanged. -> Contract tests for an administrator and a non-administrator on each failure kind (valid, malformed JSON, `text/plain`, empty, no body, over 256 KB): the administrator keeps today's 400/413, the non-administrator always gets 403; a test that an allowed request reaches the controller with the identical body; a buffer-release check. Also verify that the principal is available to a filter placed after `AUTHORIZATION`.
- **Identity disclosure (resolved by Q22):** user reads are limited to administrators and holders of `Manage-Workspace`, so client-credentials and other tokens get 403. Remaining exposure: every `Manage-Workspace` holder sees all identities. The identity is not PII (Q26) and the Manager reading is confirmed (Q24), so this is a deliberate access choice, not a privacy risk. -> The test is by grant, not role name, and an administrator who wants a narrower audience removes `Manage-Workspace` from the role.
- **Extra query per guarded write and unmeasured latency.** -> Baseline in performance-test; the cache seam exists.
- **Lock order reasoned, not measured.** -> Collision tests assert outcomes only; stated, not claimed as proof.

## Migration Plan

1. Take a database backup or snapshot (production data; the flag migration drops a constraint).
2. Set `FEATURIX_SECURITY_IDENTITY_CLAIM` in every environment (compose, local, test and production configuration); optionally `featurix.security.bootstrap-role`. Without the identity claim the API refuses to start.
3. Deploy with no rolling overlap: an older instance would write flags without `environment_id` and fail on the new NOT NULL, and cannot map the new FK. Liquibase runs 015 to 017 at start-up under its lock; 017 either completes or changes nothing.
4. Smoke checks: `GET /actuator/health` is 200; a bootstrap token registers the first administrator (`POST /api/v1/users`, then assign `Admin`); an existing flag reads with `environment` `Dev`.
5. Tell callers: flag writers add `environmentId`; environment, workflow and flag writers need an assignment or the bootstrap token.

Rollback: revert the application image and run Liquibase rollback of 017, then 016 and 015 (or restore the backup). Rolling the image back without the database rollback leaves an old app writing into a NOT NULL column. Rollback of 017 may stop on duplicate names across environments (see Decisions); rollback of 015/016 deletes every user and assignment; no other table is affected.

## Open Questions

Resolved by the owner and moved into Decisions: backfill precondition (Q19), assignment removal with an unknown role or environment (Q20), `Admin` scope (Q21, Q25), user-registry reads and the Manager reading (Q22, Q24), flag create/update environment choices (Q23), identity not PII (Q26).

1. **Expected user count** (deferrable): decides whether the unpaged user list needs attention; nothing built depends on it.

## Spike results

Apply-phase spike for tasks 1.1 and 1.2, recorded in `interview.md` Q27. Spring Security 7.2.1, a throwaway test, since deleted. Observed:

- **(a)** A denial reason stored as an exchange attribute by a `ReactiveAuthorizationManager` is readable in the access-denied handler (same exchange, `AccessDeniedException`). The reason-attribute approach holds.
- **(b)** A missing token gives 401 from the entry point before any manager runs.
- **(c)** A manager that returns `Mono.empty()` allows the request (200): fail-open. A manager that errors gives an unhandled 500. (Basis of the fail-closed decision.)
- **Body binding:** `@RequestBody Mono<JsonNode>` runs the handler before decoding and leaves administrator outcomes for malformed JSON, empty body and no body unchanged (same status and problem type). A wrong `Content-Type` (`text/plain`) is rejected 400 `unsupported-media-type` before the controller method runs, in both forms, so a non-administrator would get 400, not 403. (Basis of Option B.)

| Request | Plain `@RequestBody JsonNode` | `@RequestBody Mono<JsonNode>` |
| :-- | :-- | :-- |
| Valid JSON | Handler runs with the body (not a failure kind; not separately recorded) | Same |
| Malformed JSON | 400 `malformed-request`; handler not run | 400 `malformed-request`; handler ran, body never delivered |
| `text/plain` | 400 `unsupported-media-type`; handler not run | 400 `unsupported-media-type`; handler not run |
| Empty body | 400 `validation-failed`; handler not run | 400 `validation-failed`; handler ran, body never delivered |
| No body | 400 `malformed-request`; handler not run | 400 `malformed-request`; handler ran, body never delivered |

Not covered by the spike, to verify when building: the principal is available to a filter placed after `AUTHORIZATION`; the 500 problem body for a manager or filter error; buffer release in the replay decorator.

### Filter checks (task 1.2), recorded at apply time

Observed on the real chain through `FlagCreateGuardFilterTest`, `FlagWriteAuthorizationIT`, `AccessCheckOrderIT` and `AdministrationFailClosedIT`, not a separate throwaway test:

- **(a)** The `Authentication` with the JWT is available to a `WebFilter` registered with `addFilterAfter(..., SecurityWebFiltersOrder.AUTHORIZATION)` (`ReactiveSecurityContextHolder`). A missing token is answered 401 before the filter runs (UAC-AUT-24). Finding: the filter's own `Mono<Void>` completes empty after a denial, so "no authentication" is told apart with `Optional` before the guard runs, not with `switchIfEmpty`.
- **(b)** A failed lookup in the filter or a manager surfaces as `AccessCheckFailedException`, answered 500 problem+json by `AccessCheckFailureHandler` (manager path asserted by `AdministrationFailClosedIT`; filter path asserted only as "throws, chain not invoked, status unset" in `FlagCreateGuardFilterTest`, with no HTTP-level 500 test for the filter).
- **(c)** Buffer release: `bytesOf` releases the joined buffer in a `finally`, and the replayed body is a fresh wrapped array (nothing to release). "Released exactly once" is argued from the code and the `DataBufferUtils.join` overflow contract; no test counts releases.
