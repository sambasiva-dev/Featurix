# Interview: user-access-control

Recorded from an explore-mode conversation with the owner (Sambasiva Reddy). This change is
stage 1 of 2. Stage 2 (`workspace-teams`: teams, team members, team-to-workspace role
assignments, Manager/Admin gating of workspace create/edit/delete) is OUT of scope here and
depends on this change.

## From the repo
- `roles` spec: roles CRUD and per-environment grants exist; responsibilities are a fixed
  read-only list of eight; "defines roles only; nothing enforces them yet". Seeded roles:
  Admin, Business-Owner, Developer, Manager, Team-Lead, Tester. Admin cannot be renamed,
  deleted or lose grants. `Manage-Flag` implies `Edit-Flag` + `View-Flag`; `Manage-Workspace`
  implies `View-Workspace`. Grants are bound to environment id.
- `api-authentication` spec: JWT bearer on every `/api/v1/**`; any valid token may call every
  route except POST/PUT/DELETE under `/api/v1/roles/**`, which need `featurix-admin` in the
  configured roles claim (default `roles`); seeded `Admin` role is explicitly unrelated to
  authorization; claim names configurable; client-credentials tokens validated like user tokens.
- `workspaces` spec: workspace CRUD with protected `Global`; no authorization beyond a valid token.
- `environments` spec: environments are the scope unit of grants.
- There is no user entity; identity exists only as JWT claims. There is no team concept.
- OPEN in config.yaml: real identity provider and claim shape unconfirmed.

### Q1: By "responsibilities", do you mean roles and their grants (a), or the eight responsibilities themselves becoming admin-creatable (b)?
**A:** (a). Responsibilities stay the fixed list of eight; admins manage roles and grants.

### Q2: Is the stored role the source of truth for authorization?
**A:** To keep it simple, the stored role is the source of truth for authorization.

### Q3: Where do users come from?
**A:** The user's identity comes from the JWT token's identity provider, but an admin can add the list of users via the UI.

### Q4: Is a team a Featurix entity, and what is its scope?
**A:** Team is workspace-specific and should be a Featurix-owned entity. (Teams belong to stage 2.)

### Q5: How do assignments relate to environments? Option 1: assignment = (user, role, environment); effective rights = the role's grants on that environment, only where assigned on that environment. Option 2: assignment = (user, role).
**A:** Option 1.

### Q6: Do direct user assignments apply org-wide while team assignments apply only inside their workspace? Does Manage-Workspace on any environment allow workspace create/edit/delete?
**A:** "yes workspace is not tied to environment. if user has grant Edit-Flag can update the flag for those environment. Manage-Flag can create, update and delete the flags for those environment." Direct assignments org-wide / team assignments workspace-only was proposed as default and not contradicted (assumed). Workspace gating itself belongs to stage 2.

### Q7: How is the first admin bootstrapped?
**A:** Bootstrap admin is a token with the JWT role `featurix-admin`. This must be configured in application properties.

### Q8: Which token claim identifies a user?
**A:** The identity key should be configured in application configuration.

### Q9: What may an unregistered valid token do?
**A:** An unregistered valid token has view-only access.

### Q10: Client-credentials (server-to-server) tokens have no user. How do they get feature flags?
**A:** Keep it simple: allow GET of feature flags of any workspace for any valid token.

### Q11: Split into two changes?
**A:** Yes, split. This change is stage 1.

