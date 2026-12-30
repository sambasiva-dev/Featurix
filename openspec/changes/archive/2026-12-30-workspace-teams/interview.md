# Interview: workspace-teams

Stage 2 of 2 of the access work. Stage 1 (`user-access-control`, archived at
`openspec/changes/archive/2026-12-30-user-access-control/`) fixed the decisions carried forward
below. No answers have been received yet; Round 1 is open.

## From the repo
- Stage 1 recorded the stage 2 scope: Featurix-owned teams that belong to a workspace (Q4, "Team is
  workspace-specific and should be a Featurix-owned entity"), team members (users), team-to-workspace
  role assignments, and Manager/Admin gating of workspace create/edit/delete (Q6, Q12).
- Q6 (stage 1): direct user assignments apply org-wide, team assignments only inside their
  workspace (proposed as default, "not contradicted (assumed)", so NOT confirmed by the owner).
  "Workspace is not tied to environment."
- `users` spec (delivered): users are registered by `identity`; an assignment is (user, role,
  environment); effective grants are the role's grants on the assigned environment only.
  `Admin` is organization-wide; a stored administrator is a user assigned `Admin` on any environment.
- `api-authentication` spec: workspace writes need only a valid token today ("Workspace writes
  still need only a valid token", scenario 201 for a token with no roles). Reads stay open to any
  valid token except `/api/v1/users/**` (administrator or `Manage-Workspace` on at least one
  environment). Fixed check order 401, 403, then validation or 404. The bootstrap token always
  acts as Admin. Assignment changes apply to the very next request.
- `workspaces` spec: create/update/delete with ETag/`If-Match`; names 5 to 35 characters, unique
  ignoring case; protected `Global` (cannot be created, renamed or deleted); delete is refused with
  409 when a feature flag is owned by or shared with the workspace.
- Seeded `Manager` holds `Manage-Workspace` on all four environments; `Manage-Workspace` implies
  `View-Workspace`. `Admin` holds every responsibility. Role names can be renamed, so stage 1
  decided "Manager" by grant, never by role name (Q24).
- Ledgers: `docs/spec/dashboard-access.md` row "Teams and workspace change gating: planned, later
  stage (`workspace-teams`)"; `docs/design/featurix-api.md` records workspace writes as open until
  stage 2. There is no team concept anywhere in the code or specs.
- Stage 1 deferred caching, audit of assignment changes and the `Approve-Propagation` grant to
  future specs (Q17, Q13). The identity is not PII (Q26). Open in `config.yaml`: the real identity
  provider and claim shape.

## Round 1 questions (open)
### Q1: What is a team, and what rules do its fields follow?
(Recommended default offered: a team has `name` and `description`, belongs to exactly one
workspace, name rules copied from workspaces, ETag/`If-Match`. NOT accepted, see the answer.)

**A:** "we don't need to give team name or description. the idea is we should field as team and assign users to it with role so that the workspace feature flags will have permissions to users based on the role assigned"

Only Q1 was answered. The owner did not accept or reject the defaults offered for Q2 to Q8; they
stay open and are re-asked in Round 2 below, adjusted to this answer.

### Q2: How do teams relate to workspaces, including Global and workspace delete?
(Round 1 text, superseded by Round 2 Q2 to Q7.) Open. Recommended: teams may exist in any workspace including `Global`; deleting a team is allowed
and removes its members and assignments; deleting a workspace that still has teams is refused with
409 naming the teams (like the feature-flag refusal), with no cascade.
### Q3: Who can be a team member, and how many teams can one user join?
Open. Recommended: only registered users; a user may be in many teams, including several in one
workspace; members are added and removed by id (idempotent, 404 for unknown parent, like
assignments); deleting a user removes their memberships.
### Q4: What is a team-to-workspace role assignment?
Open. Recommended: (team, role, environment) inside the team's own workspace, mirroring user
assignments; a member's rights are the union of direct assignments (org-wide) and the team's
assignments (only for that workspace's flags). `Admin` cannot be assigned to a team (administrator
stays a direct, organization-wide status).
### Q5: Do team rights change flag authorization in this change?
Open. Recommended: yes. A flag write is allowed when the caller holds the grant on the flag's
environment directly, or through a team of the flag's owning workspace. (This changes the flag
write rule from stage 1, so it is a BREAKING-adjacent change to `feature-flags` and
`api-authentication`.) Alternative: teams only store assignments and do not affect any decision
yet.
### Q6: Who may create, edit and delete workspaces?
Open. Recommended: an administrator, or a user holding `Manage-Workspace` on at least one
environment directly ("Manager" by grant, as Q24); team-assigned `Manage-Workspace` allows edit of
that team's workspace only. Everyone else gets 403 before validation or lookup (order 401, 403,
validation or 404). Reads stay open. Marked BREAKING for callers that write workspaces today.
### Q7: Who may manage teams, members and team assignments, and who may read them?
Open. Recommended: writes need an administrator, or `Manage-Workspace` for that team's workspace
(direct or through a team of it). Reads of teams and members need the same rule as reading users
(administrator or `Manage-Workspace` on at least one environment), because members are user
identities; everyone else gets 403.
### Q8: Non-functional, risk and artifact plan
Open. Recommended: risk triggers hit are auth/RBAC, persistence schema and migrations, public REST
contract (BREAKING); Review Depth `escalated`; all four post-apply artifacts Included; caching and
audit stay deferred (as Q17); no data migration is needed for existing workspaces. Also, please give
the expected number of teams and members per workspace, or record it as an open question.

