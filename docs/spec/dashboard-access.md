# Dashboard and Access

The visual dashboard, roles, and role-based access. The dashboard is `planned` — nothing is built yet. Role definitions and role-based access for other software are `delivered`: callers must prove who they are, and only holders of the administrator permission can change roles. Assigning people to roles, dashboard sign-in screens and enforcing each role's per-environment responsibilities are `planned` and not built.

## Overview

The organisation defines roles: named sets of responsibilities, each held for particular environments. There are eight fixed responsibilities (View-Flag, Edit-Flag, Manage-Flag, View-Environment, View-Workflow, View-Workspace, Manage-Workspace, Approve-Propagation); "Manage" means create, edit and delete and includes the lesser responsibilities for that kind of item. Six roles are provided from the first start: Admin, Developer, Tester, Team-Lead, Manager and Business-Owner. Roles are offered to other software only: there are no screens. Every caller, person or other system, must prove who they are before using the platform (BR-68). Who may change roles is decided by the administrator permission held by the caller (BR-71), not by the roles and responsibilities stored here; those are recorded but not yet used to decide anything. Assigning people to roles is planned and not built.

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
1. A caller holding the administrator permission creates, changes or removes a role, or gives or takes away a responsibility.
2. A signed-in caller without that permission is refused as not permitted, and nothing changes.
3. Any signed-in caller can view roles and responsibilities.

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
| BR-70 | Any signed-in caller can view and manage environments, workflows, workspaces and feature flags, and can view roles and responsibilities. Roles and responsibilities stored in the platform play no part in this decision. | enable-jwt-auth |
| BR-71 | Only callers holding the administrator permission can create, change or remove a role, or give or take away its responsibilities. A signed-in caller without it is refused as not permitted and nothing changes. The permission must be held exactly as named; it is separate from the stored role called Admin, which grants no access. Every provided role other than Admin can still be changed, given or relieved of responsibilities, or removed by such a caller (Admin stays protected, BR-62). | enable-jwt-auth |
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
| Role-based access | Callers must prove who they are; only administrators change roles and their responsibilities | delivered (for other software; no screens) |
| Dashboard sign-in screens | People sign in through the dashboard | planned — not built |
| Per-environment responsibility enforcement | Each role's responsibilities decide what a caller may do on each environment | planned — not built; stored responsibilities are not yet checked |
| Assigning people to roles, first Admin | Put users into roles and set up the first Admin | planned — later change |

## Open questions

| ID | Question | Owner | Related |
| :-- | :-- | :-- | :-- |
| OQ-6 | Which identity provider will the organisation really use, and what exactly does its proof of identity contain? Not confirmed; to be settled before production. | Sambasiva Reddy | BR-69, BR-71 |
| OQ-7 | How will traffic to the platform be protected in transit? Undecided. | Sambasiva Reddy | BR-68 |
| OQ-5 | Once users can be put into roles, must the platform always keep at least one Admin user? **Deferred** to the later change that assigns users to roles. | Sambasiva Reddy | BR-62 |
