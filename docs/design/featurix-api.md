# featurix-api — Spring WebFlux REST API

Path: `server/featurix-api`. Depends on `featurix-core` and `featurix-persistence`. Entry point
`io.featurix.FeaturixApiApplication`; the only runnable module.

## Interfaces

Contract: `docs/api/featurix.openapi.yaml` (`bearerAuth` scheme, reusable 401 and 403 responses).

Every `/api/v1/**` route below requires a valid bearer token (401 `application/problem+json` with `WWW-Authenticate: Bearer` otherwise). Since user-access-control, stored roles decide writes (403 `application/problem+json` otherwise): POST, PUT and DELETE on roles (incl. grant routes), users (incl. assignments), environments and workflows need an administrator; GET on `/api/v1/users/**` needs an administrator or `Manage-Workspace` on any environment; flag create needs `Manage-Flag` and flag update `Edit-Flag` or `Manage-Flag` on the flag's environment; workspace writes and all other reads need only a valid token. Security checks run before body binding and lookup, so 401 and 403 precede every status listed per route. The per-route statuses below do not repeat them.

| Endpoint | Method | Contract | Status |
| :-- | :-- | :-- | :-- |
| `/actuator/health` | GET | Open, no token; 200 `{"status":"UP"}` (503 `DOWN`); no details; the only open route | live |
| any other actuator path, unknown path | any | 401 without a token; with a valid token the normal 404 or 405 | live |
| `/v3/api-docs` | GET | Not served (no springdoc): 401 without a token, 404 with one | not offered |

