# Environments and Pipelines

Environments, promotion pipelines, and approval gates. Environment management is delivered; promotion pipelines, approval gates, and version history are planned and not built.

## Overview

The platform keeps the list of environments (the stages a release passes through, such as Dev, Test, Stage and Production). Today it is offered to other software only: there are no screens, no sign-in or permission check, and no history of changes or removals. Environments have no promotion order yet.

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

### Journey: Remove an environment
1. A user removes an environment, optionally stating which version they last saw.
2. If that version is out of date, the removal is refused and the environment stays.
3. Removing an environment that does not exist is reported as not found.

## Business rules

| ID | Rule | Introduced by |
| :-- | :-- | :-- |
| BR-01 | A new installation starts with four environments, with these name / description pairs: Dev / Development, Test / Test, Stage / Stage, Production / Production. They can be changed or removed like any other. | environment-api |
| BR-02 | An environment name is required, is 1 to 36 characters and cannot be only spaces. | environment-api |
| BR-03 | Environment names are unique, and capital letters and surrounding spaces count: `Dev`, `dev` and ` Dev ` are three different names. Names are kept exactly as entered. | environment-api |
| BR-04 | A description is optional and at most 500 characters. | environment-api |
| BR-05 | A change or removal that states an out-of-date version is refused. One that states no version goes ahead, and can overwrite someone else's change. The exception: if other changes to the same environment keep getting in the way, the platform gives up on the change and asks the user to try again. | environment-api |
| BR-06 | A request that is badly formed or contains details the platform does not recognise is refused as a whole. | environment-api |
| BR-07 | Environments can currently be viewed and managed without signing in. This is temporary, until access control is delivered. | environment-api |

## Feature status

| Feature | Business outcome | Status |
| :-- | :-- | :-- |
| Environment management | Define and manage environments and their stages | delivered |
| Promotion pipelines | Promote a feature through environments in one step | planned |
| Approval gates | Require approval before a production promotion | planned |
| Concurrent-update safety | Prevent silent overwrites with version checks and conflict detection | in progress — delivered for environments only, when the user states the version they saw |
| Version history | Keep a version history for each feature | planned |
