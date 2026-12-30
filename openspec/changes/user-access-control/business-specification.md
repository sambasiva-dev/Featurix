# Business Specification — user-access-control

> Per-change record: what THIS change adds to the product. The living ledger (`docs/specification.md` and `docs/spec/`) carries the merged result.
> Non-technical: it describes what the business can now do.

## 1. Functional Overview

Until now any signed-in caller could change flags, environments, workflows and workspaces, and the roles stored in the platform decided nothing. This change makes the stored roles decide who may change what, and adds the people those roles are given to.

- An administrator keeps a **register of users**. Each user is recognised by one value taken from their sign-in proof.
- An administrator **gives a user a role on one environment**. The user holds that role's responsibilities on that environment only, nothing carries over to other environments.
- **Stored roles now decide changes** to feature flags, environments, workflows, roles, users and assignments. Workspace changes stay open to any signed-in caller (planned for a later stage).
- A feature flag now **lives in exactly one environment**. Its changes are checked against that environment.
- A **break-glass administrator** exists so the first administrator can be set up: a caller whose proof carries the configured administrator value always acts as Admin.

Status: delivered. Not built: dashboard screens, teams and gating of workspace changes (stage 2, `workspace-teams`), any record of who changed what or of assignment changes, caching of access decisions, flag removal, and the meaning of Approve-Propagation.

## 2. Active Operational Journeys

### Journey: Register a user
1. An administrator supplies the user's identity value (as it appears in that person's sign-in proof).
2. The user is added with no roles. A value already registered (capital letters count) is refused, and so is a blank value or one over 255 characters.
3. An administrator can list users, view one user with their roles and effective responsibilities, and remove a user. Removing a user removes their assignments.

### Journey: Give or take away a role on an environment
1. An administrator picks a user, a role and an environment and gives the role. The user then holds that role's responsibilities on that environment only.
2. Giving the same assignment again, or taking away one that is not there, succeeds and changes nothing.
3. An unknown user, role or environment is reported as not found and nothing changes.
4. The administrator can list a user's assignments, ordered by role name then environment name.
5. The next change the user makes already reflects the assignment, no waiting.

### Journey: Change a feature flag with a stored role
1. A person defines a flag naming its environment. This needs Manage-Flag on that environment.
2. A person changes a flag. This needs Edit-Flag or Manage-Flag on the flag's own environment.
3. Administrators and the break-glass administrator may do both anywhere.
4. Anyone else is refused as not permitted, before the details are checked or the flag looked up; so they learn nothing about whether the flag or environment exists.
5. A change that names a different environment than the flag's is refused; a flag never moves environment.

### Journey: Set up the first administrator
1. A caller whose proof carries the configured administrator value registers a user.
2. The caller gives that user the Admin role on any environment.
3. That user is now an administrator everywhere. The break-glass value keeps working even then, and removing the last stored administrator is allowed.

### Journey: Read the user register
1. An administrator, or a user holding Manage-Workspace on at least one environment, lists users, views one user or views a user's assignments.
2. Everyone else gets "not permitted", including other systems with no user, unregistered callers and users with no assignments, even for a user that does not exist.

### Journey: Remove an environment that flags use
1. An administrator removes an environment. If any flag lives in it, the removal is refused and names each flag as `NAME (Workspace)`.
2. Removing a workspace that is blocked by flags now names each flag as `NAME (Environment)`.

## 3. Business Rules

| ID | Rule | Introduced by |
| :-- | :-- | :-- |
| BR-76 | Users are kept in a register managed only by administrators. A user is recognised by one identity value from the sign-in proof, which is required, at most 255 characters, and compared exactly, capital letters and spaces included. A repeated identity is refused. Removing a user removes their assignments. The identity is not treated as personal data. | user-access-control |
| BR-77 | An assignment is a user, a role and an environment. The user holds the role's responsibilities on that environment only, with the lesser responsibilities each includes. A user may hold several assignments, their responsibilities combined without repeats. Repeating or removing an assignment that is not there succeeds with no change. An unknown user, role or environment is not found. Removing a role or an environment removes its assignments. | user-access-control |
| BR-78 | Stored roles decide who may change flags, environments, workflows, roles, users and assignments. Workspace changes stay open to any signed-in caller until a later stage. Viewing stays open to any signed-in caller, except the user register (BR-81). | user-access-control |
| BR-79 | Anyone assigned Admin on any one environment is an administrator everywhere. A caller whose proof carries the configured administrator value always acts as Admin, even when stored administrators exist, and needs no registration. Removing the last stored administrator is allowed. | user-access-control |
| BR-80 | Defining a flag needs Manage-Flag, and changing one needs Edit-Flag or Manage-Flag, on the flag's own environment. Administrators may do both anywhere. A caller without that is refused as not permitted before details are checked or the flag looked up. A caller whose proof names no registered user, or a user with no assignments, can only view. | user-access-control |
| BR-81 | Viewing the user register needs administrator rights or Manage-Workspace on at least one environment. This is decided by the responsibility held, never by the role's name. Everyone else, including other systems with no user, is refused as not permitted. | user-access-control |
| BR-82 | Approve-Propagation gives no right to change anything in this change; its meaning is left to a later specification. | user-access-control |
| BR-83 | The platform does not start unless it is told which part of the sign-in proof identifies a user; there is no default. The administrator value is also configurable, defaulting to `featurix-admin`. | user-access-control |
| BR-84 | A change to a user's assignments, or to a role's responsibilities, decides that user's next change. No stale decision is made. | user-access-control |
| BR-85 | A feature flag lives in exactly one existing environment, which is required when defining or changing it, and never changes afterwards. A missing or unreadable environment is refused as invalid; an unknown one is refused as unknown; naming a different one on a change is refused. Flags that existed before this change were placed in Dev. | user-access-control |
| BR-86 | A flag name is unique within one workspace and one environment; the same name may exist in other environments. A workspace sees each name once per environment, and sharing clashes only with a same-named flag in the same environment. | user-access-control |
| BR-87 | An environment that flags live in cannot be removed. The refusal names each flag as `NAME (Workspace)`. A workspace removal refused because of flags names each as `NAME (Environment)`. | user-access-control |

In the ledger BR-86 is expressed by the amended BR-39 and the flag-environment rule is BR-85 (feature flags file); BR-87 sits in the environments file. Amended in place: BR-07, BR-19, BR-53, BR-70 and BR-71 now describe stored roles (workspace rule BR-32 is unchanged); BR-14, BR-34 and BR-39 gain the environment and in-use details.

## 4. Feature Status Matrix

| Feature | Business outcome | Status |
| :-- | :-- | :-- |
| User register | Administrators add, list, view and remove users | Delivered (for other software; no screens) |
| Role assignments per environment | Give a user a role on one environment; effective responsibilities shown | Delivered |
| Role-based access for changes | Stored roles decide flag, environment, workflow, role and user changes | Delivered |
| First administrator and break-glass access | Set up the first Admin; always-available administrator | Delivered |
| Flags live in an environment | Each flag belongs to one environment, checked against that environment | Delivered |
| Protected environment removal for flags | An environment used by flags cannot be removed | Delivered |
| Workspace change gating, teams | Gate workspace changes; teams | Planned (`workspace-teams`) |
| Record of who changed what; assignment audit | Know who did what | Planned |
| Meaning of Approve-Propagation | Approval rights | Planned |

## 5. Change Log

| Change | Date | What it added to the product |
| :-- | :-- | :-- |
| user-access-control | 2026-12-30 | Users and per-environment role assignments; stored roles decide flag, environment, workflow, role and user changes; flags live in one environment. |