| Endpoint | Method | Contract | Status |
| :-- | :-- | :-- | :-- |
| `/api/v1/environments` | GET | 200 array ordered by name | live |
| `/api/v1/environments` | POST | 201 with `Location`, `ETag`; 400, 409 | live |
| `/api/v1/environments/{environmentId}` | GET | 200 with `ETag`; 400, 404 | live |
| `/api/v1/environments/{environmentId}` | PUT | Optional `If-Match`; 200 with `ETag`; 400, 404, 409, 412 | live |
| `/api/v1/environments/{environmentId}` | DELETE | Optional `If-Match`; 204; 400, 404, 409 (in use by a workflow or a feature flag; names `NAME (Workspace)`), 412 | live |
| `/api/v1/workflows` | GET | 200 array ordered by name, no paging | live |
| `/api/v1/workflows` | POST | 201 with `Location`, `ETag`; 400, 409 | live |
| `/api/v1/workflows/{workflowId}` | GET | 200 with `ETag`; 400, 404 | live |
| `/api/v1/workflows/{workflowId}` | PUT | Optional `If-Match`; 200 with `ETag`; 400, 404, 409, 412 | live |
| `/api/v1/workflows/{workflowId}` | DELETE | Optional `If-Match`; 204; 400, 404, 409 (`workflow-in-use` while a workspace uses it as default; concurrent update conflict), 412 | live |
| `/api/v1/workspaces` | GET | 200 array ordered by name ignoring case, no paging | live |
| `/api/v1/workspaces` | POST | 201 with `Location`, `ETag`; 400 (incl. `UNKNOWN_WORKFLOW`), 409 (reserved name, duplicate) | live |
| `/api/v1/workspaces/{workspaceId}` | GET | 200 with `ETag`; 400, 404 | live |
| `/api/v1/workspaces/{workspaceId}` | PUT | Optional `If-Match`; 200 with `ETag`; 400, 404, 409 (Global name locked, reserved, duplicate, concurrent update), 412 | live |
| `/api/v1/workspaces/{workspaceId}` | DELETE | Optional `If-Match`; 204; 400, 404, 409 (Global; `workspace-in-use` while the workspace owns or has shared into it a feature flag; concurrent update conflict), 412 | live |
| `/api/v1/features` | GET | 200 array ordered by name; optional `workspaceName` (default Global, matched ignoring letter case); 400 (`INVALID`, empty name); 404 (`UNKNOWN_WORKSPACE`, unknown name); no paging | live |
| `/api/v1/features` | POST | Required `environmentId`; 201 with `Location`, `ETag` `"1"`, `environment {id, name}`; 400 (incl. `UNKNOWN_ENVIRONMENT`), 409 (`feature-flag-name-clash`, duplicate name in the environment); guarded by `FlagCreateGuardFilter` | live |
| `/api/v1/features/{featureId}` | GET | 200 with `ETag`; 400, 404 | live |
| `/api/v1/features/{featureId}` | PUT | Optional `If-Match`; 200 with `ETag` (incremented); 400 (incl. `ENVIRONMENT_IMMUTABLE`), 404, 409, 412 | live |
| `/api/v1/features/{featureId}` | DELETE | 405; deletion is not offered (proposal.md, accepted choices) | live |
| `/api/v1/responsibilities` | GET | 200 array of `{name, implies}`, eight entries, ordered by name ignoring case; other methods 405 | live |
| `/api/v1/roles` | GET | 200 array ordered by name ignoring case, no paging; each role has `grants` and `effectiveGrants` | live |
| `/api/v1/roles` | POST | 201 with `Location`, `ETag` `"1"`; 400 (incl. `grants` supplied), 409 (duplicate name ignoring case) | live |
| `/api/v1/roles/{roleId}` | GET | 200 with `ETag`; 400, 404 | live |
| `/api/v1/roles/{roleId}` | PUT | Optional `If-Match`; 200 with `ETag`; 400, 404, 409 (Admin name locked, duplicate, concurrent update), 412; grants untouched | live |
| `/api/v1/roles/{roleId}` | DELETE | Optional `If-Match`; 204; 400, 404, 409 (Admin), 412; grants removed with the role | live |
| `/api/v1/roles/{roleId}/grants/{responsibility}/environments/{environmentId}` | PUT | No body; optional `If-Match`; 200 with the role body; idempotent; 400 (malformed id), 404 (role, responsibility, environment), 412 | live |
| `/api/v1/roles/{roleId}/grants/{responsibility}/environments/{environmentId}` | DELETE | Optional `If-Match`; 200 with the role body; idempotent; 400, 404, 409 (Admin, even when the grant is not held), 412 | live |
| `/api/v1/users` | POST | `identity` only; 201 with `Location`, no `ETag`; 400 (incl. `assignments` or unknown property), 409 (duplicate identity, exact match) | live |
| `/api/v1/users` | GET | 200 array ordered by `lower(identity)` then id, no paging; each user has `assignments` and `effectiveGrants` | live |
| `/api/v1/users/{userId}` | GET | 200, no `ETag`; 400, 404 | live |
| `/api/v1/users/{userId}` | DELETE | 204, assignments cascade; `If-Match` ignored; 400, 404 | live |
| `/api/v1/users/{userId}/assignments` | GET | 200 array in the body's `assignments` order; 404 | live |
| `/api/v1/users/{userId}/assignments/{roleId}/environments/{environmentId}` | PUT | No body; 200 with the user body; idempotent; 400 (malformed id), 404 (user, role, environment) | live |
| `/api/v1/users/{userId}/assignments/{roleId}/environments/{environmentId}` | DELETE | 200 with the user body; idempotent; 400, 404 (unknown user, role or environment) | live |

## Flow

- `EnvironmentController` (HTTP, `ETag`) → `EnvironmentService` (ids, timestamps, `If-Match`) →
  `EnvironmentRepository`. `EnvironmentMapper` converts entity, domain and response records; it is a MapStruct 1.7.0
  interface (Spring component, unmapped target fails the build), injected into the controller and service.
- New ids are UUIDv7 from `Generators.timeBasedEpochGenerator()` (`java-uuid-generator` 5.2.1).
- `If-Match` must be one quoted decimal, otherwise 412 before any lookup.
- Update: read, check `If-Match`, `save`. A lost race gives 412 (404 if gone) with `If-Match`; without it, the
  service re-reads and retries up to 10 times, then raises `ConcurrentEnvironmentUpdateException` (409).