## Round 2 questions (open)
The Q1 answer removes the team's own name and description. The wording "field as team" is
ambiguous in the record (possibly "define a team" or "a team field"), so Round 2 Q1 restates it.
Q2 to Q8 of Round 1 are re-asked below only where the answer changes them or leaves them open.

### Q1 (Round 2): Is this the model?
Open. Restated: a workspace has a team. The team has no name and no description. Registered users
are assigned to it with a role (and, because grants are per environment, an environment). Those
users then hold that role's grants on the flags OF THAT WORKSPACE, in addition to anything they
hold directly. QUESTION inside it: is there exactly ONE unnamed team per workspace (the team is
the workspace's list of assigned users, created and deleted with it), or can one workspace have
several unnamed teams? With no name or description, several teams could not be told apart.
Recommended: exactly one per workspace, no team id and no separate team resource; routes sit under
the workspace.
### Q2 (Round 2): What exactly is an assignment in the team?
Open. Recommended: (user, role, environment) held through one workspace, mirroring user
assignments, same rules: only registered users; add and remove idempotent, 404 for an unknown
workspace, user, role or environment; one user may hold several roles and be in several workspaces'
teams; deleting a user, role, environment or workspace removes the matching rows; `Admin` cannot be
assigned through a team (administrator stays a direct, organization-wide status, Q25 stage 1).
### Q3 (Round 2): Which decisions do team assignments change?
Open. Recommended: flag create and update only. A flag in workspace W is writable when the caller
holds `Manage-Flag` (create) or `Edit-Flag` (update) on the flag's environment either directly
(org-wide, stage 1) or through a team assignment in W; rights are the union. A flag shared into
another workspace is decided by its OWNING workspace only. Reads, environment, workflow, role and
user rules do not change. This changes the stage 1 flag write rule (`api-authentication`,
`feature-flags`).
### Q4 (Round 2): Who may create, edit and delete workspaces?
Open. Recommended: administrator, or a user holding `Manage-Workspace` on at least one environment
directly (by grant, as stage 1 Q24), for create, edit and delete. A `Manage-Workspace` grant held
only through a workspace's team lets that user edit that workspace (not create, not delete). Others
get 403 before validation or lookup (401, 403, then 400/404/409/412). Reads stay open. **BREAKING**
for callers that write workspaces today. Deleting a workspace removes its team assignments (no 409
for the team; the feature-flag 409 stays).
### Q5 (Round 2): Who manages and reads team assignments?
Open. Recommended: writes need an administrator, or `Manage-Workspace` for that workspace (direct,
or through its team). Reads need an administrator or `Manage-Workspace` on at least one environment
(the user-read rule), because they expose user identities; everyone else gets 403.
### Q6 (Round 2): Should the workspace body show its team?
Open. Recommended: no. The workspace body keeps exactly its six properties and its ETag, and team
changes do not change the workspace version; the team is read through its own route.
### Q7 (Round 2): Non-functional, risk and artifact plan
Open. Recommended: risk triggers hit are auth/RBAC, persistence schema and migrations, public REST
contract (BREAKING); Review Depth `escalated`; all four post-apply artifacts Included; caching and
audit stay deferred (stage 1 Q17); no data migration (new tables only, existing workspaces start
with an empty team). Please also give expected team size per workspace, or it is recorded as an
open question for the owner.

## Round 2 answer
**A:** "all defaults"

Recorded reading: every Round 2 recommended default (Q1 to Q7) is accepted as written, including
exactly one unnamed team per workspace with no team id and no separate team resource (Q1). Expected
team size per workspace was asked in Q7 and NOT given.

## Open questions (owner: Sambasiva Reddy)
1. Expected team size (users per workspace team) and number of workspaces: not given. Deferrable;
   nothing built depends on it (the list is unpaged, as for users).
2. Still open from stage 1 and unchanged here: the real identity provider and claim shape
   (`openspec/config.yaml`), and transport security.

## Playback
1. Each workspace has exactly one team: unnamed, no description, no id of its own, created and
   deleted with the workspace; its routes sit under the workspace, and the workspace body and ETag
   do not change.
2. A team assignment is (user, role, environment) through one workspace: registered users only;
   add and remove are idempotent, 404 for an unknown workspace, user, role or environment; cleaned up
   when the user, role, environment or workspace is deleted; `Admin` cannot be assigned through a team.
3. A flag create (`Manage-Flag`) or update (`Edit-Flag`) in workspace W is allowed on the grant held
   directly (org-wide) or through W's team, as a union; only the owning workspace decides.
4. Workspace create, edit and delete need an administrator or `Manage-Workspace` on at least one
   environment directly; a `Manage-Workspace` held only through W's team allows editing W only.
   Others get 403 before validation or lookup; reads stay open. **BREAKING** for current writers.
5. Team assignment writes need an administrator or `Manage-Workspace` for that workspace; reads need
   an administrator or `Manage-Workspace` on at least one environment; others get 403.
6. Out of scope: team names, several teams per workspace, caching, audit, `Approve-Propagation`, a
   dashboard. Risk triggers: auth/RBAC, schema and migration, public REST (BREAKING); Review Depth
   `escalated`; all four artifacts Included; no data migration. Team size is an open question.
Please confirm or correct this playback.

### Playback answer
**A:** "confirm"

## Round 3 decisions (design review, the design's three open questions)
### Q8: Flag owner moves. A flag update may change `workspaceId`; should the caller also need the flag write right in the target workspace, or is the stored owner enough?
**A:** "Close it (Recommended)"

Recorded reading (the options were presented by the orchestrator): on a flag update that changes
`workspaceId`, the caller also needs the flag write right (`Edit-Flag` or `Manage-Flag` on the
flag's environment, direct or through the target workspace's team) in the target workspace; otherwise
403, decided before validation and lookup.
### Q9: Should a team-only manager (`Manage-Workspace` held only through a workspace's team) be able to read that team with GET?
**A:** "Keep 403 (Recommended)"

Recorded reading: unchanged from the specs. Reading a team needs an administrator or
`Manage-Workspace` held directly on at least one environment; a team-only manager can write
their own team but gets 403 on GET.
### Q10: Order of the 404 and 409 checks when an Admin assignment is attempted through a team.
**A:** "404 first (Recommended)"

Recorded reading: existence checks (404 for an unknown workspace, user, role or environment) come
before the 409 for assigning `Admin`; the 409 is reported only when all four parents exist.
