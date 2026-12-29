# Living Product Specification

> Rolling, cumulative product ledger. Blend each change in; never purge historic behavior unless
> it is explicitly deprecated. Deprecate by marking, not deleting.
> ENTIRELY NON-TECHNICAL: never name a datastore, service, endpoint, table, queue, or topic here.

## 1. Functional Overview

This change lets the organisation define **roles**: named sets of **responsibilities**, each held for particular environments. A role has a name and a description. Six roles are provided from the first start: Admin, Developer, Tester, Team-Lead, Manager and Business-Owner. A user can list, view, create, change and remove roles, and can add or remove a single responsibility on a single environment for a role.

There are eight fixed responsibilities: View-Flag, Edit-Flag, Manage-Flag, View-Environment, View-Workflow, View-Workspace, Manage-Workspace and Approve-Propagation. "Manage" means create, edit and delete. Manage-Flag therefore includes Edit-Flag and View-Flag, and Manage-Workspace includes View-Workspace. Looking at a role shows both the responsibilities it was given and everything it effectively holds once the included ones are counted.

Every role is provided with View-Flag, View-Environment, View-Workspace and View-Workflow on every environment, and then:

- **Admin** holds all eight responsibilities on every environment. Admin is protected: it cannot be renamed or removed and cannot lose a responsibility.
- **Developer** can also manage flags on Dev.
- **Tester** can also edit flags and approve propagation on Test.
- **Team-Lead** can also edit flags and approve propagation on Test and Stage.
- **Manager** can also manage flags, manage workspaces and approve propagation on every environment.
- **Business-Owner** can also edit flags and approve propagation on Stage and Production.

Responsibilities belong to an environment itself, not to its name: renaming an environment keeps them, and removing an environment removes the responsibilities held on it.

Not part of this change: roles are only recorded. Nothing yet checks them, so no one is stopped from doing anything. Assigning people to roles, signing in, setting up the first Admin, and dashboard screens are separate, later work.

## 2. Active Operational Journeys

### Journey: Review roles (new)
1. A user asks for the roles and receives them all, ordered by name, ignoring capital letters.
2. A user can look at one role: its name, description, the responsibilities it was given per environment, the responsibilities it effectively holds, and when it was created and last changed.
3. A user can ask for the list of the eight responsibilities, each with the lesser responsibilities it includes.
4. Asking for a role that does not exist is reported as not found.

### Journey: Create a role (new)
1. A user supplies a name and a description.
2. The platform checks them against the rules. A name already used by another role, ignoring capital letters, is refused.
3. The platform adds the role with the four default view responsibilities on every environment that exists at that moment, and confirms what was stored.
4. Further responsibilities are given afterwards, one at a time.

### Journey: Change a role (new)
1. A user supplies a new name and description; both replace the old ones. The role's responsibilities are not touched.
2. The user may state the version they last saw. If it is out of date, the change is refused and nothing is altered.
3. If several rules are broken, only the first is reported, in this order: invalid details; a missing role; an out-of-date version; a changed name of Admin; a name used by another role.
4. A change to a missing role is reported as not found.

### Journey: Give or take away a responsibility (new)
1. A user picks a role, one of the eight responsibilities and one existing environment, and asks to give it or take it away.
2. Giving a responsibility the role already has, or taking away one it does not have, succeeds and changes nothing, so a repeated request is harmless.
3. The user may state the version of the role they last saw; if it is out of date the request is refused and nothing changes.
4. Taking away a responsibility never takes away another one. Giving Manage-Flag does not record Edit-Flag separately; it is counted as held through the effective view.
5. Asking about a role, responsibility or environment that does not exist is reported as not found.
6. Any request to take a responsibility away from Admin is refused and Admin stays as it was.

### Journey: Remove a role (new)
1. A user removes a role, optionally stating the version they last saw. The role goes together with its responsibilities.
2. If the version is out of date, the removal is refused and the role stays.
3. Any provided role except Admin can be removed. Removing Admin is refused.
4. Removing a role that does not exist is reported as not found.

