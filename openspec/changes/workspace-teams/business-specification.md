# Business Specification: workspace-teams

> Per-change record. It states only what this change adds to or alters in the product. It is merged into the living ledger (`docs/spec/workspaces.md`, `docs/spec/feature-flags.md`, `docs/spec/dashboard-access.md`). Non-technical on purpose.

## 1. Functional Overview

Each workspace now has one team. The team has no name and no description and cannot be created or removed on its own: it exists as long as its workspace does, and it starts empty. An administrator, or a manager, puts registered users into the team by giving each a role on an environment. Those users then hold that role's responsibilities on the feature flags that workspace owns, in addition to anything they already hold directly. Nothing the team grants reaches another workspace's flags, not even a flag shared with the team's workspace.

At the same time, workspace changes stop being open to every signed-in caller. Creating, changing and removing workspaces now needs an administrator or a user holding Manage-Workspace in their own right. **This breaks any caller who changes workspaces today without such rights: they will now be refused as not permitted.** Viewing workspaces stays open to every signed-in caller.

Not built and out of scope: team names or descriptions, several teams per workspace, screens, a record of who changed a team, remembering access decisions for speed, and any meaning for Approve-Propagation.

## 2. Active Operational Journeys

### Journey: Build a workspace's team
1. An administrator, or a user holding Manage-Workspace for that workspace, picks a workspace, a registered user, a role and an environment, and gives the user that role on that environment through the workspace's team.
2. Giving the same assignment again succeeds and changes nothing. A user may hold several roles in one team and may be in the teams of several workspaces.
3. An unknown workspace, user, role or environment is reported as not found and nothing changes.
4. The role Admin cannot be given through a team: the request is refused as a conflict and nothing changes. Not-found is reported ahead of this refusal, so the conflict is only reported when all four exist.
5. Taking an assignment away succeeds whether or not it was held, and touches no other assignment and none of the user's direct assignments.

### Journey: Review a workspace's team
1. An administrator, or a user holding Manage-Workspace directly on at least one environment, asks for a workspace's team.
2. The answer lists each assignment (user, role, environment) ordered by user identity ignoring capital letters, then user, role name, environment name, showing current names.
3. A team with nobody in it shows an empty list. An unknown workspace is reported as not found.
4. A user who holds Manage-Workspace only through a team gets refused as not permitted when reading, even for their own workspace's team, though they may change it (BR-94).
5. Everyone else is refused as not permitted, including for a workspace that does not exist.

### Journey: Work on a workspace's flags as a team member
1. A user who holds, through the workspace's team, Manage-Flag on an environment can define flags owned by that workspace for that environment; Edit-Flag or Manage-Flag lets them change such flags.
2. The same user gets nothing on another workspace's flags, on a flag only shared into their workspace, or on another environment.
3. Team rights and direct rights are added together.
4. An assignment given or taken away decides the very next change the user makes.

### Journey: Move a flag to another workspace
1. A user who can change the flag asks to give it a new owning workspace.
2. Besides the right to change the flag where it is, the user needs Edit-Flag or Manage-Flag on the flag's environment in the new workspace: held directly, or through the new workspace's team.
3. Without it the request is refused as not permitted before the details are checked or the flag is looked up.
4. A user who holds the right directly is not affected and keeps the earlier outcomes for unknown or malformed workspaces.

### Journey: Create, change or remove a workspace (changed)
1. An administrator, or a user holding Manage-Workspace directly on at least one environment, creates, changes or removes a workspace.
2. A user who holds Manage-Workspace only through a workspace's team may change that workspace, but may not create or remove any workspace.
3. Everyone else is refused as not permitted before anything is checked, so an unknown workspace is also reported as not permitted.
4. Removing a workspace also removes its team and its assignments; users, roles and environments stay. A team with assignments never blocks the removal; a workspace owning or sharing a flag still cannot be removed.

### Journey: Remove a user, role or environment (changed)
1. Removing a user, a role or an environment also removes the matching team assignments in every workspace.
2. A removal that is refused leaves the team assignments as they were.

## 3. Business Rules

New rules (IDs are explicit so they merge into the ledger unchanged):

