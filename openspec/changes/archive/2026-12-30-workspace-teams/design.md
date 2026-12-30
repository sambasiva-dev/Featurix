# Design

## Context

Motivation, scope and the owner's decisions are in `proposal.md` and `interview.md` (Round 1 Q1, Round 2 Q1 to Q7, Playback confirmed); this document does not restate them. Current state, read from the code on this branch (stage 1, `user-access-control`, is archived and merged):

- **One chain, three managers and a filter.** `io.featurix.security.SecurityConfiguration` lists every guarded route. `AdministrationAccessManager` (writes on roles, users, environments, workflows), `UserReadAccessManager` (`GET /users/**`) and `FlagUpdateAccessManager` (`PUT /features/{id}`) call `AccessAuthorizer`; `FlagCreateGuardFilter` (a `WebFilter` after `AUTHORIZATION`) guards `POST /features` by buffering the body (256 KB) for non-administrators. Workspace routes fall into the last rule, `/api/v1/**` authenticated only (`SecurityConfiguration.java`, "workspace writes stay open").
- **One seam.** `AccessAuthorizer.loadProfile(identity)` is the only call of `UserRepository.findAccessRows`, one statement: `users` left-joined to `user_role_assignments` and to `role_grants` on the assignment's own environment. Core `AccessProfile(registered, List<AssignedRole>)` and `AccessRules` decide by role id and grant, never by role name. `FlagUpdateAccessManager` reads the flag's environment (`FeatureFlagRepository.findEnvironmentIdById`) only after the profile shows an `Edit-Flag`-capable grant somewhere.
- **Fail closed.** Every manager and the filter ends in an explicit decision (`defaultIfEmpty(deny)`); a repository error becomes `AccessCheckFailedException`, answered 500 problem+json. Denial reasons are the closed set `NOT_AN_ADMINISTRATOR`, `USER_NOT_REGISTERED`, `MISSING_GRANT`, carried to `ProblemAccessDeniedHandler` in an exchange attribute (`Denial`).
- **Tables.** `users` and `user_role_assignments` (changelog `006`, changesets 015, 016; PK of all three columns; FKs to users, roles, environments all `ON DELETE CASCADE`); `feature_flags` (007, changeset 017) with FK `NO ACTION` to environments; flag FKs to `workspaces` are `NO ACTION` (owner and shares), which is how a workspace delete in use becomes 409 (`FeatureFlagWorkspaceForeignKey`). `WorkspaceService.delete` is one statement plus a 10-attempt retry when the refusal finds no blocking flag.
- **Locking.** Flag writers lock workspace rows `FOR NO KEY UPDATE` in ascending id (`WorkspaceRepository.lockAllByIdIn`); assignment add locks user `NO KEY UPDATE`, role and environment `FOR KEY SHARE`; deletes of role, environment, user and workspace are single statements.
- `featurix-core` has no Spring; `featurix-persistence` holds no business rules (`openspec/standards.md`, Structure and layering).

I could not run the `openspec` CLI; the template and instruction text come from `.instr/design.json`. The proposal's Artifact Plan lists only post-apply artifacts and already names auth, persistence schema and public contract as risk triggers with Review Depth `escalated`; the design found no trigger it did not anticipate, so the plan needs no amendment.

## Goals / Non-Goals

**Goals:**
- Decide every workspace write, team route and flag write on stored data at the very next request, in the fixed order 401, 403, then validation or 404, without revealing existence to a non-permitted caller.
- Keep decisions as pure rules in `featurix-core`, facts in persistence, wiring in `featurix-api`; keep the single-query seam (`loadProfile`) and the fail-closed behaviour of every manager and the filter.
- Make it impossible, by construction, for a team grant to be counted by a rule that must not count it (administrator, user read, workspace create and delete, any flag in another workspace).
- Cleanup on delete of a user, role, environment or workspace with no application code and no 5xx under collision.

**Non-Goals:**
- Caching, audit of assignment changes, `Approve-Propagation`, team names, several teams per workspace, a dashboard (proposal, out of scope).
- A bulk or paged team read; a team id; any change to the workspace body or its `ETag`.
- Changing the eight responsibilities, the role and grant rules, or the user rules beyond cleanup.

## Decisions

### Decision: One table keyed by workspace; the team is the set of rows, not a row
- **Choice:** One new table `workspace_team_assignments(workspace_id, user_id, role_id, environment_id)`, primary key of all four columns (`pk_workspace_team_assignments`). Four foreign keys, each `ON DELETE CASCADE`: `fk_workspace_team_assignments_workspace`, `_user`, `_role`, `_environment`. Indexes: the primary key already leads with `workspace_id` (serves the team read and the workspace cascade); added `ix_workspace_team_assignments_user` (the access query and the user cascade), `_role` and `_environment` (cascade scans), as `006` did. A `CHECK (role_id <> 'fb7de667-1ce0-42a8-9cf3-1f6b48bde174')` (the fixed `RoleRules.ADMIN_ID`) is added as `ck_workspace_team_assignments_not_admin`, so a writer that bypasses the API cannot put `Admin` in a team. No team row, no team table and no team id exist: "every workspace has exactly one team" is true because a workspace exists, and a team with no rows is an empty team. Nothing is inserted when a workspace is created, and no data migration is needed for `Global` or existing workspaces.
- **Migration:** `008-create-workspace-team-assignments.yaml`, one changeset `018-create-workspace-team-assignments` (numbering continues from 017), registered in `db.changelog-master.yaml`. Rollback drops the table and with it every team assignment.
- **Cleanup:** all four deletions are the database's job, as for `user_role_assignments`; no service code deletes team rows.
  - *User, role, environment delete:* the existing single statements cascade. A refused environment delete (a workflow step or a flag still uses it, `NO ACTION`) aborts the statement and with it the cascade, so team rows stay, like grants and assignments today.
  - *Workspace delete:* `DELETE FROM workspaces` cascades team rows. A flag that owns or shares the workspace fails the statement with 23503 on the flag FKs, the cascade is aborted, and `WorkspaceService.deleteOnce` maps it to 409 as today; the team stays (spec "A refused delete keeps team assignments"). The cascade FK itself never raises 23503, so `FeatureFlagWorkspaceForeignKey.isViolatedBy` (matched by constraint name) cannot mistake a team for a blocker, and the retry loop is unchanged. `WorkspaceService.delete` and its `Global` and `If-Match` ordering do not change.