- Delete: `removeById` or `deleteByIdAndVersion`; zero rows leads to an existence check (absent 404, present 412). The `role_grants` foreign key cascades, so the same statement also removes every role grant on the environment; no service code is involved.
- `DuplicateKeyException` becomes `DuplicateEnvironmentNameException` (409) in the service.
- Timestamps are truncated to microseconds.
- `WorkflowController` → `WorkflowService` (sequence, timestamps, `If-Match`, `TransactionalOperator`) → `WorkflowRepository` and `EnvironmentRepository` (`lockAllByIdIn`). `WorkflowMapper` is MapStruct, as for environments.
- Workflow reads (list and get): one statement joins each workflow with its steps and the current names of their environments. The join is inner, which is safe because the foreign key forbids a step without an environment.
- Workflow create and update run in one transaction, so a failed step insert rolls back the workflow row. Update without `If-Match` retries up to 10 times outside the transaction, then 409 `Concurrent update conflict`. Steps are written by `WorkflowStepWriter` in one multi-row insert.
- Environment delete: a foreign-key violation that `WorkflowStepForeignKey` recognises (SQLSTATE 23503, constraint `fk_workflow_steps_environment`) is translated in `EnvironmentService` into `EnvironmentInUseException` (409). The detail names the workflows from `WorkflowService.namesUsingEnvironment`, so the environment feature reads no workflow storage. Other integrity failures reach the 500 handler.
- `WorkspaceController` (HTTP, `ETag`) → `WorkspaceService` (precedence, transaction, retry, Global rule) →
  `WorkspaceRepository` and `WorkflowRepository.lockById`. Create and update run in one transaction and lock the default
  workflow (`FOR KEY SHARE`) before writing the workspace row. An unknown default workflow is 400 `UNKNOWN_WORKFLOW`; the
  reserved name `Global` in any ASCII case is 409, checked after the lock.
- Workspace update order: malformed `If-Match` (412), find (404), `If-Match` mismatch (412), lock workflow (400), Global
  name locked (409), reserved name for another workspace (409), save (duplicate 409). Without `If-Match`, a lost race
  repeats the attempt, each in its own transaction, up to 10 retries after the first attempt (11 transactions), then 409
  `Concurrent update conflict` naming no workspace.
- Workspace reads (list and get) join `workflows` in one statement for the current default name, so a workflow rename
  changes no workspace row, `ETag` or `updatedAt`.
- Workspace delete: a Global delete is refused after the find and `If-Match` checks, and no `DELETE` is issued for it.
  Any other delete is one statement; zero rows give 404 or 412 through `missingOrStale`. A workspace delete never touches
  its workflow.
- Feature flags: `FeatureFlagController` (HTTP, `ETag`, `If-Match`) → `FeatureFlagService` → `FeatureFlagRepository`, `FeatureFlagShareWriter` and `WorkspaceRepository` (`findByNameLower`, `lockAllByIdIn`). `FeatureFlagMapper` (MapStruct) groups the flat rows by flag. The body is validated by core (`FeatureFlag.fromJson`, including the 50-entry cap) inside the service, so the controller holds no rule.
- Feature flag create and update: one `TransactionalOperator` transaction per attempt. Order: body validation (core); malformed `If-Match` (412, before any lookup); flag lookup (404); stale `If-Match` (412); workspace locks per the D4 lock sets (unknown workspace 400); version re-read (a change is a stale tag); sharing rules (400: `SHARED_WITH_OWNER`, `DUPLICATE`, `GLOBAL_NOT_SHAREABLE`); visible-name query (409 `feature-flag-name-clash`); `save` with `@Version`; then `FeatureFlagShareWriter.replace`. Without `If-Match`, a stale version repeats the attempt, up to 10 retries (11 attempts), then 409 `Concurrent update conflict`.
- Create skips the share write when no shares are submitted. An update with no `status` keeps the stored status (`FeatureFlagService.effective`).
- Workspace delete refused by a flag: `WorkspaceService.delete` checks as before (malformed `If-Match`, find, stale `If-Match`, Global), then one `DELETE`. On SQLSTATE 23503 for `fk_feature_flags_workspace` or `fk_feature_flag_shares_workspace` (`FeatureFlagWorkspaceForeignKey`), it calls `FeatureFlagService.namesUsingWorkspace(id)`. If names are found, it throws `WorkspaceInUseException` (409 `workspace-in-use`, detail names every flag, ordered by name). If none are found (a concurrent unshare or move), the whole delete repeats: 10 retries after the first attempt, then 409 `Concurrent update conflict` naming no flag. The workspace is not deleted on either refusal. Test evidence: `WorkspaceFeatureFlagDeleteIT` and `WorkspaceDeleteFeatureFlagTest`.
- Feature flag filter: an absent `workspaceName` resolves to Global by `WorkspaceRules.GLOBAL_ID`; a present one resolves through `findByNameLower`; an empty one is 400 `INVALID` on `workspaceName`; no match is 404 `UNKNOWN_WORKSPACE` on `workspaceName` (I1). Then one statement (`findFlagsUsingWorkspace`).
- Workflow delete: one `DELETE`. A foreign-key violation that `WorkspaceDefaultWorkflowForeignKey` recognises
  (`fk_workspaces_default_workflow`) is translated through `WorkspaceService.namesUsingWorkflow` into
  `WorkflowInUseException` (409, naming every workspace). If no workspace is found any more, the delete repeats up to 10
  retries (11 attempts), then 409 `Concurrent update conflict`. Other integrity failures reach the 500 handler. The
  workflow feature reads no workspace table.
