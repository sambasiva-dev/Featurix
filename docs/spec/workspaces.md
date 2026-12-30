# Workspaces

Team workspaces that group feature toggles under a default workflow, and the protected Global workspace shared by the whole organisation. Workspaces are delivered, with a team for each one; changing a workspace needs the right responsibility.

## Overview

A workspace is a named place where a team keeps its feature toggles. Each workspace has a description and a default workflow: the ordered path of environments that the team's releases are meant to follow. A workspace shows the current name of its default workflow, so a renamed workflow is shown with its new name everywhere it is the default.

The organisation also has one workspace, Global, present from the first start. Everyone shares it. Its name never changes, and it cannot be removed. Its description and default workflow can be changed.

Workspaces are offered to other software only: there are no screens yet and no history of changes or removals. Moving a release along a workflow is not part of this component yet. Feature flags placed in workspaces are described in the feature flags component (`docs/spec/feature-flags.md`); a workspace that owns or shares a flag cannot be removed (BR-34).

Every workspace also has one team: it has no name or description, starts empty, and goes when the workspace goes (BR-88). Registered users are given a role on an environment through it and then hold that role's responsibilities on the flags the workspace owns (BR-89 to BR-91). Only administrators and holders of the Manage-Workspace responsibility can create, change or remove workspaces (BR-93); viewing stays open to every signed-in caller. Teams are described in `docs/spec/dashboard-access.md`.

## Journeys

### Journey: Review workspaces
1. A user asks for the workspaces and receives them all, ordered by name, ignoring capital letters. Global is always among them.
2. A user can look at a single workspace: its name, description, its default workflow with that workflow's current name, and when it was created and last changed.
3. Asking for a workspace that does not exist is reported as not found.

### Journey: Create a workspace
1. A user supplies a name, a description, and the default workflow the workspace will follow. The user must be an administrator or hold Manage-Workspace on at least one environment in their own right; anyone else is refused as not permitted before anything else is checked (BR-93).
2. The default workflow must already exist.
3. The platform checks the details against the rules. A name already used by another workspace, ignoring capital letters, is refused. The name Global is refused for any workspace other than Global.
4. The platform adds the workspace and confirms what was stored, including the default workflow's name.
5. If several rules are broken, only the first is reported, in this order: invalid details; a missing default workflow; the reserved name Global; a name already in use. Nothing is added.

### Journey: Change a workspace
1. A user supplies the new name, description and default workflow; all three replace the old ones. The user must be an administrator or hold Manage-Workspace on at least one environment in their own right; holding it only through a team is not enough, and anyone else is refused as not permitted before anything else is checked (BR-93).
2. The user may state the version they last saw. If it has changed since, the change is refused and nothing is altered.
3. If several rules are broken, only the first is reported, in this order: invalid details; a missing workspace; an out-of-date version; a missing default workflow; a locked name of Global; a name used by another workspace or reserved for Global.
4. A change to a missing workspace is reported as not found.

### Journey: Global workspace
1. Global is present from the first start and cannot be created by a user.
2. Global's name cannot be changed. Asking to rename Global, or to change only its capital letters, is refused.
3. A user can change Global's description and default workflow.
4. Global cannot be removed. The refusal says so, and Global stays as it was.

### Journey: Remove a workspace
1. A user removes a workspace, optionally stating the version they last saw. The user must be an administrator or hold Manage-Workspace on at least one environment in their own right; holding it only through a team is not enough, and anyone else is refused as not permitted before anything else is checked, even for a workspace that does not exist (BR-93).
2. If that version is out of date, the removal is refused and the workspace stays.
3. Removing a workspace leaves its default workflow in place and every other workspace unchanged.
4. Removing a workspace that does not exist is reported as not found.
5. A workspace that owns a feature flag, or has a feature flag shared with it, cannot be removed. The refusal names those flags as `NAME (Environment)`, in name order (BR-34).
6. Removing a workspace removes its team and the team's assignments; the users, roles and environments involved stay. A team with people in it never blocks the removal (BR-95).

