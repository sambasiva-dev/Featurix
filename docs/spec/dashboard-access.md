# Dashboard and Access

The visual dashboard, roles, users and role-based access. The dashboard is `planned` — nothing is built yet. Role definitions, the user register, role assignments and role-based access for other software are `delivered`: callers must prove who they are, and stored roles decide who may change flags, environments, workflows, roles, users, workspaces and workspace teams. Each workspace has a team through which users hold roles on that workspace's flags. Dashboard sign-in screens are `planned` and not built.

## Overview

The organisation defines roles: named sets of responsibilities, each held for particular environments. There are eight fixed responsibilities (View-Flag, Edit-Flag, Manage-Flag, View-Environment, View-Workflow, View-Workspace, Manage-Workspace, Approve-Propagation); "Manage" means create, edit and delete and includes the lesser responsibilities for that kind of item. Six roles are provided from the first start: Admin, Developer, Tester, Team-Lead, Manager and Business-Owner. Roles are offered to other software only: there are no screens. Every caller, person or other system, must prove who they are before using the platform (BR-68). Administrators keep a register of users and give each user a role on a single environment; the user then holds that role's responsibilities on that environment only (BR-76, BR-77). The stored roles decide who may change flags, environments, workflows, roles, users and workspaces (BR-78, BR-93). Each workspace has one team with no name: an administrator or a direct Manage-Workspace holder gives registered users a role on an environment through it, and those users hold that role's responsibilities on that workspace's flags only, added to anything they hold directly (BR-88 to BR-91). A break-glass administrator value in the caller's proof always acts as Admin, so the first administrator can be set up (BR-79, BR-71).

## Journeys

### Journey: Review roles
1. A user asks for the roles and receives them all, ordered by name, ignoring capital letters.
2. A user can look at one role: its name, description, the responsibilities it was given per environment, the responsibilities it effectively holds, and when it was created and last changed.
3. A user can ask for the eight responsibilities, each with the lesser responsibilities it includes.
4. Asking for a role that does not exist is reported as not found.

### Journey: Create a role
1. A user supplies a name and a description.
2. A name already used by another role, ignoring capital letters, is refused.
3. The role starts with the four default view responsibilities on every environment that exists at that moment; further responsibilities are given afterwards, one at a time.

### Journey: Change a role
1. A user supplies a new name and description; both replace the old ones. Responsibilities are not touched.
2. The user may state the version they last saw; if it is out of date the change is refused and nothing is altered.
3. If several rules are broken, only the first is reported, in this order: invalid details; a missing role; an out-of-date version; a changed name of Admin; a name used by another role.

### Journey: Give or take away a responsibility
1. A user picks a role, one responsibility and one existing environment, and gives it or takes it away.
2. Giving one the role already has, or taking away one it does not have, succeeds and changes nothing.
3. An out-of-date stated version is refused. A missing role, responsibility or environment is reported as not found.
4. Taking a responsibility away from Admin is always refused.

### Journey: Remove a role
1. A user removes a role, optionally stating the version they last saw; the role goes together with its responsibilities.
2. An out-of-date version is refused. Admin cannot be removed. A missing role is reported as not found.

### Journey: Prove who you are
1. A person or another system presents proof of identity with each request.
2. If the proof is genuine, for the right organisation, meant for this platform and not expired, the request goes ahead.
3. Otherwise the request is refused as not signed in. The refusal does not say which check failed.
4. The health check needs no proof.

### Journey: Administer roles
1. An administrator creates, changes or removes a role, or gives or takes away a responsibility.
2. A signed-in caller who is not an administrator is refused as not permitted, and nothing changes.
3. Any signed-in caller can view roles and responsibilities.

### Journey: Register a user
1. An administrator supplies the user's identity value, as it appears in that person's sign-in proof.
2. The user is added with no roles. A repeated identity, a blank one or one over 255 characters is refused.
3. An administrator can list users, view one user with their roles and effective responsibilities, and remove a user, which removes their assignments.

### Journey: Give or take away a role on an environment
1. An administrator picks a user, a role and an environment and gives the role; the user holds its responsibilities on that environment only.
2. Giving the same assignment again, or taking away one that is not there, succeeds and changes nothing.
3. An unknown user, role or environment is reported as not found and nothing changes.
4. A user's assignments can be listed, ordered by role name then environment name. The next change the user makes already reflects it.

### Journey: Set up the first administrator
1. A caller whose proof carries the break-glass administrator value registers a user.
2. The caller gives that user the Admin role on any environment; the user is now an administrator everywhere.
3. The break-glass value keeps working. Removing the last stored administrator is allowed.

### Journey: Read the user register
1. An administrator, or a user holding Manage-Workspace on at least one environment, lists users, views one user or views a user's assignments.
2. Everyone else, including other systems with no user, unregistered callers and users with no assignments, is refused as not permitted, even for a user that does not exist.