## Defaults recorded by the explorer (owner may change in design)
- The bootstrap `featurix-admin` token acts as Admin always (not only until a stored admin exists); simplest rule and break-glass access.
- A registered user with no assignments is view-only, same as an unregistered user.
- Reads (GET) on any `/api/v1` route stay open to any valid token; every write needs a stored
  grant (via the user's assignments) or the bootstrap claim.

## Open questions (owner: Sambasiva Reddy)
- Which claim is the identity key by default (`sub`, `oid`, or email) -- configurable, but a default must be chosen and tied to the unconfirmed identity provider.
- Exact mapping from write routes to required responsibilities for flags, workflows, environments (flags: Edit-Flag update, Manage-Flag create/update/delete per environment; other resources not yet decided).
- Failure/edge cases (duplicate users, deleting a user or role that has assignments, removing the last stored admin) not yet discussed.
- Non-functional: expected user count, per-request authorization lookup cost/caching, audit of assignment changes -- not yet discussed.
- Risk triggers hit (derived from rules, to confirm): auth/RBAC/security, persistence schema/migration, public REST contract change (BREAKING: writes previously open now need grants), production configuration -> Review Depth escalated.

## Playback
Stage 1 adds admin-managed users and per-environment role assignments (user, role, environment),
and makes stored roles the authorization source of truth. A token with the configured
`featurix-admin` role claim bootstraps as Admin. Any valid token, registered or not (including
client-credentials tokens with no user), can read everything, including feature flags of any
workspace; every write requires a stored grant on the relevant environment (Edit-Flag updates
flags, Manage-Flag creates/updates/deletes them) or the bootstrap claim, else 403. The identity
claim used to match a token to a registered user is configuration. Responsibilities stay fixed.
Teams and workspace gating are stage 2. Confirmed by the owner via "yes" to the capture offer.

## Round 2 decision
### Q12: Should environment, workflow and workspace writes need a stored grant in this change?
**A:** Option A (as recommended): gate environment and workflow writes in this change; workspace writes stay open here and are gated in stage 2 (`workspace-teams`). Provisional mapping, proposed by the explorer and not yet confirmed by the owner: environment writes need an administrator; workflow writes need an administrator or `Approve-Propagation` on at least one environment.

## Round 3 decisions
### Q13: Provisional mapping for workflow writes (admin, or Approve-Propagation)?
**A:** "only admin can delete the workflow. Approve-Propagation is another grant which is not used for now but will create a separate spec for this." So `Approve-Propagation` plays no part in this change (a separate future spec will define it). Delete is admin-only. The explorer reads this as: ALL workflow writes (create, update, delete) are admin-only for now -- NOT confirmed for create/update; owner to confirm.

### Q14: What is the default identity claim?
**A:** No default in code. The identity claim comes from an application property, because different identity providers use different claims to find the user. The owner prefers it configurable. (Resolves open question 1: the claim is a required setting; startup fails if it is unset.)

## Round 4 decisions
### Q15: Workflow create/update/delete and environment writes -- who?
**A:** Workflow create, update and delete: Admin only. Environment writes: admin only. (Confirms the Round 3 reading and removes "still to be confirmed".)

### Q16: Flag writes -- which environment is checked?
**A:** "Flag is tied to workspace and environment. Whoever has permission on environment can create." Owner chose Option A: add the environment to the flag in THIS change (create/update take an `environmentId`, responses show it, write checks use that exact environment). This replaces the provisional "responsibility on at least one environment" rule. Flag reads stay open to any valid token.

### Q17: Non-functional points (caching, audit)?
**A:** Caching and audit will be defined in future specs. Out of scope here.

### Roles Purpose line
Housekeeping, not a decision: the explorer edits the `roles` Purpose sentence "nothing enforces them yet" by hand at archive.

## Open details the author must settle provisionally and list (owner not yet asked)
- Is a flag's environment immutable after create, or changeable on update (changing would need rights on both environments)?
- Name uniqueness: per workspace (as today) or per workspace + environment.
- Existing flags with no environment: migration default (none exist yet if the Flag API is unimplemented -- check docs/spec/feature-flags.md and the code).
- Deleting an environment that flags use: block with 409 like workflows, or cascade.

## Round 5 decisions
### Q18: Flag name uniqueness -- per workspace, or per workspace and environment?
**A:** Per workspace and environment. The same flag name may exist in different environments of one workspace; it must be unique within one workspace + environment. (Replaces the provisional "unchanged, per workspace" choice.)

## Round 6 decisions (design review)
### Q19: Migration precondition
**A:** Accepted: migration fails only when flags exist that need `Dev` and `Dev` is absent (an empty install is not blocked).
### Q20: Remove an assignment with unknown role or environment
**A:** Accepted: 404, same as add. Needs a scenario.
### Q21: `Admin` on one environment
**A:** Accepted: a user assigned `Admin` on any one environment is an administrator everywhere (as specced).
### Q22: Who may read the user list?
**A:** Not open to any valid token. Admin and Manager can see the users (`GET /api/v1/users` and one user, and a user's assignments). Other valid tokens, including client-credentials tokens and unregistered/other users, get 403. Explorer's reading (to confirm): "Manager" means holding `Manage-Workspace` on at least one environment (the seeded Manager role holds it), not the role name, because role names are renamable; administrators always pass. All other reads (roles, flags, environments, workflows, workspaces) stay open to any valid token.
### Q23: Smaller design choices
**A:** Accepted: 403 for a non-admin with a bad/missing `environmentId` on flag create; update naming a different environment is always `ENVIRONMENT_IMMUTABLE`.

## Round 7 decisions (confirmations)
### Q24: Manager reading of the user-registry rule
**A:** Confirmed: "Manager" means holding `Manage-Workspace` (by grant, not role name).
### Q25: Scope of `Admin`
**A:** Confirmed: Admin is for the organization, not specific to an environment or workspace. A user assigned `Admin` is an administrator everywhere. (Assignments still carry an environment as the schema shape; it has no narrowing effect for `Admin`.)
### Q26: Is the stored user identity PII?
**A:** No. The identity is not PII.

## Round 8 decision (apply-phase spike, tasks 1.1 and 1.2)
Spike results (Spring Security 7.2.1, throwaway test, deleted): (a) a denial reason stored as an exchange attribute by a `ReactiveAuthorizationManager` is readable in the access-denied handler (same exchange, `AccessDeniedException`) -- the design's approach holds; (b) a missing token gives 401 from the entry point before any manager runs; (c) a manager returning `Mono.empty()` ALLOWS the request (200) -- fail-open; a manager error gives an unhandled 500. `@RequestBody Mono<JsonNode>` runs the handler before decoding and does not change admin outcomes for malformed JSON, empty body or no body (same status and problem type), BUT a wrong `Content-Type` (`text/plain`) is rejected with 400 `unsupported-media-type` before the controller method runs, so a non-admin would get 400, not 403 (breaks UAC-D-13 and "403 before validation").
### Q27: How to guard `POST /api/v1/features`, whose environment is in the body?
**A:** Option B: a web filter for `POST /api/v1/features` buffers the body (bounded by the existing 256 KB limit), reads `environmentId` leniently, and decides before routing; the controller keeps its plain `@RequestBody JsonNode` and is unchanged. Replaces the controller-guard / `Mono<JsonNode>` design. Also: every authorization manager and the filter must end in an explicit allow or deny (never an empty result); a lookup failure fails closed with a 5xx, never allows.
