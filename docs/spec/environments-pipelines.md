# Environments and Pipelines

Environments, workflows, promotion pipelines, and approval gates. Environment management and workflow definition are delivered; moving a release along a workflow, promotion pipelines, approval gates, and version history are planned and not built.

## Overview

The platform keeps the list of environments (the stages a release passes through, such as Dev, Test, Stage and Production). Today it is offered to other software only: there are no screens and no history of changes or removals. Environments have no promotion order yet. Workflows are offered the same way. A workflow is a named, ordered path through existing environments that a release is meant to follow; defining one moves nothing along it, and moving a release along a workflow is planned.

## Journeys

### Journey: Review environments
1. A user asks for the environments and receives them all, ordered by name.
2. A user can look at a single environment: its name, description, when it was created and when it was last changed.
3. Asking for an environment that does not exist is reported as not found.

### Journey: Add an environment
1. A user supplies a name and, optionally, a description.
2. The platform adds the environment and confirms what was stored.
3. A name already in use, or details that break the rules, are refused with an explanation and nothing is added.

### Journey: Change an environment
1. A user supplies the new name and description; both replace the old ones, so leaving out the description clears it.
2. The user may state which version of the environment they last saw. If it has changed since, the change is refused and nothing is altered.
3. A change to a missing environment, or to a name used by another environment, is refused.

### Journey: Review workflows
1. A user asks for the workflows and receives them all, ordered by name, ignoring capital letters.
2. A user can look at a single workflow: its name, description, its steps in order, and when it was created and last changed.
3. Each step shows its environment's current name. If an environment is renamed, every workflow using it shows the new name, and those workflows keep their version and last-changed time.
4. Asking for a workflow that does not exist is reported as not found.

### Journey: Define a workflow
1. A user supplies a name, a description, and an ordered list of two to ten environments that already exist.
2. The platform checks the name, description and list against the rules. A name already used by another workflow, ignoring capital letters, is refused.
3. The platform adds the workflow and confirms what was stored, with its steps in the order given.
4. If any detail breaks a rule, the workflow is refused with an explanation and nothing is added.

### Journey: Change a workflow
1. A user supplies the new name, description and full ordered list; all three replace the old ones.
2. The user may state the version they last saw. If it has changed since, the change is refused and nothing is altered.
3. If a change breaks several rules, only the first failing rule is reported, in this order: invalid details, a missing workflow, an out-of-date version, a missing or repeated environment, a name used by another workflow.

### Journey: Remove a workflow
1. A user removes a workflow, optionally stating the version they last saw.
2. If that version is out of date, the removal is refused and the workflow stays.
3. Removing a workflow leaves every environment in place and every other workflow unchanged.
4. If any workspace uses the workflow as its default, the removal is refused. The refusal names each such workspace in name order, ignoring capital letters, and the workflow and those workspaces stay as they were.
5. If a removal collides with a workspace being saved at the same moment, one of the two completes and the other is refused. A workspace never ends up pointing at a removed workflow.
6. Removing a workflow that does not exist is reported as not found. The order of refusals is: a missing workflow; an out-of-date version; a workflow in use.

### Journey: Remove an environment
1. A user removes an environment, optionally stating which version they last saw.
2. If that version is out of date, the removal is refused and the environment stays.
3. If any workflow uses the environment, the removal is refused. The refusal names each such workflow in name order, and the environment and those workflows stay as they were.
4. If any feature flag lives in the environment, the removal is refused too, and the refusal names each flag as `NAME (Workspace)` (BR-87).
5. Once no workflow and no flag uses the environment, it can be removed. If a removal collides with a workflow being saved at the same moment, one of the two completes and the other is refused; a workflow never ends up naming a missing environment.
6. Removing an environment that does not exist is reported as not found. Only administrators can add, change or remove environments and workflows (BR-07, BR-19); anyone else is refused as not permitted before anything else is checked.
7. When an environment is removed, every role responsibility held on it and every user assignment on it is removed with it; roles and their other responsibilities stay as they were (see BR-64, BR-77).

## Business rules