- **Lock order (reasoned from lock modes, not measured):**
  - *Add and remove of a team assignment*, one transaction, four `FOR KEY SHARE` locks in this fixed order: workspace, user, role, environment (absent: 404 for that parent). `KEY SHARE` does not conflict with `KEY SHARE` or `NO KEY UPDATE`, so adds cannot wait on each other and do not block flag writers (which take `NO KEY UPDATE` on workspaces). Neither locks the user for update and neither touches `users.updated_at` or the workspace version (the team is not part of either body, Round 2 Q6). The insert is `INSERT ... ON CONFLICT DO NOTHING`; remove is a `DELETE` of the exact row.
  - *Deletes* of workspace, user, role or environment each take their own row lock, which waits for a concurrent add's `KEY SHARE` and then cascades the new row away (add returned 200, delete 204, no row left); a delete that committed first makes the add's lock find nothing (404). No path takes a team row before a parent row, so an add cannot hold a team row while waiting for a parent. A violation of any of the four FKs on insert (23503) is mapped to 404 as a backstop, recognised through a `TeamAssignmentForeignKey` built on the shared `ForeignKeyViolation`, as `AssignmentForeignKey` is.
  - *Residual risk, same class as stage 1:* two deletes whose cascades reach the same team rows in different orders (a user delete and a role delete, say) could in principle deadlock; PostgreSQL would abort one with 40P01 and the client would see a 500. The spec constrains only add-versus-delete collisions. Stated, not claimed as impossible; the collision tests assert outcomes, which does not show deadlock freedom.
- **Rationale:** Keying by workspace and giving the team no row matches the owner's answer (no name, no description, no id, created and deleted with the workspace) with the least machinery. Cascades give atomic cleanup and the "refused delete removes nothing" property for free, exactly as the stage 1 design chose for assignments. Weak locks mean the new feature adds no contention to the flag path.
- **Alternatives considered:**
  - *A `workspace_teams` table with one row per workspace, assignments referring to it:* a second identity for something the owner said has none; needs a row created with every workspace (including `Global` and existing ones, so a data migration) and a second cascade. Rejected.
  - *Add `workspace_id` to `user_role_assignments` (NULL means direct):* one table, but the primary key and every existing query, cascade test and the user body would have to learn the difference, and a rule that forgets the filter would count a team grant as direct. Rejected: safety by construction beats saving a table.
  - *Application-level delete of team rows before the parent delete:* a window for a new row and non-atomic. Rejected, as in stage 1.
  - *`FOR NO KEY UPDATE` on the workspace row for adds (reusing `lockAllByIdIn`):* serializes team edits with every flag write on that workspace for no benefit. Rejected; a `lockSharedById` query is added to the workspace repository, like the role repository's.
  - *No DB check for `Admin`:* the service rule alone would suffice for API writers, but `users` already repeats its API rules as constraints (`ck_users_identity`) and the check costs one line. Kept. It needs the literal id in the migration; `RoleRules.ADMIN_ID` is fixed and `Admin` cannot be deleted or renamed, so it cannot drift.