- A database refusal of the Global rules by a writer that is not the API is not mapped and reaches the 500 handler with
  the request id. The service decides every case the API can reach first.
- **Roles (role-api):** `RoleController` and `ResponsibilityController` (static list, no service) in `io.featurix.role`, `RoleService` in `io.featurix.role.service`, `RoleMapper` (MapStruct) and `io.featurix.role.model` (`RoleRequest`, `RoleResponse`, `GrantResponse`, `GrantEnvironmentResponse`, `ResponsibilityResponse`). Each write is one `TransactionalOperator` transaction. Role exceptions are mapped in `ApiExceptionHandler`, with `ProblemFactory` types such as `role-name-locked`. Grant add maps a `fk_role_grants_environment` violation (`RoleGrantForeignKey`) to 404 as a backstop to the lock. Create: insert role, `lockAll` environments, insert the four default views, joined read. Update: find, `If-Match`, Admin name check (409, exact `Admin`), `save` (duplicate 409); without `If-Match` up to 10 retries then 409 `Concurrent update conflict`. Delete: find, `If-Match`, Admin refusal, one `DELETE`; grants cascade; no retry loop. Grant add and remove: lock role row, parse the responsibility (404, case-sensitive), environment lookup (add locks `FOR KEY SHARE`), `If-Match`, Admin refusal (remove only), rows-affected write, `save` the role only when a row changed, joined read. `EnvironmentService` is unchanged: the environment delete cascades grants through the database.
- `If-Match` parsing is shared in `io.featurix.http.IfMatchHeader`; the caller supplies its exception, and `PreconditionFailedException(resource)` names the resource in the 412 text.

## Security (`io.featurix.security`, enable-jwt-auth)