| ID | Rule | Introduced by |
| :-- | :-- | :-- |
| BR-01 | A new installation starts with four environments, with these name / description pairs: Dev / Development, Test / Test, Stage / Stage, Production / Production. They can be changed or removed like any other, unless a workflow uses them (see BR-14). | environment-api; amended by workflow-api |
| BR-02 | An environment name is required, is 1 to 36 characters and cannot be only spaces. | environment-api |
| BR-03 | Environment names are unique, and capital letters and surrounding spaces count: `Dev`, `dev` and ` Dev ` are three different names. Names are kept exactly as entered. | environment-api |
| BR-04 | A description is optional and at most 500 characters. | environment-api |
| BR-05 | A change or removal that states an out-of-date version is refused. One that states no version goes ahead, and can overwrite someone else's change. The exception: if other changes to the same environment keep getting in the way, the platform gives up on the change and asks the user to try again. | environment-api |
| BR-06 | A request that is badly formed or contains details the platform does not recognise is refused as a whole. | environment-api |
| BR-07 | Environments can be viewed by any signed-in caller. Adding, changing or removing them needs an administrator (BR-71, BR-79 in `docs/spec/dashboard-access.md`); anyone else is refused as not permitted. | enable-jwt-auth; amended by user-access-control |
| BR-08 | A workflow name is required and is 5 to 35 characters. It may use only English letters, digits, spaces and hyphens, and must start and end with a letter or a digit. Repeated spaces or hyphens inside the name are allowed. The name is kept exactly as entered. | workflow-api |
| BR-09 | Workflow names are unique ignoring capital letters: `Release path` and `RELEASE PATH` cannot both exist. A workflow may change the capital letters of its own name, but cannot take another workflow's name. | workflow-api |
| BR-10 | A workflow description is required, cannot be blank or only spaces, is at most 255 characters (an emoji counts as two), and cannot contain a hidden null character. It is kept exactly as entered. | workflow-api |
| BR-11 | A workflow lists two to ten environments in a set order. The same environment cannot appear twice in one workflow. | workflow-api |
| BR-12 | Every environment in a workflow must already exist. A workflow that names a missing environment is refused, and nothing is saved. | workflow-api |
| BR-13 | An environment can be part of any number of workflows. Removing a workflow removes none of its environments. | workflow-api |
| BR-14 | An environment used by any workflow cannot be removed. The refusal names each workflow that uses it, in name order. It can be removed once no workflow uses it. | workflow-api; amends environment removal |
| BR-15 | Renaming an environment changes the name shown in every workflow that uses it, but does not change those workflows' versions or last-changed times. | workflow-api |
| BR-16 | A workflow is saved completely or not at all. If saving fails part way, nothing is saved. If an environment removal and a workflow save collide, either the workflow is saved and the removal is refused, or the environment is removed and the save is refused. A workflow never names a missing environment. | workflow-api |
| BR-17 | A workflow change or removal that states an out-of-date version is refused and changes nothing. A change that states no version goes ahead, but if other changes to the same workflow keep getting in its way, the platform gives up and asks the user to try again. | workflow-api |
| BR-18 | A request that is badly formed, too large to accept, or contains details the platform does not recognise is refused as a whole. | workflow-api |
| BR-19 | Workflows can be viewed by any signed-in caller. Defining, changing or removing them needs an administrator (BR-71, BR-79 in `docs/spec/dashboard-access.md`); anyone else is refused as not permitted. Holding Approve-Propagation gives no such right (BR-82). | enable-jwt-auth; amended by user-access-control |
| BR-20 | When a workflow change breaks several rules, only the first failing rule is reported, in this order: invalid details; a missing workflow; an out-of-date version; a missing or repeated environment; a name used by another workflow. A version statement that cannot be read is refused even when the workflow does not exist. | workflow-api |
| BR-22 | A workflow that is the default workflow of any workspace cannot be removed. The refusal names each such workspace in name order, ignoring capital letters. | workspace-api; amends workflow removal |
| BR-87 | An environment in which any feature flag lives cannot be removed. The refusal names each flag as `NAME (Workspace)`, and the environment and flags stay as they were. A workspace removal refused because of flags names each as `NAME (Environment)` (BR-34). | user-access-control; amends environment removal |
| BR-23 | A new installation starts with one workflow, Standard Release, whose steps are Dev, Test, Stage and Production in that order. It is the default workflow of Global and cannot be removed while Global uses it. Its name is reserved like any workflow name (BR-09). | workspace-api; supersedes BR-21 |

## Feature status

| Feature | Business outcome | Status |
| :-- | :-- | :-- |
| Environment management | Define and manage environments and their stages | delivered |
| Workflow definition | Define named, ordered paths through existing environments that a release is meant to follow; list, view, change and remove them. Moving a release along a path is planned under promotion pipelines | delivered |
| Protected environment removal | An environment in use by a workflow cannot be removed, and the refusal names those workflows | delivered |
| Environment removal clears role responsibilities | Removing an environment also removes the role responsibilities held on it (BR-64) | delivered |
| Protected environment removal for flags | An environment in which flags live cannot be removed, and the refusal names those flags | delivered |
| Administrator-only environment and workflow changes | Only administrators add, change or remove environments and workflows | delivered |
| Protected workflow removal | A workflow that is the default of a workspace cannot be removed, and the refusal names those workspaces | delivered |
| Seeded Standard Release workflow | A ready-made path Dev, Test, Stage, Production on a new installation, which the Global workspace uses | delivered |
| Promotion pipelines | Promote a feature through environments in one step | planned |
| Approval gates | Require approval before a production promotion | planned |
| Concurrent-update safety | Prevent silent overwrites with version checks and conflict detection | in progress — delivered for environments, workflows and workspaces, when the user states the version they saw |
| Version history | Keep a version history for each feature | planned |