### Journey: Build a workspace's team
1. An administrator, or a user holding Manage-Workspace in their own right on at least one environment (held through a team it does not count), picks a workspace, a registered user, a role and an environment, and gives the user that role on that environment through the workspace's team (BR-94).
2. Giving the same assignment again succeeds and changes nothing. A user may hold several roles in one team and may be in the teams of several workspaces (BR-89).
3. An unknown workspace, user, role or environment is reported as not found and nothing changes.
4. The role Admin cannot be given through a team: the request is refused as a conflict and nothing changes. Not found is reported ahead of this refusal (BR-90).
5. Taking an assignment away succeeds whether or not it was held; it touches no other assignment and none of the user's direct ones.
6. The next change the user makes already reflects the new or removed assignment (BR-84).

### Journey: Review a workspace's team
1. An administrator, or a user holding Manage-Workspace in their own right on at least one environment, asks for a workspace's team (BR-94).
2. Each assignment shows the user, the role and the environment with their current names, ordered by user identity ignoring capital letters, then role name, then environment name. A team with nobody in it shows an empty list; an unknown workspace is reported as not found.
3. A user who holds Manage-Workspace only through a team can neither change nor view that team and is refused as not permitted. Everyone else is refused as not permitted too, even for a workspace that does not exist.
4. A user's own assignments listing does not show team assignments (BR-91).

### Journey: Work on a workspace's flags as a team member
1. A user given, through a workspace's team, Manage-Flag on an environment can define flags owned by that workspace for that environment; Edit-Flag or Manage-Flag lets them change those flags (BR-91).
2. They get nothing on another workspace's flags, on a flag only shared into their workspace, or on another environment.
3. Team rights and the user's direct rights are added together.
4. Moving a flag to another workspace also needs a write right there (BR-92).

## Business rules

