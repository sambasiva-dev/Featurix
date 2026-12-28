# Living Product Specification

> Rolling, cumulative product ledger. Blend each change in; never purge historic behavior unless
> it is explicitly deprecated. Deprecate by marking, not deleting.
> ENTIRELY NON-TECHNICAL: never name a datastore, service, endpoint, table, queue, or topic here.

## 1. Functional Overview

This change lets a team group its feature toggles under a **workspace**. A workspace has a name, a description and a **default workflow**: the named, ordered path of environments that the team's releases are meant to follow. A user can list, view, create, change and remove workspaces. Each workspace shows the current name of its default workflow.

The organisation also gets one protected workspace, **Global**. It exists from the first start, is shared by everyone, and its name is always Global. Its description and default workflow can be changed. It cannot be removed, and no other workspace can take its name.

The change also seeds a workflow, **Standard Release**, with the steps Dev, Test, Stage and Production in that order. It is Global's default workflow, and it cannot be removed while Global uses it.

Workflows gain one protection: a workflow that is the default of any workspace cannot be removed.

Not part of this change: the feature toggles themselves (workspaces only prepare the grouping), dashboard screens, moving a release along a workflow, and access control. Workspaces are open without signing in, as environments and workflows are, until access control is delivered.

## 2. Active Operational Journeys

### Journey: Review workspaces (new)
1. A user asks for the workspaces and receives them all, ordered by name, ignoring capital letters. Global is always among them.
2. A user can look at a single workspace: its name, description, its default workflow with that workflow's current name, and when it was created and last changed.
3. Asking for a workspace that does not exist is reported as not found.

### Journey: Create a workspace (new)
1. A user supplies a name, a description, and the default workflow the workspace will follow.
2. The default workflow must already exist.
3. The platform checks the details against the rules. A name already used by another workspace, ignoring capital letters, is refused. The name Global is refused for any workspace other than Global.
4. The platform adds the workspace and confirms what was stored, including the default workflow's name.
5. If several rules are broken, only the first is reported, in this order: invalid details; a missing default workflow; the reserved name Global; a name already in use. Nothing is added.

### Journey: Change a workspace (new)
1. A user supplies the new name, description and default workflow; all three replace the old ones.
2. The user may state the version they last saw. If it has changed since, the change is refused and nothing is altered.
3. If several rules are broken, only the first is reported, in this order: invalid details; a missing workspace; an out-of-date version; a missing default workflow; a locked name of Global; a name used by another workspace or reserved for Global.
4. A change to a missing workspace is reported as not found.

### Journey: Global workspace (new)
1. Global is present from the first start and cannot be created by a user.
2. Global's name cannot be changed; asking to rename Global, or to change only its capital letters, is refused.
3. A user can change Global's description and default workflow.
4. Global cannot be removed. The refusal says so, and Global stays as it was.

### Journey: Remove a workspace (new)
1. A user removes a workspace, optionally stating the version they last saw.
2. If that version is out of date, the removal is refused and the workspace stays.
3. Removing a workspace leaves its default workflow in place and every other workspace unchanged.
4. Removing a workspace that does not exist is reported as not found.

### Journey: Remove a workflow (changed by this change)
1. A user removes a workflow, optionally stating the version they last saw.
2. If that version is out of date, the removal is refused and the workflow stays.
3. Removing a workflow leaves every environment in place and every other workflow unchanged.
4. If any workspace uses the workflow as its default, the removal is refused. The refusal names each such workspace in name order, ignoring capital letters, and the workflow and those workspaces stay as they were.
5. If a removal collides with a workspace being saved at the same moment, one of the two completes and the other is refused. A workspace never ends up pointing at a removed workflow.
6. Removing a workflow that does not exist is reported as not found. The order of refusals is: a missing workflow; an out-of-date version; a workflow in use.

## 3. Business Rules