- `SecurityConfiguration` holds the one `SecurityWebFilterChain` and the `ReactiveJwtDecoder`. Rules, first match wins: `GET /actuator/health` permit all; POST, PUT, DELETE on `/api/v1/roles/**`, `/users/**`, `/environments/**`, `/workflows/**` go to `AdministrationAccessManager`; GET `/api/v1/users/**` to `UserReadAccessManager`; `PUT /api/v1/features/{id}` to `FlagUpdateAccessManager`; any other `/api/v1/**` and any other exchange need authentication only (workspace writes, other reads, `POST /features`, which `FlagCreateGuardFilter` then guards, and `DELETE /features/{id}`, 405). The `ADMIN_AUTHORITY` constant is removed.
- **Authorization (user-access-control):** `AccessAuthorizer` (concrete) turns a token into a decision: bootstrap role value in the roles claim allows with no query; otherwise the identity claim (`identityClaim`, a non-blank string, else unregistered with no query) is passed unchanged to `UserRepository.findAccessRows`, and core `AccessRules` decides. The three managers and `FlagCreateGuardFilter` store the `DenialReason` through `Denial` and a denied decision reaches `ProblemAccessDeniedHandler`; `FlagCreateGuardFilter` calls the handler itself so its 403 and WARN line are identical. Each end in `defaultIfEmpty(deny)`; a lookup failure becomes `AccessCheckFailedException`, written as 500 problem+json by `AccessCheckFailureHandler` (a `WebExceptionHandler`, because the controller advice cannot reach the chain). `FlagUpdateAccessManager` reads the flag's environment (`FeatureFlagRepository.findEnvironmentIdById`) only for a registered non-administrator holding an edit-capable grant somewhere; a missing flag, non-UUID id or unheld environment all deny `MISSING_GRANT`.
- **Users (user-access-control):** `UserController`, `UserMapper` (MapStruct) and `io.featurix.user.model` (`UserRequest`, `UserResponse`, `UserAssignmentResponse`, `IdNameResponse`) in `io.featurix.user`, `UserService` in `io.featurix.user.service`. Reads are one joined statement (one snapshot). Assignment add locks the user row, then role and environment rows; `AssignmentForeignKey` violations map to 404 as a backstop. `UserRequest` rejects `assignments` and unknown properties through the strict codec. Flags: `FeatureFlagService` locks the environment row on create, refuses a differing `environmentId` on update, and `EnvironmentService.delete` builds its 409 from workflow and flag names. CSRF, form login, HTTP Basic, logout, sessions and the request cache are off; no CORS. The bearer converter ignores the `Authorization` header on the health route.
- The decoder is `NimbusReactiveJwtDecoder` (RS256), built from `jwk-set-uri` or from OIDC discovery at the issuer, both read on first use, not at boot. Validators: `JwtTimestampValidator` (60 s), `JwtIssuerValidator`, `AudienceValidator` (string or array claim), `TenantValidator`. A failure that is not a bad-token failure, such as an unreachable key server, is mapped to a bad-token failure, so the caller gets 401, never 500.
- `RolesAuthorityConverter` turns the configured roles claim (array or space-delimited string; missing claim gives no authorities) into authorities with no prefix and no case folding.
- `SecurityProperties` is the validated `featurix.security.*` record (settings in `platform.md`).
- `ProblemAuthenticationEntryPoint` (401) and `ProblemAccessDeniedHandler` (403) write through `ProblemResponseWriter` and `ProblemFactory.unauthorized` and `forbidden`. `FailureReasonMapper` maps Spring, Nimbus and validator failures to the closed `FailureReason` set used in the WARN log line; no token or exception text is logged or returned.
- `application.yml` exposes only `health` with `show-details: never`. `application-local.yml` carries the dev issuer, audience, tenant and JWKS URI for `spring-boot:run` with profile `local`.
- No controller, service or mapper changed; `featurix-core` and `featurix-persistence` are untouched.

## Shared web plumbing (`io.featurix.exception`, `io.featurix.config`)

- `ApiExceptionHandler` (dispatcher only), `FieldErrors` and `InputErrors` (field rules), `ProblemFactory` (resource label), `FieldError`: problem+json with field codes `REQUIRED`,
  `INVALID_LENGTH`, `MAX_LENGTH`, `UNKNOWN_PROPERTY`, `INVALID_FORMAT`, `INVALID_UUID`, `UNKNOWN_WORKFLOW`, and for feature flags `UNKNOWN_WORKSPACE`, `SHARED_WITH_OWNER`, `GLOBAL_NOT_SHAREABLE` and `DUPLICATE` (sharing), with `INVALID` fallback.
  Unsupported media type returns 400; other `ResponseStatusException`s keep their status.