### Journey: Protected Admin (new)
1. Admin is present from the first start and holds every responsibility on every environment.
2. Renaming Admin, or changing only its capital letters, is refused. Its description can be changed.
3. Admin cannot be removed and cannot lose a responsibility.
4. No other role can take the name Admin, in any capital letters.

### Journey: Remove an environment (changed by this change)
1. Everything in the existing journey still applies: an environment used by a workflow is still refused, an out-of-date version is still refused, and a missing environment is still reported as not found.
2. When an environment is removed, every responsibility any role held on it is removed with it. The roles themselves, and what they hold on other environments, stay as they were.
3. This does not change the version or last-changed time of any role.

## 3. Business Rules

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
| BR-63 | Every provided role other than Admin can be changed, given or relieved of responsibilities, or removed. Once access control is delivered, only Admin may do this; until then anyone who can reach the platform can. | role-api |
| BR-64 | A responsibility is tied to the environment itself, not to its name. Renaming an environment keeps every responsibility held on it and shows the new name. Removing an environment removes the responsibilities held on it, whatever role holds them, and leaves the roles and their other responsibilities in place. Neither change alters any role's version or last-changed time. If a responsibility is being given at the moment its environment is removed, the removal completes and the grant is either refused as not found or removed with the environment; a role never holds a responsibility on a missing environment. | role-api; amends environment removal |
| BR-65 | A role change, removal, or giving or taking away of a responsibility that states an out-of-date version is refused and changes nothing. Giving or taking away a responsibility that changes something, and any change to a role, moves its version on; a repeated request that changes nothing does not. A change that states no version goes ahead, but if other changes to the same role keep getting in its way, the platform gives up and asks the user to try again. | role-api |
| BR-66 | A role request that is badly formed, too large to accept, or contains details the platform does not recognise (such as responsibilities supplied while creating or changing a role) is refused as a whole, and nothing changes. | role-api |
| BR-67 | Roles can currently be viewed and managed without signing in, and they are only recorded: no part of the platform checks them yet. This is temporary, until access control is delivered. | role-api |

## 4. Feature Status Matrix

| Feature | Business outcome | Status |
| :-- | :-- | :-- |
| Role definitions | Create, view, change and remove named roles with a name and description | In progress: specified, not yet built |
| Fixed responsibilities | Eight predefined responsibilities, each viewable with what it includes | In progress: specified, not yet built |
| Responsibilities per environment | Give or take away a responsibility for a role on a single environment; see what a role effectively holds | In progress: specified, not yet built |
| Provided roles | Admin, Developer, Tester, Team-Lead, Manager and Business-Owner ready on a new installation | In progress: specified, not yet built |
| Protected Admin | Admin cannot be renamed, removed or stripped of responsibilities | In progress: specified, not yet built |
| Environment removal clears role responsibilities | Removing an environment also removes the responsibilities held on it | In progress: specified, not yet built |
| Role-based access | Restrict actions by user role | Planned: nothing checks roles yet |
| Assigning people to roles, first Admin | Put users into roles and set up the first Admin | Planned: later change |

## 5. Change Log

| Change | Date | What it added to the product |
| :-- | :-- | :-- |
| role-api | 2026-12-29 | Roles with per-environment responsibilities, six provided roles and a protected Admin (specified, in progress); removing an environment removes its responsibilities. |

## Open points

- **OQ-5 (deferred; owner Sambasiva Reddy):** once users can be put into roles, must the platform always keep at least one Admin user? Deferred to the later change that assigns users to roles.
- **Status basis.** Nothing is built yet. Every row above is marked in progress or planned, not delivered; it moves to delivered only after the work is done and checked.
- **Names with spaces.** The provided roles Team-Lead and Business-Owner use hyphens, because the name rule (BR-57) does not allow spaces.
- **Later environments.** An environment added after the first start gives no role any responsibility, including Admin (BR-60). Confirmed by the user as intended.
