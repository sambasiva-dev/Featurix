# Living Product Specification

> Rolling, cumulative product ledger. Blend each change in; never purge historic behavior unless
> it is explicitly deprecated. Deprecate by marking, not deleting.
> ENTIRELY NON-TECHNICAL: never name a datastore, service, endpoint, table, queue, or topic here.

## 1. Functional Overview
<!-- What this system does for the business, in plain language. -->

This change lets a user define a workflow: a named, ordered path of existing environments that a release is meant to follow, such as Dev, then Stage, then Production. A user can list, view, change and remove workflows. A workflow only records the path. Nothing is moved along it yet; promotion and approval gates are not part of this change, and neither are per-project pipelines, audit history, the dashboard or the starter SDK.

The same change protects environments: an environment that any workflow uses cannot be removed until no workflow uses it. Renaming an environment shows its new name in every workflow that uses it, without changing those workflows.

Workflows are open to anyone without signing in, as environments are, until access control is delivered.

## 2. Active Operational Journeys
<!-- One block per journey, in business steps. -->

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
4. Removing a workflow that does not exist is reported as not found.

### Journey: Remove an environment (changed by this change)
1. A user removes an environment, optionally stating which version they last saw.
2. If that version is out of date, the removal is refused and the environment stays.
3. If any workflow uses the environment, the removal is refused. The refusal names each such workflow in name order, and the environment and those workflows stay as they were.
4. Once no workflow uses the environment, it can be removed. If a removal collides with a workflow being saved at the same moment, one of the two completes and the other is refused; a workflow never ends up naming a missing environment.
5. Removing an environment that does not exist is reported as not found.

## 3. Business Rules

| ID | Rule | Introduced by |
| :-- | :-- | :-- |
| BR-01 | A new installation starts with four environments, with these name / description pairs: Dev / Development, Test / Test, Stage / Stage, Production / Production. They can be changed or removed like any other, unless a workflow uses them (see BR-14). | environment-api; amended by workflow-api |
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
| BR-19 | Workflows can currently be viewed and managed without signing in. This is temporary, until access control is delivered. | workflow-api |
| BR-20 | When a workflow change breaks several rules, only the first failing rule is reported, in this order: invalid details; a missing workflow; an out-of-date version; a missing or repeated environment; a name used by another workflow. A version statement that cannot be read is refused even when the workflow does not exist. | workflow-api |
| BR-21 | A new installation starts with no workflows. | workflow-api |

## 4. Feature Status Matrix
<!-- Delivered only when it actually is. Mark planned work as planned. -->

| Feature | Business outcome | Status |
| :-- | :-- | :-- |
| Workflow definition | Define named, ordered paths through existing environments; list, view, change and remove them | Delivered |
| Protected environment removal | An environment in use by a workflow cannot be removed, and the refusal names those workflows | Delivered |
| Workflow version checks | A workflow change or removal stating an out-of-date version is refused and changes nothing | Delivered |
| Promotion pipelines | Moving a release along a workflow, one step at a time (not part of this change) | Planned |
| Approval gates | Require approval before a production promotion (not part of this change) | Planned |

## 5. Change Log

| Change | Date | What it added to the product |
| :-- | :-- | :-- |
| workflow-api | 2026-12-27 | Workflows define an ordered path through existing environments; an environment used by a workflow cannot be removed. |

## Open points

- **Per-project pipelines.** The README's "Workflow & Environment Pipelines" section mentions per-project pipeline stages. This change does not deliver them, and the living ledger does not list them, so no Planned row was added there. Decide whether they should get a Planned row.
- **Rollback window.** While the workflow records exist, an earlier build that does not know about workflows fails with a server error when an environment that a workflow uses is removed. This is a deployment matter (see design.md, Migration Plan); it is recorded here because it changes what a user sees during a rollback.
- **Status basis.** The Delivered statuses rest on tasks.md (all 20 tasks marked done) and e2e-test.md (recorded as run against a live API). This specification step did not re-run the test suite.