- `WebJsonConfiguration`: strict Jackson 3 codecs.
- `ApiExceptionHandler` imports environment, workflow, workspace, feature flag and role exceptions, so a new feature adds its mappings there. Validation messages are chosen by request type (the bound target, not the binding name), because workflow limits differ from environment limits. Limits come from `WorkflowRules` for workflows and `WorkspaceRules` for workspaces. A workspace request uses the workflow message set, because the five limits are equal today; the choice follows the request type, not the constants.
- Shared helpers: `io.featurix.http.ETag` (quoted `ETag`), `io.featurix.common.Identifiers` (UUIDv7), `io.featurix.common.Timestamps.nowMicros(clock)`. Both services and both controllers use them.
- Unhandled errors are logged with `requestId` (`exchange.getRequest().getId()`), method and path.

## Decisions

- Concrete `EnvironmentService`. Rejected: an interface with one implementation, or logic in the controller.
- Concrete `WorkflowService` with an injected `TransactionalOperator`, not `@Transactional`: the class is `final` and cannot be proxied, and the retry order would be hidden. Rejected: one data-modifying CTE (cannot lock then validate), `uuid[]` steps (no foreign key).
- Environment update re-reads on every retry (`Mono.defer`), kept after review: a test counts the reads. Rejected: removing the defer.
- Workspace save locks its default workflow (`lockById`, `FOR KEY SHARE`) before writing the workspace row, and workflow delete reacts to the foreign key instead of checking usage first. Rejected: a usage check before delete (a save can commit in between), `SERIALIZABLE`, a table or advisory lock, and `WorkflowService` reading `WorkspaceRepository` directly. Dependencies: `WorkflowService` → `WorkspaceService` and `WorkspaceService` → `WorkflowRepository`; there is no cycle.
- The Global workspace is guarded in the service and in the database. The database is the backstop for other writers; the service decides first, so the database refusal is never mapped. Rejected: an `is_global` column (one more invariant to protect) and application-only protection (a SQL client could rename or delete Global).
- **Feature flag package and service (feature-flag-api, design.md, D1 Module placement and packages):** `io.featurix.featureflag.{controller,service,mapper,dto}`, with a concrete `FeatureFlagService`. Rejected: an interface with one implementation; a `flags` package (inconsistent with the live features); value validation in the API mapper.
- **Feature flag write locks and version guard (feature-flag-api, design.md, D4 Concurrency: lock sets, version guard, and the races):** lock sets per path, taken before any check; the flag is re-read and guarded by its version; checks are fresh statements. Race evidence: RACE-01 to RACE-10 in `FeatureFlagConcurrencyIT`, which hold locks, poll with bounds and assert allowed outcome sets. RACE-08 expects the submitted name and version 3 (decided by the user; `mutation-results.md`). Rejected: `FOR UPDATE` on the flag row first; advisory locks; re-checking after commit.
- **Visible-name check and error precedence (feature-flag-api, design.md, D3 Name uniqueness: visible-name rule, D9 Error precedence in code):** the body is checked first, then the unknown workspace (400), the sharing rules (400), and the visible-name check (409). Sharing rules run after the existence check, because the spec puts unknown workspace first. Rejected: sharing rules in core.
- **Update semantics (feature-flag-api, design.md, D7 Update, ETag and If-Match, F2, F3):** a malformed `If-Match` is 412 before any lookup (F3). When the owner or name changes, every kept share is re-checked against the new owner and the visible-name rule (F2). The update is a full replacement of the body, and the share list is replaced with it.
- **Workspace delete reacts to the foreign key (feature-flag-api, design.md, D6 Workspace delete refusal path, F4):** no usage check before delete. Rejected: a usage check before delete (a write can commit in between); `WorkspaceService` reading flag tables directly. The dependency runs `WorkspaceService` → `FeatureFlagService` → repositories, with no cycle.
- **Filter query in one statement (feature-flag-api, design.md, D8 Filter query):** the flags are the union of owned and shared-in ids, joined to all shares, ordered by `name COLLATE "C"`, then position. Rejected: two statements (kept as the fallback if the joined plan is poor).
- **Stored-role authorization (user-access-control, design.md):** one concrete `AccessAuthorizer`, three thin chain managers and one create-guard filter; pure rules in core. Rejected: method security, an authorizer interface, a controller guard with `Mono<JsonNode>`, default-deny for every unlisted write. A route-coverage test (`RouteCoverageIT`) fails on any write mapping not classified as administrator-only, flag-update, flag-create or workspace.
- **Authentication (enable-jwt-auth, design.md):** JWT resource server, authorization in the filter chain rather than `@PreAuthorize` (method security runs after body validation, so a non-admin with a bad body would get 400 not 403), 401 and 403 through `ProblemFactory`, no auth-off toggle. Rejected alternatives are in `platform.md` and the change's `design.md`. `FeatureFlagAnonymousAccessIT` and the four other `*AnonymousAccessIT` classes now assert 401.