| ID | Rule | Introduced by |
| :-- | :-- | :-- |
| BR-22 | A workflow that is the default workflow of any workspace cannot be removed. The refusal names each such workspace in name order, ignoring capital letters. | workspace-api; amends workflow removal |
| BR-23 | A new installation starts with one workflow, Standard Release, whose steps are Dev, Test, Stage and Production in that order. It is the default workflow of Global and cannot be removed while Global uses it. Its name is reserved like any workflow name (BR-09). | workspace-api; supersedes BR-21 |
| BR-24 | A workspace name is required and is 5 to 35 characters. It may use only English letters, digits, spaces and hyphens, and must start and end with a letter or a digit. Repeated spaces or hyphens inside the name are allowed. The name is kept exactly as entered. | workspace-api |
| BR-25 | Workspace names are unique ignoring capital letters: `Payments team` and `PAYMENTS TEAM` cannot both exist. A workspace may change the capital letters of its own name, but cannot take another workspace's name. | workspace-api |
| BR-26 | A workspace description is required, cannot be blank or only spaces, is at most 255 characters (an emoji counts as two), and cannot contain a hidden null character. It is kept exactly as entered. | workspace-api |
| BR-27 | Every workspace has a default workflow, which is required and must already exist. Several workspaces may share one default workflow. A workspace shows its default workflow's current name. Renaming a workflow does not change the version or last-changed time of any workspace that uses it. | workspace-api |
| BR-28 | One Global workspace exists from the first start and is shared by the whole organisation. No user can create it or remove it. Its name is always Global. Its description and default workflow can be changed. | workspace-api |
| BR-29 | The name Global is reserved for the Global workspace: no other workspace can take it, in any capital letters. | workspace-api |
| BR-30 | A workspace change or removal that states an out-of-date version is refused and changes nothing. A change that states no version goes ahead, but if other changes to the same workspace keep getting in its way, the platform gives up and asks the user to try again. | workspace-api |
| BR-31 | A workspace request that is badly formed, too large to accept, or contains details the platform does not recognise is refused as a whole, and nothing changes. | workspace-api |
| BR-32 | Workspaces can currently be viewed and managed without signing in. This is temporary, until access control is delivered. | workspace-api |
| BR-33 | A workspace save and a workflow removal that collide at the same moment end in one of two ways: the workspace is saved and the removal is refused, or the removal completes and the workspace save is refused. A workspace never ends up with a default workflow that has been removed. | workspace-api |

BR-21 (`A new installation starts with no workflows`) is superseded by BR-23 and was retired to `docs/history/specification-retired.md` on 2026-12-28.

## 4. Feature Status Matrix

| Feature | Business outcome | Status |
| :-- | :-- | :-- |
| Workspaces | Create, view, change and remove named workspaces, each with a default workflow | Delivered |
| Global workspace | One organisation-wide workspace, always present, with a protected name | Delivered |
| Seeded Standard Release workflow | A ready-made path Dev, Test, Stage, Production on a new installation, which Global uses | Delivered |
| Protected workflow removal | A workflow that is a workspace's default cannot be removed, and the refusal names those workspaces | Delivered |
| Feature toggles in workspaces | Place feature toggles inside a workspace (not part of this change) | Planned |
| Concurrent-update safety | Prevent silent overwrites with version checks and conflict detection | In progress: delivered for environments, workflows and workspaces, when the user states the version they saw |

## 5. Change Log

| Change | Date | What it added to the product |
| :-- | :-- | :-- |
| workspace-api | 2026-12-28 | Workspaces group a team's feature toggles under a default workflow; a protected Global workspace; Standard Release is seeded; a workflow used as a workspace default cannot be removed. |

## Open points

- **BR-21 retirement** is done: the live row was removed and recorded in `docs/history/specification-retired.md`; the change-log row was added to `docs/history/specification-change-log.md`.
- **Existing installations.** The migration adds Standard Release and Global to an installation that already has workflows, so BR-21's "no workflows" starting state changes for them too. The migration halts, changing nothing, if a workflow named Standard Release already exists in any capital letters, or if one of the seeded environments Dev, Test, Stage or Production is missing. An operator must fix the data and run the migration again.
- **Status basis.** The Delivered rows rest on the ticks in `tasks.md` (all tasks, including the full-suite run in task 8.1, marked done). This step read the implementation and specifications, but did not re-run the test suite, so the status is not independently verified here.
- **Built behaviour against the specification.** Reading the code, the built rules, refusal messages and refusal order match `specs/workspaces/spec.md` and `specs/workflows/spec.md`. No difference was found. The test run is the evidence for the scenario-level claims, and it was not repeated here.