### Decision: Team grants are a separate list in `AccessProfile`, loaded by the same one statement
- **Choice:**
  - **`featurix-core`, `io.featurix.core.access`:** `AccessProfile` gains a second list, `teamAssignments`, of `TeamAssignedRole(workspaceId, roleId, environmentId, grants)` (same grant semantics as `AssignedRole`: the role's explicit grants on exactly that environment). The existing two-argument constructor stays and means "no team assignments", so stage 1 callers and tests compile unchanged. A team row never enters `assignments`, so `isAdministrator`, `permitsOnAnyEnvironment`, `mayReadUsers` and `permits` (all of which read `assignments`) cannot count a team grant: "a team assignment SHALL NOT make its user an administrator" holds even if an `Admin` team row were ever stored.
  - **New rules in `AccessRules`:**
    - `permitsThroughTeam(profile, responsibility, environmentId, workspaceId)`: a team row for that workspace and environment whose grants cover the responsibility (same `covers`, same one-step implication).
    - `flagWrite(profile, responsibility, environmentId, @Nullable workspaceId)`: administrator, or `permits` directly, or (when `workspaceId` is not null) `permitsThroughTeam`. A null workspace means "direct only", so an unusable `workspaceId` can only ever deny a team caller and never reduces a direct caller. The three-argument `flagWrite` becomes `flagWrite(..., null)`.
    - `flagWriteSomewhere(profile, responsibility)` now also counts team rows of any workspace. This is the early refusal in update step 4; without it a team-only caller would be refused before the flag is read.
    - `flagUpdateTarget(profile, responsibility, environmentId, ownerId, @Nullable targetId)`: for a caller who is neither administrator nor direct holder: a null target denies; a target equal to the owner needs `permitsThroughTeam(owner)`; a different target needs `permitsThroughTeam(owner)` and `permitsThroughTeam(target)`, both on the flag's environment. The owner move is closed by this rule (owner decision).
    - `workspaceWrite(profile)` (create and delete): administrator, or `Manage-Workspace` directly on any environment (`permitsOnAnyEnvironment`). This is the rule `mayReadUsers` already is; `mayReadUsers` is defined as it, so there is one rule with two uses and no copy.
    - `workspaceEdit(profile, @Nullable workspaceId)`: `workspaceWrite`, or `Manage-Workspace` through any team row of that workspace on any environment (a workspace is not tied to an environment). Used for `PUT` on a workspace and for every team write, which the spec gives the same rule ("Team access rules"). Null workspace (a malformed path id) means direct only.
    - Team read is the existing `userRead` rule, unchanged.
  - **`featurix-persistence`:** `UserRepository.findAccessRows(identity)` stays the one statement but becomes two branches joined by `UNION ALL`: the existing direct branch (all columns as today, `workspace_id` NULL; the `LEFT JOIN` still returns one row for a registered user with no assignments) and a team branch (`users JOIN workspace_team_assignments LEFT JOIN role_grants` on the row's own environment, `workspace_id` set). `AccessRow` gains a nullable `workspaceId`. The query loads the caller's team rows for every workspace, not one, because the filter loads the profile before it has read the body's `workspaceId` and a non-administrator's body is buffered only after that; two loads, or a workspace parameter, would break the seam. Rows are bounded by assignments times the eight responsibilities. No rule is in SQL.
  - **`featurix-api`:** `AccessAuthorizer.toProfile` splits rows (workspace null: direct; else team). `AccessAuthorizer` stays the only caller of the query and `loadProfile` the seam; nothing else about the bootstrap shortcut, the identity claim or logging changes. New methods `workspaceWrite(token)`, `workspaceEdit(token, workspaceIdText)` (parse the id; a non-UUID is passed as null) and `flagCreate(token, environment, workspace)` are thin calls into the rules, like the existing ones.
- **Rationale:** One statement per request is the property stage 1 chose for its future cache seam; keeping it means a later cache wraps the same method and invalidates on one more table. A separate list makes the "team grants count only here" rule structural rather than something every rule must remember to filter. The query cost for a non-team user is one extra branch that returns no rows.
- **Alternatives considered:**
  - *A second query for team rows, parameterised by workspace:* needs the workspace first, so the create filter would load twice (admin test before buffering, decision after), and two seams to cache. Rejected.
  - *`workspaceId` on `AssignedRole` with null meaning direct:* every existing rule would need a filter and one omission would let a team `Admin` or `Manage-Workspace` count org-wide. Rejected as above.
  - *Skip the team branch for routes that cannot use it (administration, user read):* a parameter on the seam and a second SQL; those routes load a few extra rows at worst. Rejected until measured.
  - *Expand team grants into the user body's `effectiveGrants`:* the spec forbids it (user body unchanged).

### Decision: Flag create and update learn the flag's workspace; update becomes a body-reading filter; order, fail-closed and single-read seam are kept
- **Create (`FlagCreateGuardFilter`):**
  - Order is unchanged and each step keeps its behaviour: (1) bootstrap token or stored administrator pass without reading the body; (2) otherwise `Content-Type` must be `application/json`, else deny; (3) buffer with `DataBufferUtils.join(body, 256 KB)`, over the limit deny; (4) parse leniently; (5) decide; (6) replay the buffered bytes on allow, release on deny and on failure.
  - Step 4 now reads two properties from one parse: `environmentId` (must be a text UUID, as today) and `workspaceId` (a text UUID, else null). Step 5 is `AccessRules.flagWrite(profile, MANAGE_FLAG, environment, workspace)`. A missing, null or malformed `environmentId` still denies for everyone who is not an administrator (spec "A missing or malformed environment is 403"). A missing or malformed `workspaceId` is null: a caller with a direct `Manage-Flag` on the environment still passes and gets today's 400 from the service; a team-only caller gets 403 (spec "A missing or malformed workspace is 403 without a direct grant").
  - An unknown but well-formed `workspaceId` needs no lookup: team rows exist only for existing workspaces (FK), so no row matches and a team-only caller is denied; a direct holder passes and gets `UNKNOWN_WORKSPACE` 400 as today.
  - Denial reason stays `USER_NOT_REGISTERED` or `MISSING_GRANT`; the filter still records it and calls `ProblemAccessDeniedHandler`, so the 403 body and the WARN line are identical to the chain's. No new exception type. The profile load is still one statement; the filter runs no other query.
- **Update (owner decision: the owner move is closed).** A flag update may set `workspaceId` to another workspace (the service already handles an owner change). The owner decided that when the body's `workspaceId` differs from the stored owner, the caller also needs the update right (`Edit-Flag`, which `Manage-Flag` satisfies) on the flag's environment in the target workspace, directly or through the target workspace's team, else 403, before validation and lookup. The decision therefore depends on the body, so the update leaves the chain manager and becomes a body-reading filter, **`FlagUpdateGuardFilter`**, beside `FlagCreateGuardFilter`. **`FlagUpdateAccessManager` and `AccessAuthorizer.flagUpdate` are removed**, and the chain rule `PUT /api/v1/features/{id}` is dropped (the route falls to the authenticated-only rule, like `POST /features`; the filter is its guard, and `RouteCoverageIT` proves it). The filter acts only on `PUT` and a path of exactly `/api/v1/features/{one segment}`, after `AUTHORIZATION` like the create filter.
  - **Check order** (stops at the first answer; each denial records `USER_NOT_REGISTERED` or `MISSING_GRANT`, as the chain does):
    1. Bootstrap token: pass, no query, body not read.
    2. Load the profile (the one seam). Unregistered: deny.
    3. Stored administrator: pass, body not read, flag not read (an unknown flag gets its 404 from the service).
    4. Early refusal, `flagWriteSomewhere(EDIT_FLAG)` (direct or team, any workspace): none, deny without touching `feature_flags` and without buffering.
    5. Path id not a UUID: deny.
    6. **The one flag read:** `SELECT environment_id, workspace_id FROM feature_flags WHERE id = :id`, a persistence projection (`FlagPlacement`) replacing `findEnvironmentIdById`. A missing flag denies. `workspace_id` is the stored owner; the shares table is never read, which is how "a shared flag is decided by its owner's team only" holds. This is still the only query after the profile and still only after step 4.
    7. **Direct holder:** `permits(profile, EDIT_FLAG, flagEnvironment)`: pass without reading the body. Direct grants are organization-wide, so a direct holder already holds the right in every target workspace; their 400s and 404s are exactly stage 1's, including for a malformed body or a missing `workspaceId`.
    8. **Team-only caller:** no team row for the stored owner on the flag's environment covering `Edit-Flag`: deny. Otherwise the target matters, so the body is read: `Content-Type` must be `application/json`, else deny; buffer with `DataBufferUtils.join(body, 256 KB)`, over the limit deny; lenient parse with the application `JsonMapper`; read `workspaceId` only. Anything undecodable (malformed JSON, empty or no body, not an object), or `workspaceId` missing, null, not a text value or not a canonical UUID, **is denied 403** (fail closed; the service would answer such a body 400 and write nothing, but the filter's parse and the service's `UUID.fromString` could differ on a non-canonical text, so an unusable value is never trusted to mean "no move"). Usable: `AccessRules.flagUpdateTarget(profile, EDIT_FLAG, flagEnvironment, owner, target)` allows when `target` equals the owner, or when a team row of the target workspace on the flag's environment covers `Edit-Flag`; else deny. An unknown but well-formed target needs no lookup: no team row can match it, so a team-only caller is denied and a direct holder never reaches this step.
    9. **Allowed:** replay the buffered bytes through a `ServerHttpRequestDecorator` so the controller keeps `@RequestBody JsonNode` and sees identical bytes. Buffers are released exactly once: in the `finally` of the read, on deny and on a failed parse; the replayed body is a fresh wrapped array.
  - Only a team-only caller is ever buffered on update (administrators, bootstrap and direct holders pass without the body). A team-only caller who sends a bad body to a flag of their own workspace now gets 403 where stage 1 would have given 400 or 200; this is the fail-closed price of reading the body, and the feature-flags delta must pin it.
  - Fail closed as stage 1: every branch ends in an explicit allow or deny; an empty result is a denial; a failed profile load or flag read is not caught into an allow and surfaces as `AccessCheckFailedException`, answered 500 problem+json, with buffers released and the controller and service never reached. The stage 1 filter's HTTP-level 500 was only tested as "throws, chain not invoked" (`FlagCreateGuardFilterTest`); this change adds an HTTP-level 500 test for both filters.
  - **Shared mechanics:** the buffering, content-type test, size limit, lenient parse helper and replaying decorator are extracted from `FlagCreateGuardFilter` into one package-private `BufferedJsonBody` in `io.featurix.security`, used by both filters (two callers now; the create filter's behaviour must not change, and its existing tests are the proof). No interface, no registry.
  - The environment is immutable after create (stage 1), so it cannot change between check and write. The owner can change, so a concurrent update by someone else that moves the flag between the placement read and this caller's write is the same "request already past its check may finish" window as stage 1 freshness; it is accepted and stated in Risks.
- **Rationale:** the right to move a flag is a right in two workspaces, and only the body names the second; a chain manager cannot see it, and the stage 1 spike shows the codec answers 400 before any controller code for a bad `Content-Type`, so the check has to run before binding, as for create. Replacing the manager rather than adding a filter beside it keeps one profile load per request; the flag read stays single. Passing direct holders unbuffered keeps their answers byte-for-byte and limits the new buffering to team-only callers. Null-means-direct-only on create keeps stage 1 answers for direct holders there too.
- **Alternatives considered:**
  - *Keep `FlagUpdateAccessManager` and add a filter for the move:* two profile loads and two decision points for one write, breaking the one-query-per-request seam. Rejected.
  - *Check the move inside `FeatureFlagService`:* the codec has already bound the body, a bad `Content-Type` answers 400 first, and a refused caller would learn lookup and validation results; the order 401, 403, then 400/404 would break. Rejected.
  - *Buffer every non-administrator's update body, including direct holders:* more buffering for no decision change and a 400-to-403 change for direct holders. Rejected.
  - *Treat an unusable body `workspaceId` as "no move" for a team-only caller (let the service answer 400):* depends on the filter and `UUID.fromString` agreeing on every text. Rejected for fail-closed.
  - *Require the target right through the old owner's team too:* the spec and the owner's decision say the target needs its own right (direct, or the target's team).
  - *Look the flag's workspace up with a second query:* the flag row is already read; one projection returns both columns.
  - *Decide a team-only update on the workspace named in the body alone:* a caller could name their own workspace and edit a flag owned elsewhere. Rejected; the stored owner always decides, and the body adds the target requirement.
  - *Reveal a workspace lookup to give 400 for an unknown workspace to a team caller:* reveals existence, against the spec.

### Decision: Workspace writes and team routes are chain rules with two new managers; the team read reuses `UserReadAccessManager`
- **Choice:** Two new thin `ReactiveAuthorizationManager`s in `io.featurix.security`, each following the existing pattern (bootstrap shortcut inside `AccessAuthorizer`, `JwtAccess.tokenOf`, `Denial.deny`, `switchIfEmpty` explicit denial, repository error propagates):
  - `WorkspaceWriteAccessManager`: `AccessAuthorizer.workspaceWrite`. Used for create and delete.
  - `WorkspaceEditAccessManager`: `AccessAuthorizer.workspaceEdit(token, pathWorkspaceId)`. Used for `PUT` on a workspace and for every non-GET team route.
  - Team `GET` uses the existing `UserReadAccessManager` unchanged: the spec's read rule is the user-read rule, and one class per rule is the stage 1 pattern. Its class comment gains "and of a workspace team".
  - Chain rules, first match wins, inserted before the generic rule; the existing rules are untouched:
    1. `GET /api/v1/workspaces/{workspaceId}/team/**`: `userRead`.
    2. `POST, PUT, PATCH, DELETE /api/v1/workspaces/{workspaceId}/team/**`: `workspaceEdit`.
    3. `PUT /api/v1/workspaces/{workspaceId}`: `workspaceEdit`.
    4. `POST, PUT, PATCH, DELETE /api/v1/workspaces/**`: `workspaceWrite` (create, delete, and routes that have no handler, as the admin rules guard `PATCH` today).
    5. `/api/v1/**` authenticated (unchanged), which now covers only reads.
  - Path pattern `.../team/**` also matches `.../team`, so `POST` and `PUT` on `/team` reach the manager and then routing: an administrator gets the 405 the spec states, others 403.
  - A malformed `workspaceId` in the path is not a decision input: it is passed as null, so only direct rights count, and the caller is refused or passes to the codec's 400. A forbidden caller therefore never gets 404 or 400 (spec order).
  - **Reasons logged:** a caller whose token matches no user (including a client-credentials token): `user not registered`; a registered caller without the right: `missing grant`. These routes are not administrator-only, so `not an administrator` is not used for them. The closed `DenialReason` and `FailureReason` sets do not change. The refused workspace write line carries request id, method, path and reason and no token or identity, as stage 1.
  - **Controller and service:** `WorkspaceController` and `WorkspaceService` need no change for the gate (rules are in the chain, so a refusal precedes body binding and the `If-Match` parse). `WorkspaceService.create` inserts nothing for the team.
- **The read asymmetry, decided: keep it as specified; do not widen the read.**
  - A registered user whose only `Manage-Workspace` comes through W's team may write W's team (and edit W) but gets 403 on `GET /team` (spec scenario "A team-only manager cannot read teams").
  - *Why keep:* the owner confirmed it (Round 2 Q5, Playback 5); the read rule is one rule shared with the user registry, so the model stays "a team never grants read of identities"; closing it changes four spec items (a scenario, the "Team access rules" requirement, the api-authentication read rule and its scenarios) and would need a third, workspace-aware read manager.
  - **Owner decision (confirmed): keep `GET /team` 403 for a team-only manager, as specified.**
  - *What it does not protect, stated plainly:* the write routes return the team body (200 with the whole team, spec), so a team-only manager sees the user identities of their own workspace's team in every write response. The asymmetry therefore hides the registry and other workspaces' teams from them, and not their own team. Identity is not PII (stage 1 Q26) and the exposure is bounded to the workspace they manage, so it is accepted by the owner's decision.
- **Alternatives considered:**
  - *One manager with a mode:* the workspace `DELETE` has the `workspaceId` variable but must not count the team, so the mode would have to be passed from the chain anyway; two small classes read better and test per rule.
  - *Method security or a service check:* runs after body and path binding, so a non-permitted caller with a bad body gets 400 (enable-jwt-auth rejected it, stage 1 rejected it).
  - *Default-deny for every unlisted write under `/api/v1/**`:* would turn 404 and 405 into 403 across the API. Rejected, as stage 1; the route-coverage test is the net.
  - *Check that the workspace exists in the manager:* reveals existence to a refused caller. Not done; team rows carry workspace ids, so no lookup is needed to decide.

### Decision: The team API, the 409 for Admin, and the response shape
- **Choice:** Package `io.featurix.team` in `featurix-api` (`WorkspaceTeamController`, `WorkspaceTeamService`, `TeamResponse`, `TeamAssignmentResponse`, `TeamMapper`, reusing the `IdNameResponse` shape of the user body for role and environment), `io.featurix.core.team` in core (`TeamAssignment`, `WorkspaceTeam`, `AdminNotAssignableToTeamException`), and `io.featurix.team` in persistence (`TeamAssignmentWriter` with explicit `INSERT ... ON CONFLICT DO NOTHING` and `DELETE`, `TeamRepository` with the joined read, `TeamAssignmentForeignKey`). The controller has `GET /api/v1/workspaces/{workspaceId}/team`, and `PUT` and `DELETE /api/v1/workspaces/{workspaceId}/team/assignments/{userId}/{roleId}/environments/{environmentId}`; it holds no rule.
- **Read:** one joined statement from `workspaces` left-joined to the team rows, `users`, `roles` and `environments`, ordered by `lower(u.identity COLLATE "C")`, `u.id`, `lower(r.name COLLATE "C")`, `e.name` (the user body's collation convention). Zero rows is an unknown workspace (404); one row with null assignment columns is an empty team. The body is `workspaceId` and `assignments` of `{user{id,identity}, role{id,name}, environment{id,name}}`; names are read at request time so a rename shows with no write. No `ETag`, no timestamps.
- **Add (`PUT`):** the transaction above; after the four locks and the existence results, **Admin refusal**: `TeamRules.requireAssignable(roleId)` in core throws `AdminNotAssignableToTeamException` (a `FeaturixDomainException`, as `AdminRoleGrantRemovalException`), mapped in `ApiExceptionHandler` to 409 `application/problem+json` through a new `ProblemFactory` method whose `detail` says that Admin cannot be assigned through a team, with no stack trace or class name. Order (owner decision, confirmed): unknown workspace, user, role or environment (404) come first, then Admin (409), then the insert, so a request naming `Admin` and an unknown user is 404. The spec is silent on this precedence, so the specs must pin it with a scenario, and it matches the rest of the API (404 before 409). The insert's result (1 or 0) does not change the answer: idempotent add is 200 either way; the response is the team read in the same transaction.
- **Remove (`DELETE`):** same locks and 404s, no Admin check (an `Admin` team row cannot exist, so removing it is an idempotent 200), `DELETE` of the exact row, 200 with the team body.
- **Status mapping, all through existing handlers except the one new:** `WorkspaceNotFoundException`, `UserNotFoundException`, `RoleNotFoundException`, `EnvironmentNotFoundException`: 404; malformed UUID in the path: 400 (path variables are `UUID`, bound before the method, as for users); `AdminNotAssignableToTeamException`: 409; 403 and 401 come from the chain before any of these.
- **Rationale:** mirrors `UserService.addAssignment` and the controller layout, so reviewers see the same shape; the team body is one snapshot (as role and user reads).
- **Alternatives considered:**
  - *409 for Admin before the 404 checks:* could be decided from the path alone and is cheaper, but it differs from the repository's ordering and the owner chose 404 first. Rejected.
  - *400 for Admin:* the spec states 409.
  - *Return the whole team on read paged or by user:* unpaged like users; team size is an open question (proposal).
  - *Touch the workspace's `updated_at` or version on a team change:* the owner said the body and `ETag` do not change (Round 2 Q6).

### Decision: Route-coverage test, classification and the fail-closed tests grow with the new managers
- **Choice:** `RouteCoverageIT` stops skipping workspace routes. Classes: administrator-only (as now); flag; **workspace-write** (`POST`, `DELETE` on `/api/v1/workspaces/**`); **workspace-edit** (`PUT /workspaces/{id}` and every team write); and a separate list of guarded **reads** (`GET /api/v1/users/**`, `GET .../team`). Every write route must answer 401 without a token and 403 for a token matching no user (with a `{}` body, so 403 precedes validation), and the count assertion becomes "every mapped write route is classified" (guarded equals all routes, no workspace exemption). A new write mapping that matches none of the classes fails with "unclassified write route", as in stage 1. Unit tests per new manager follow stage 1's requirement: collaborator returns empty (deny, reason set), collaborator errors (error propagates, controller and service not reached). The create filter's tests are extended; `FlagUpdateAccessManagerTest` is replaced by `FlagUpdateGuardFilterTest` (one case per check step above, including empty collaborator, errored collaborator, size limit, wrong `Content-Type`, replay of identical bytes and buffer release), and `findEnvironmentIdById` becomes `findPlacementById`. `RouteCoverageIT` keeps `PUT /features/{id}` in the flag class, so removing the chain rule is covered: it must still answer 401 without a token and 403 for a token matching no user.
- **Rationale:** the workspace exemption was the one documented hole in stage 1; closing it is the point of this change.
- **Alternatives considered:** *Derive the class from the chain's matchers:* tests the chain with itself. Rejected.

## Structure

```mermaid
flowchart TD
    Req([Request with bearer token]) --> Chain["SecurityWebFilterChain<br/>token check, 401"]
    Chain -->|"writes on roles, users, environments, workflows"| AdminMgr["AdministrationAccessManager"]
    Chain -->|"GET users"| UserMgr["UserReadAccessManager"]
    Chain -.->|"PUT features by id, PLANNED: replaces FlagUpdateAccessManager"| UpdateFilter["FlagUpdateGuardFilter<br/>PLANNED, buffers body for team-only callers"]
    Chain -->|"POST features"| CreateFilter["FlagCreateGuardFilter<br/>MODIFIED"]
    Chain -.->|"GET team PLANNED rule"| UserMgr
    Chain -.->|"POST, DELETE workspaces PLANNED"| WsWrite["WorkspaceWriteAccessManager<br/>PLANNED"]
    Chain -.->|"PUT workspace, team writes PLANNED"| WsEdit["WorkspaceEditAccessManager<br/>PLANNED"]
    Chain -->|"other reads"| Ctl["Controllers"]
    CreateFilter -->|"allowed: body replayed"| Ctl
    UpdateFilter -.->|"allowed: body replayed if read"| Ctl
    AdminMgr --> Auth["AccessAuthorizer<br/>MODIFIED"]
    UserMgr --> Auth
    CreateFilter --> Auth
    UpdateFilter -.-> Auth
    WsWrite -.-> Auth
    WsEdit -.-> Auth
    Auth -->|"bootstrap role in roles claim: allow, no query"| Allow([allowed])
    Auth -->|"identity claim, one statement, direct plus team rows"| Repo["UserRepository.findAccessRows<br/>MODIFIED"]
    Auth -->|"flag update: environment and owner"| FlagRepo["FeatureFlagRepository<br/>placement by id MODIFIED"]
    Auth -->|"profile and request facts"| Rules["AccessRules, AccessProfile<br/>MODIFIED, featurix-core"]
    Rules --> Allow
    Rules -->|"denied with reason"| Deny([403 problem, reason logged])
    Allow --> Svc["Services: validation, 404, write"]
    Svc -.-> TeamSvc["WorkspaceTeamService<br/>PLANNED"]
    TeamSvc -.-> TeamTbl[("workspace_team_assignments<br/>PLANNED, cascades from workspaces,<br/>users, roles, environments")]
    classDef planned stroke-dasharray:5 5,stroke:#888,fill:#fafafa;
    class WsWrite,WsEdit,UpdateFilter,TeamSvc,TeamTbl planned;
```

Solid boxes exist in code today; those marked MODIFIED exist and change. Dashed boxes and edges are PLANNED: none is built yet. The team `GET` rule reuses the existing `UserReadAccessManager`. `FlagUpdateAccessManager` exists today and is removed by this change; its role passes to the planned `FlagUpdateGuardFilter`. The flag-update path also reads the flag placement through `FeatureFlagRepository` (see the Decision), drawn as before.

Module touch list:
- **featurix-core:** `io.featurix.core.access` (`AccessProfile`, `AccessRules`); `io.featurix.core.team` (`TeamAssignment`, `WorkspaceTeam`, `TeamRules`, `AdminNotAssignableToTeamException`).
- **featurix-persistence:** `UserRepository.findAccessRows` and `AccessRow`; `FeatureFlagRepository` (`findPlacementById`, `FlagPlacement`); `WorkspaceRepository.lockSharedById`; `io.featurix.team` (writer, repository, row, `TeamAssignmentForeignKey`); changelog `008`.
- **featurix-api:** `io.featurix.security` (`AccessAuthorizer`, `FlagCreateGuardFilter`, new `FlagUpdateGuardFilter` and `BufferedJsonBody`, `FlagUpdateAccessManager` removed, the two new managers, `SecurityConfiguration` with the `PUT /features/{id}` rule dropped and the new filter registered after `AUTHORIZATION`); `io.featurix.team`; `ApiExceptionHandler` and `ProblemFactory` (one mapping); `docs/api/featurix.openapi.yaml`.
- **Layering check:** `featurix-api` calls core and persistence; persistence imports nothing from api and holds no rule (the `CHECK` repeats an API rule as a constraint, like `ck_users_identity`, and decides nothing); core imports nothing from Spring or persistence. `WorkspaceTeamService` depends on repositories, not on `WorkspaceService`, `UserService`, `RoleService` or `EnvironmentService`, so no cycle; the workspace, user, role and environment services do not depend on it.

## Data & Contracts

**Table (new):** `workspace_team_assignments`, as in Decisions. No existing table changes.

| Route | Method | Result |
| :-- | :-- | :-- |
| `/api/v1/workspaces` | POST | 201 as today; now 403 unless administrator or direct `Manage-Workspace` |
| `/api/v1/workspaces/{id}` | PUT | 200 as today; 403 unless administrator, direct `Manage-Workspace`, or `Manage-Workspace` through that workspace's team |
| `/api/v1/workspaces/{id}` | DELETE | 204 as today; 403 unless administrator or direct `Manage-Workspace` (a team grant does not count); 409 for flags; no 409 for the team |
| `/api/v1/workspaces/{id}/team` | GET | 200 `{workspaceId, assignments[]}`; 403 unless administrator or direct `Manage-Workspace` on any environment; 404 unknown workspace; 400 malformed id |
| `/api/v1/workspaces/{id}/team` | POST, PUT | 403 for others; 405 for an administrator |
| `/api/v1/workspaces/{id}/team/assignments/{userId}/{roleId}/environments/{environmentId}` | PUT | 200 team body, idempotent; 403 as team write; 404 unknown workspace, user, role or environment; 409 `Admin`; 400 malformed id |
| same | DELETE | 200 team body, idempotent; 403, 404, 400 as above |

Team write rule: administrator, direct `Manage-Workspace` on any environment, or `Manage-Workspace` through that workspace's team. Flag write bodies and statuses are unchanged; flag writes gain only the team way to be allowed. All 401 and 403 precede every other status (fixed order). `docs/api/featurix.openapi.yaml` gains the team routes, the 403 responses on workspace writes (marked breaking) and the team `403`/`409` texts.

## Risks / Trade-offs

- **A team-only caller moves a flag out of, or into, a workspace** (closed by owner decision). -> `FlagUpdateGuardFilter` requires the update right in the target workspace too (Decisions); direct holders already hold it everywhere, as in stage 1. Tests: team-only move to a workspace the caller has no team right in (403, flag unchanged), move to one they do (200), same-owner update (200), unusable body (403).
- **Buffering on the update path.** A team-only caller's update body is buffered (at most 256 KB) and parsed twice; a decorator or release mistake could leak buffers or hand the controller an empty body. Administrators, bootstrap and direct holders are never buffered, so their statuses are unchanged. -> Contract tests for a team-only caller on each failure kind (valid, malformed JSON, `text/plain`, empty, no body, over 256 KB: all 403) and an allowed request that reaches the controller with identical bytes; a buffer-release check, which stage 1 argued from code and never counted, so a release-counting test is added for both filters.
- **A team-only caller's bad update body is now 403, not 400.** It is the price of fail-closed parsing. -> Called out for the feature-flags delta to pin; direct holders are unaffected.
- **The owner changes between the placement read and the write** (a concurrent move by another caller). -> The same window as stage 1's "a request already past its check may finish"; the spec constrains only later requests. Stated, not mitigated; `If-Match` still lets a caller detect a concurrent change.
- **Team-only manager sees their own team's identities through write responses** while `GET /team` is 403 (owner confirmed keeping it). -> Bounded to their workspace; identity is not PII (stage 1 Q26); see the decision above.
- **Breaking workspace writes.** Callers and suites using tokens with no grants get 403. -> Documented in OpenAPI and the proposal; existing workspace integration, contract and e2e suites (`AbstractWorkspaceIT` and its subclasses, `WorkspaceControllerContractTest`, Playwright specs) must switch to the bootstrap token or an assigned user; no new test infrastructure.
- **A new write route left unguarded.** -> `RouteCoverageIT` no longer exempts workspaces (Decisions).
- **A team grant counted where it must not be** (administrator, user read, workspace create or delete, another workspace's flag, a shared flag). -> Structural: team rows live in their own list, read only by the three team rules; unit tests per rule assert the negatives (spec scenarios), and an integration test for each.
- **Privilege escalation through a team:** a team-only manager can assign any non-`Admin` role on any environment to anyone in their own workspace's team, including a role with `Manage-Flag` or `Manage-Workspace`, so they can add more managers to their own workspace. This is what "write a team" means; `Admin` is blocked in the service and the database, and team rights never reach another workspace or the org-wide rules. Accepted.
- **Extra rows per profile load** (team rows for every workspace the user belongs to, loaded even for routes that cannot use them). -> Bounded by assignments times eight; indexed by user. Not measured; the performance-test artifact sets a baseline and any target stays PROPOSED until measured. The cache seam is unchanged.
- **Lock order and cascade deadlocks reasoned, not measured.** -> Collision tests assert outcomes only (add against role, environment, user and workspace delete: add 200 or 404, delete 204, never 5xx).
- **Per-request cost of a flag create or update for a registered non-administrator:** one profile statement, plus one flag placement read on update (same as stage 1); a team-only update also buffers and parses the body. Not measured. A workspace write or a team route costs one profile statement; no flag or workspace lookup is made to decide.

## Migration Plan

1. Back up the database (the migration only adds a table, but the release also gates writes).
2. No new configuration: the identity claim and bootstrap role from stage 1 are reused. The real identity provider and claim shape remain unconfirmed.
3. Deploy; Liquibase runs changeset 018 at start-up. The API gate and the table ship together: an older instance would still serve open workspace writes and would not read team rows, so deploy without a rolling overlap, as stage 1.
4. Smoke checks: `GET /actuator/health` is 200; with the bootstrap token, `GET /api/v1/workspaces/{globalId}/team` is 200 with `assignments` `[]`; a token matching no user gets 403 on `POST /api/v1/workspaces` and 200 on `GET /api/v1/workspaces`.
5. Tell callers: workspace writers need an administrator, a direct `Manage-Workspace` assignment, or the bootstrap token (breaking).

Rollback: revert the application image and roll Liquibase back one changeset (018, dropping `workspace_team_assignments` and every team assignment), or restore the backup. Rolling the image back without the database step leaves an unused table and is harmless; rolling the database back with the new image running would make every team query fail, so roll the image back first.

## Open Questions

The three questions the design raised were answered by the owner and are recorded as decisions: the flag owner move is closed (Decisions, flag create and update); `GET /team` stays 403 for a team-only manager (Decisions, workspace routes); 404 comes before 409 when adding `Admin` (Decisions, team API). The specs must carry matching scenarios: the target-workspace right on a move, the 403 for a team-only caller's unusable update body, and the 404-before-409 precedence.

Carried over, unchanged: expected team size per workspace and number of workspaces (deferrable: the read is unpaged, as for users); the real identity provider and claim shape; transport security.