| ID | Rule | Introduced by |
| :-- | :-- | :-- |
| BR-55 | There are exactly eight responsibilities, fixed by the platform and not changeable by users: View-Flag, Edit-Flag, Manage-Flag, View-Environment, View-Workflow, View-Workspace, Manage-Workspace and Approve-Propagation. No one, Admin included, can add, change or remove a responsibility itself; Admin manages only which responsibilities each role holds on which environment. | role-api |
| BR-56 | "Manage" means create, edit and delete. Manage-Flag includes Edit-Flag and View-Flag. Manage-Workspace includes View-Workspace (there is no separate Edit-Workspace). An included responsibility counts only on the same environment. Only what was given is stored; the effective view adds what is included, without repeats. | role-api |
| BR-57 | A role name is required and is 3 to 35 characters. It may use only English letters, digits and hyphens; spaces and other characters are refused. The name is kept exactly as entered. | role-api |
| BR-58 | Role names are unique ignoring capital letters: `Developer` and `DEVELOPER` cannot both exist. A role may change the capital letters of its own name, but cannot take another role's name. This differs on purpose from environment names (BR-03), where capital letters count. | role-api |
| BR-59 | A role description is required, cannot be blank or only spaces, and is at most 255 characters. It is kept exactly as entered. | role-api |
| BR-60 | A responsibility is held on one environment at a time. A new role starts with View-Flag, View-Environment, View-Workflow and View-Workspace on every environment that exists when it is created. Environments added later give no role anything automatically, Admin included; responsibilities on them are given explicitly. | role-api |
| BR-61 | A new installation starts with six roles. All hold the four default views on Dev, Test, Stage and Production. In addition: Admin holds all eight responsibilities on all four; Developer holds Manage-Flag on Dev; Tester holds Edit-Flag and Approve-Propagation on Test; Team-Lead holds Edit-Flag and Approve-Propagation on Test and Stage; Manager holds Manage-Flag, Manage-Workspace and Approve-Propagation on all four; Business-Owner holds Edit-Flag and Approve-Propagation on Stage and Production. | role-api |
| BR-62 | Admin cannot be removed or renamed (not even by capital letters) and cannot lose any responsibility; each such request is refused and changes nothing. Its description can be changed, and giving it a responsibility it already holds succeeds without change. | role-api |
| BR-64 | A responsibility is tied to the environment itself, not to its name. Renaming an environment keeps every responsibility held on it and shows the new name. Removing an environment removes the responsibilities held on it, whatever role holds them, and leaves the roles and their other responsibilities in place. Neither change alters any role's version or last-changed time. If a responsibility is being given at the moment its environment is removed, the removal completes and the grant is either refused as not found or removed with the environment; a role never holds a responsibility on a missing environment. | role-api; amends environment removal |
| BR-65 | A role change, removal, or giving or taking away of a responsibility that states an out-of-date version is refused and changes nothing. Giving or taking away a responsibility that changes something, and any change to a role, moves its version on; a repeated request that changes nothing does not. A change that states no version goes ahead, but if other changes to the same role keep getting in its way, the platform gives up and asks the user to try again. | role-api |
| BR-66 | A role request that is badly formed, too large to accept, or contains details the platform does not recognise (such as responsibilities supplied while creating or changing a role) is refused as a whole, and nothing changes. | role-api |
| BR-68 | Every request to the platform must prove who is asking, whether a person or another system. A request with no proof, or with proof that is altered, unreadable or of the wrong kind, is refused as not signed in. Nothing, in any setup, turns this off. This change breaks anyone who used the platform without signing in. | enable-jwt-auth |
| BR-69 | Proof is accepted only if it is genuine, comes from the organisation's trusted identity provider, is for the organisation the platform is set up for, is meant for this platform, and has not expired or not yet started. A minute of clock difference either way is tolerated. Proof for another organisation or audience, expired proof or forged proof is refused as not signed in, and the refusal looks the same whatever the cause. | enable-jwt-auth |
| BR-70 | Any signed-in caller can view environments, workflows, workspaces, feature flags, roles and responsibilities. Changes to flags, environments, workflows, roles, users and workspaces are decided by stored roles (BR-78, BR-93). Viewing the user register is restricted (BR-81), and so is viewing a workspace's team (BR-94). | enable-jwt-auth; amended by user-access-control and workspace-teams |
| BR-71 | Only administrators can create, change or remove a role, or give or take away its responsibilities. An administrator is the break-glass caller (the configured administrator value held exactly as named in the proof) or a registered user assigned Admin (BR-79). A signed-in caller who is neither is refused as not permitted and nothing changes. Every provided role other than Admin can still be changed, given or relieved of responsibilities, or removed by an administrator (Admin stays protected, BR-62). | enable-jwt-auth; amended by user-access-control |
| BR-76 | Users are kept in a register managed only by administrators. A user is recognised by one identity value from the sign-in proof, which is required, at most 255 characters, and compared exactly, capital letters and spaces included. A repeated identity is refused. Removing a user removes their assignments. The identity is not treated as personal data. | user-access-control |
| BR-77 | An assignment is a user, a role and an environment. The user holds the role's responsibilities on that environment only, with the lesser ones each includes. A user may hold several assignments, combined without repeats. Repeating, or removing an assignment that is not there, succeeds with no change. An unknown user, role or environment is not found. Removing a role or an environment removes its assignments. | user-access-control |
| BR-78 | Stored roles decide who may change flags, environments, workflows, roles, users, assignments, workspaces and workspace teams. Viewing stays open to any signed-in caller, except the user register (BR-81) and workspace teams (BR-94). A caller whose proof names no registered user, or a user with no assignments, can only view. | user-access-control; amended by workspace-teams |
| BR-79 | Anyone assigned Admin on any one environment is an administrator everywhere. A caller whose proof carries the configured administrator value always acts as Admin, even when stored administrators exist, and needs no registration. Removing the last stored administrator is allowed. | user-access-control |
| BR-80 | Defining a flag needs Manage-Flag, and changing one needs Edit-Flag or Manage-Flag, on the flag's own environment, held directly or through the owning workspace's team (BR-91); administrators may do both anywhere. A caller without that is refused as not permitted before details are checked or the flag looked up, so they learn nothing about whether it exists. Removing a flag is not offered (BR-52); when it is, it will need Manage-Flag on the flag's environment. | user-access-control |
| BR-81 | Viewing the user register needs administrator rights or Manage-Workspace on at least one environment, decided by the responsibility held, never by the role's name. Everyone else, including other systems with no user, is refused as not permitted, even for a user that does not exist. | user-access-control |
| BR-82 | Approve-Propagation gives no right to change anything yet; its meaning is left to a later specification. | user-access-control |
| BR-83 | The platform does not start unless it is told which part of the sign-in proof identifies a user; there is no default. The break-glass administrator value is also configurable, defaulting to `featurix-admin`. | user-access-control; extends BR-74 |
| BR-84 | A change to a user's assignments, a team's assignments or a role's responsibilities decides that user's next change; no stale decision is made. | user-access-control; amended by workspace-teams |
| BR-89 | A team assignment is a registered user, a role and an environment, held through one workspace. Repeating an assignment, or taking away one that is not there, succeeds with no change. An unknown workspace, user, role or environment is not found. A user may hold several assignments and be in several teams. Taking away a team assignment touches no other assignment and no direct one. | workspace-teams |
| BR-90 | Admin cannot be given through a team, and a team assignment never makes anyone an administrator; being an administrator stays a direct, organisation-wide status. Not found is reported before this refusal. Taking Admin away through a team succeeds and changes nothing. | workspace-teams |
| BR-94 | Changing a team's assignments needs an administrator or Manage-Workspace held in the user's own right on at least one environment; Manage-Workspace held through a team grants nothing, because a team exists only to manage feature flags on specific environments. Viewing a team needs the same (as for the user register, BR-81), because it shows user identities. Everyone else is refused as not permitted before anything else is checked. | workspace-teams |
| BR-95 | Removing a user, role, environment or workspace removes the matching team assignments. A removal that collides with a team assignment ends with no assignment referring to something missing. A team with assignments never blocks a workspace removal; a refused removal leaves team assignments as they were. | workspace-teams |
| BR-72 | Checks run in a fixed order: signed in, then permitted, then whether the details are valid and the item exists. A caller who is refused at an earlier step learns nothing about whether an item exists or its details are valid. | enable-jwt-auth |
| BR-73 | Only the health check is open without proof. Every other address, including documentation and addresses the platform does not offer, needs sign-in first. | enable-jwt-auth |
| BR-74 | The platform does not start unless the trusted identity provider, the organisation and the intended audience are all set up. | enable-jwt-auth |
| BR-75 | Each refusal for sign-in or permission is recorded with its reason, and the proof itself is never recorded. Who did what is not recorded yet. | enable-jwt-auth |