| ID | Rule | Introduced by |
| :-- | :-- | :-- |
| BR-88 | Every workspace, Global and those that existed before this change included, has exactly one team. A team has no name, no description and no identity of its own; it is created and removed with its workspace, starts empty, and the workspace's own details and version never change when the team does. | workspace-teams |
| BR-89 | A team assignment is a registered user, a role and an environment, held through one workspace. Repeating an assignment, or taking away one that is not there, succeeds with no change. An unknown workspace, user, role or environment is not found. A user may hold several assignments and be in several teams. Taking away a team assignment touches no other assignment and no direct one. | workspace-teams |
| BR-90 | Admin cannot be given through a team, and a team assignment never makes anyone an administrator; being an administrator stays a direct, organisation-wide status. Not-found is reported before this refusal. Taking Admin away through a team succeeds and changes nothing. | workspace-teams |
| BR-91 | Through a workspace's team, a user holds the effective responsibilities of the assigned role on the assigned environment, only on decisions about feature flags owned by that workspace and on changing that workspace (BR-93). Team and direct rights are added together. A flag owned by another workspace, including one shared with the team's workspace, is not decided by that team. A user's own assignments listing does not show team assignments. | workspace-teams |
| BR-92 | Moving a flag to another owning workspace also needs Edit-Flag or Manage-Flag on the flag's environment in the new workspace, held directly or through the new workspace's team; administrators are always allowed. Anyone else is refused as not permitted before details are checked and before the flag or workspace is looked up. A caller who holds the right directly is unaffected. A caller who holds it only through teams and sends no readable new workspace is also refused. | workspace-teams |
| BR-93 | Creating or removing a workspace needs an administrator or Manage-Workspace held directly on at least one environment. Changing a workspace also accepts Manage-Workspace held through that workspace's own team. Decided by the responsibility, never by a role's name. Anyone else is refused as not permitted before anything is checked, even for a workspace that does not exist. Viewing stays open to every signed-in caller. **Breaking:** callers that changed workspaces without such rights are now refused. | workspace-teams |
| BR-94 | Changing a team's assignments needs an administrator or Manage-Workspace for that workspace, held directly or through its team. Viewing a team needs an administrator or Manage-Workspace held directly on at least one environment (the rule for the user register, BR-81), because it shows user identities; a user holding it only through a team may change their team but not view it. Everyone else is refused as not permitted before anything else is checked. | workspace-teams |
| BR-95 | Removing a user, role, environment or workspace removes the matching team assignments. A removal that collides with a team assignment ends with no assignment referring to something missing. A team with assignments never blocks a workspace removal. | workspace-teams |

Existing rules amended (same IDs; the earlier wording moves to the retired items file):

| ID | Change |
| :-- | :-- |
| BR-32 | Workspaces can be viewed by any signed-in caller; changing them is decided by BR-93. |
| BR-70 | Workspace changes are no longer open to any signed-in caller; they are decided by BR-93. |
| BR-78 | Workspace changes are decided by stored roles too (BR-93); only viewing stays open, apart from the user register. A caller with no user or no assignments can only view. |
| BR-80 | Defining and changing flags also accept rights held through the owning workspace's team (BR-91). |
| BR-34 | Unchanged in substance; a team never counts as a blocker (BR-95). |

Rules unchanged in this change: BR-72 (check order: signed in, then permitted, then validity and existence) applies to the new workspace and team checks as it does elsewhere; BR-84 (a change to assignments decides the next change) covers team assignments.

## 4. Feature Status Matrix

| Feature | Business outcome | Status |
| :-- | :-- | :-- |
| Workspace team | One unnamed team per workspace; registered users given a role on an environment through it | Delivered (for other software; no screens) |
| Team rights on flags | Team members define and change that workspace's flags with the assigned role's rights | Delivered (for other software; no screens) |
| Flag moves need a right in the new workspace | Moving a flag needs a write right in the target workspace | Delivered |
| Workspace change gating | Only administrators and Manage-Workspace holders create, change and remove workspaces | Delivered (**breaking**) |
| Team cleanup | Removing a user, role, environment or workspace removes the matching team assignments | Delivered |
| Team screens, team names, several teams per workspace | Manage teams visually; name or split teams | Planned — not built, not specified |
| Record of team changes, decision caching | Know who changed a team; faster access checks | Planned — not built |

## 5. Open Questions

| ID | Question | Owner | Related |
| :-- | :-- | :-- | :-- |
| OQ-10 | How many users are expected in a workspace's team, and how many workspaces? **Not given.** Nothing built depends on it: the team is listed in full without paging, as the user register is. Whether paging, or remembering access decisions, is needed is undecided, and no performance figure has been measured. | Sambasiva Reddy | BR-88, BR-94, OQ-8 |

Carried over unchanged: OQ-6 (real identity provider and claim shape) and OQ-7 (protection of traffic in transit).

## 6. Change Log

| Change | Date | What it added to the product |
| :-- | :-- | :-- |
| workspace-teams | 2026-12-30 | Each workspace has one team giving its users role-based rights on that workspace's flags; flag moves and all workspace changes now need rights (breaking). |