- **Role lock order and no grant-side Admin trigger (role-api, design.md, Grant-add versus environment-delete race; Admin is protected):** the lock order is in `platform.md`. Rejected: relying on the foreign key alone; `SERIALIZABLE`. The service is the only protection against losing an Admin grant.

### Known gaps

- **Admin grants are protected by the service only (role-api):** the trigger guards the `roles` row, not `role_grants`, so a SQL writer can delete an Admin grant. Pinned by `RoleDatabaseRulesIT.databaseAllowsDeletingAnAdminGrant`.
- **Role lock order is reasoned, not measured (role-api):** `RoleEnvironmentCollisionIT` asserts the allowed outcomes of the grant-versus-environment-delete and role-delete races; it does not prove deadlock freedom.
- **Unpaged list (performance-test):** `GET /api/v1/features` has no paging. The performance-test artifact sets a PROPOSED p95 for a 200-row filtered list and has not run it. Volumes of 1,000 and 10,000 flags are not measured.
- **256 KB body limit (S92, HTTP-42; role-api):** `spring.codec.max-in-memory-size: 256KB` is now pinned in `application.yml`, equal to the framework default and global. An oversize body returns 413 `application/problem+json` through the existing handlers (observed 2026-12-29; `RoleErrorIT` asserts a 4xx problem). `HTTP-42` asserts only a 4xx for a body of about 300 KB.
- **Empty `workspaceName` code (S9, SVC-39, HTTP-49):** the code is `INVALID`, pending the owner's decision. Both tests are partial until it is decided.
- **Retry exhaustion is mechanism-only (S76, SVC-20; W9, WS-09, WS-10):** the 11-attempt and generic-409 paths use stubs. The real race is covered by RACE-06 and RACE-07.
- **Mutation (d) not detected by FIT-UNIQ-10:** the test does not reach the visible-name query under that mutation. `PIT-VIS-03` detects it. The test is kept, not weakened.
- **Rolling deploy window:** an older instance that deletes a workspace owning a flag answers 500, because it does not map the 23503. The window is the older instances' lifetime after the first flag exists.
- **Real identity provider and claim shape unconfirmed (enable-jwt-auth; owner Sambasiva Reddy):** `tid`, `aud` and `roles` are Entra-style defaults; production is blocked until the real token is checked.
- **TLS in front of the API undecided (enable-jwt-auth; owner Sambasiva Reddy):** bearer tokens cross plain HTTP until it is decided.
- **Workspace writes are still open to any valid token (user-access-control):** gated in stage 2 (`workspace-teams`). No caller-identity audit trail and no assignment audit exist (deferred, Q17).
- **Bootstrap role is permanent break-glass (user-access-control):** anyone who can mint a token carrying the configured value (default `featurix-admin`, public) is a full administrator on every request, and stored rows cannot reduce it.
- **Access lookup is uncached and unmeasured (user-access-control):** one statement per guarded write or user read; the performance baseline is pending. Lock order for assignments is reasoned, not measured.
- **Fail-closed filter path is thinly tested (user-access-control):** HTTP-level 500 for a lookup failure in `FlagCreateGuardFilter` is asserted only as "throws, chain not invoked"; buffer release is argued from code, with no release-count test.
- **Test-plan coverage (user-access-control):** 153 of 254 plan IDs appear in a test name; the rest are exercised without carrying the ID (tasks.md 12.4).
- **Open health endpoint:** unauthenticated callers can probe liveness; it shows no details.
- **JWKS cache lifetime not measured (enable-jwt-auth):** a cached `kid` with new key material is not refetched (401 `invalid signature`); only reachable with the mock.