## Feature status

| Feature | Business outcome | Status |
| :-- | :-- | :-- |
| Dashboard | Manage features, environments, pipelines, and audit history visually | planned |
| Real-time feature status | See feature status across all environments in real time | planned |
| Promotion tracking | Follow pipeline promotion with visual stage tracking | planned |
| Audit history timeline | View changes and promotions on a timeline | planned |
| Role definitions | Create, view, change and remove named roles with a name and description | delivered |
| Fixed responsibilities | Eight predefined responsibilities, each viewable with what it includes | delivered |
| Responsibilities per environment | Give or take away a responsibility for a role on a single environment; see what a role effectively holds | delivered |
| Provided roles | Admin, Developer, Tester, Team-Lead, Manager and Business-Owner ready on a new installation | delivered |
| Protected Admin | Admin cannot be renamed, removed or stripped of responsibilities | delivered |
| Role-based access | Callers must prove who they are; stored roles decide who changes flags, environments, workflows, roles and users | delivered (for other software; no screens) |
| User register | Administrators add, list, view and remove users | delivered (for other software; no screens) |
| Role assignments per environment | Give a user a role on one environment; effective responsibilities shown | delivered |
| First administrator and break-glass access | Set up the first Admin; an always-available administrator | delivered |
| Per-environment responsibility enforcement | Each role's responsibilities decide what a caller may do on each environment | delivered for flag changes and workspace changes; environment, workflow, role and user changes are administrator-only |
| Dashboard sign-in screens | People sign in through the dashboard | planned — not built |
| Workspace teams | One unnamed team per workspace; users given a role on an environment hold its responsibilities on that workspace's flags | delivered (for other software; no screens) |
| Workspace change gating | Only administrators and Manage-Workspace holders create, change or remove workspaces; a Manage-Workspace held only through a team grants nothing | delivered (breaking for callers without those rights) |
| Team screens, team names, several teams per workspace | Manage teams visually; name or split teams | planned — not built, not specified |
| Record of who changed what, assignment audit, decision caching | Know who did what; faster access checks | planned — not built |
| Meaning of Approve-Propagation | Approval rights for promotion | planned — not built |

## Open questions

| ID | Question | Owner | Related |
| :-- | :-- | :-- | :-- |
| OQ-6 | Which identity provider will the organisation really use, and what exactly does its proof of identity contain? Not confirmed; to be settled before production. | Sambasiva Reddy | BR-69, BR-71 |
| OQ-7 | How will traffic to the platform be protected in transit? Undecided. | Sambasiva Reddy | BR-68 |
| OQ-5 | Must the platform always keep at least one Admin user? **Provisionally answered:** no; removing the last stored administrator is allowed because the break-glass administrator always remains. | Sambasiva Reddy | BR-62, BR-79 |
| OQ-8 | How many users are expected, and should access decisions be remembered for speed? Not set; **deferred** to a future specification. | Sambasiva Reddy | BR-84 |
| OQ-9 | Should changes to assignments be recorded, and who made each change? **Deferred** to a future specification. | Sambasiva Reddy | BR-75 |
| OQ-10 | How many users are expected in a workspace's team, and how many workspaces? **Not given.** Nothing built depends on it: a team is listed in full, without paging, as the user register is. Whether paging or remembering access decisions is needed is undecided, and no performance figure has been measured. | Sambasiva Reddy | BR-88, BR-94, OQ-8 |