## Business rules

| ID | Rule | Introduced by |
| :-- | :-- | :-- |
| BR-24 | A workspace name is required and is 5 to 35 characters. It may use only English letters, digits, spaces and hyphens, and must start and end with a letter or a digit. Repeated spaces or hyphens inside the name are allowed. The name is kept exactly as entered. | workspace-api |
| BR-25 | Workspace names are unique ignoring capital letters: `Payments team` and `PAYMENTS TEAM` cannot both exist. A workspace may change the capital letters of its own name, but cannot take another workspace's name. | workspace-api |
| BR-26 | A workspace description is required, cannot be blank or only spaces, is at most 255 characters (an emoji counts as two), and cannot contain a hidden null character. It is kept exactly as entered. | workspace-api |
| BR-27 | Every workspace has a default workflow, which is required and must already exist. Several workspaces may share one default workflow. A workspace shows its default workflow's current name. Renaming a workflow does not change the version or last-changed time of any workspace that uses it. | workspace-api |
| BR-28 | One Global workspace exists from the first start and is shared by the whole organisation. No user can create it or remove it. Its name is always Global. Its description and default workflow can be changed. | workspace-api |
| BR-29 | The name Global is reserved for the Global workspace: no other workspace can take it, in any capital letters. | workspace-api |
| BR-30 | A workspace change or removal that states an out-of-date version is refused and changes nothing. A change that states no version goes ahead, but if other changes to the same workspace keep getting in its way, the platform gives up and asks the user to try again. | workspace-api |
| BR-31 | A workspace request that is badly formed, too large to accept, or contains details the platform does not recognise is refused as a whole, and nothing changes. | workspace-api |
| BR-32 | Workspaces can be viewed by any signed-in caller; creating, changing and removing them is decided by BR-93; see BR-68 to BR-71 in `docs/spec/dashboard-access.md`. | enable-jwt-auth; amended by workspace-teams |
| BR-33 | A workspace save and a workflow removal that collide at the same moment end in one of two ways: the workspace is saved and the removal is refused, or the removal completes and the workspace save is refused. A workspace never ends up with a default workflow that has been removed. | workspace-api |
| BR-34 | A workspace that owns a feature flag, or has a feature flag shared with it, cannot be removed. The refusal names every such flag as `NAME (Environment)`, because one name can exist in several environments. If the flags it owns or shares stop being so at the moment the removal is being refused, the removal is tried again, up to 10 times; if it is still refused each time, the platform asks the user to try again. Global is refused first, as always. A team never blocks a removal (BR-95). | feature-flag-api; see feature flags BR-50 |
| BR-88 | Every workspace, Global and those that existed before teams included, has exactly one team. A team has no name, no description and no identity of its own; it is created and removed with its workspace, starts empty, and the workspace's own details and version never change when the team does. | workspace-teams |
| BR-93 | Creating, changing or removing a workspace needs an administrator or Manage-Workspace held in the user's own right on at least one environment. Manage-Workspace held through a workspace team grants nothing: a team exists only to manage feature flags on specific environments. The responsibility decides, never a role's name. Anyone else is refused as not permitted before anything is checked, even for a workspace that does not exist. Viewing stays open to every signed-in caller. **Breaking:** callers that changed workspaces without such rights are now refused. | workspace-teams |

## Feature status

| Feature | Business outcome | Status |
| :-- | :-- | :-- |
| Workspaces | Create, view, change and remove named workspaces, each with a default workflow | Delivered |
| Global workspace | One organisation-wide workspace, always present, with a protected name | Delivered |
| Feature toggles in workspaces | Place feature flags inside a workspace, owned or shared (see the feature flags component) | Delivered |
| Workspace change gating | Only administrators and Manage-Workspace holders create, change and remove workspaces (breaking for callers without those rights) | Delivered (for other software; no screens) |
| Workspace team | One unnamed team per workspace, removed with it (see the dashboard and access component) | Delivered (for other software; no screens) |
