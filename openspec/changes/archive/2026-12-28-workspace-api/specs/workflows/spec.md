## ADDED Requirements

### Requirement: Standard Release workflow exists from the start
The system SHALL provide, when freshly initialized, a workflow named `Standard Release` with a non-blank description of at most 255 characters, `ETag` `"1"`, and four `steps` in this order: `Dev`, `Test`, `Stage`, `Production`, each referring to the seeded environment of that name. It SHALL be the default workflow of the Global workspace. Apart from its protection from deletion while a workspace uses it, it SHALL behave as any other workflow.

#### Scenario: A fresh system has Standard Release
- **WHEN** a client lists workflows on a freshly initialized system
- **THEN** the response is 200 with exactly one workflow, `Standard Release`, whose `steps` names are `Dev`, `Test`, `Stage`, `Production` in that order and whose `ETag` on retrieval is `"1"`

#### Scenario: Standard Release steps use the seeded environments
- **WHEN** a client retrieves `Standard Release` and lists environments on a freshly initialized system
- **THEN** each step's `environmentId` equals the `id` of the environment with the same name

#### Scenario: Standard Release reserves its name
- **WHEN** a client creates a workflow named `STANDARD RELEASE` on a freshly initialized system
- **THEN** the response is 409 and `Standard Release` is unchanged

#### Scenario: Standard Release cannot be deleted while Global uses it
- **WHEN** a client deletes `Standard Release` on a freshly initialized system
- **THEN** the response is 409 `application/problem+json` whose `detail` contains `Global`, and `Standard Release` still exists

#### Scenario: Seeded environments are in use
- **WHEN** a client deletes the environment `Dev` on a freshly initialized system
- **THEN** the response is 409 whose `detail` contains `Standard Release`, and `Dev` still exists

### Requirement: Workflow deletion is safe against concurrent workspace saves
If collisions with workspace saves persist so that no using workspace can be named, after 10 retries a workflow delete SHALL return 409 with `title` `Concurrent update conflict`, naming no workspace, and SHALL NOT delete the workflow. A deletion colliding with a workspace save SHALL never produce a 5xx or leave a workspace referring to a missing workflow.

#### Scenario: Deletion retries are exhausted
- **WHEN** the initial delete and all 10 retries are each refused because of a workspace that is gone by the time its name is read
- **THEN** the response is 409 with `title` `Concurrent update conflict`, the `detail` names no workspace, and the workflow still exists

## MODIFIED Requirements

### Requirement: List workflows
The system SHALL return all workflows on `GET /api/v1/workflows`, without paging, as a JSON array ordered ascending by name ignoring case, each element having the workflow body properties. On a freshly initialized system the array SHALL hold only the seeded workflow `Standard Release`.

#### Scenario: Workflows are listed by name
- **WHEN** workflows `beta path` and `Alpha path` exist alongside `Standard Release` and a client lists workflows
- **THEN** the response is 200 with `Alpha path`, then `beta path`, then `Standard Release`, each with its `steps`

#### Scenario: No workflows exist
- **WHEN** a client lists workflows on a freshly initialized system, where no client-created workflow exists
- **THEN** the response is 200 with an array of one element, `Standard Release`

#### Scenario: Deleting every other workflow leaves the seeded one
- **WHEN** all workflows created by clients have been deleted and a client lists workflows
- **THEN** the response is 200 with an array of one element, `Standard Release`

### Requirement: Delete a workflow
The system SHALL delete a workflow on `DELETE /api/v1/workflows/{workflowId}` with a 204 empty response, deleting no environment and no workspace, or return 404 if it does not exist. As for update, a malformed `If-Match` (not a quoted decimal) SHALL return 412 even when the workflow is unknown. A workflow that is the default workflow of any workspace SHALL NOT be deleted: the response SHALL be 409 `application/problem+json` whose `detail` names every workspace using it. When a delete has several faults, only the first in this order SHALL be reported: malformed `If-Match` (412), unknown workflow (404), stale `If-Match` (412), workflow in use (409).

#### Scenario: Delete with a malformed If-Match on an unknown workflow
- **WHEN** a client deletes an identifier that matches no workflow with `If-Match: abc`
- **THEN** the response is 412

#### Scenario: Delete an existing workflow
- **WHEN** a client deletes a workflow that uses `Dev` and `Stage` and is the default of no workspace
- **THEN** the response is 204, retrieving the workflow returns 404, and `Dev` and `Stage` still exist

#### Scenario: Delete of an unknown workflow
- **WHEN** a client deletes an identifier that matches no workflow
- **THEN** the response is 404 `application/problem+json`

#### Scenario: Delete of a workflow in use is refused
- **WHEN** workspaces `Payments team` and `Search team` have workflow `Release path` as their default and a client deletes `Release path`
- **THEN** the response is 409 `application/problem+json` whose `detail` contains `Payments team` and `Search team`, and `Release path` and both workspaces are unchanged

#### Scenario: Stale If-Match on a workflow in use
- **WHEN** a workflow used as a workspace default has `ETag` `"2"` and is deleted with `If-Match: "1"`
- **THEN** the response is 412 and the workflow still exists

#### Scenario: Unknown workflow is reported before the in-use refusal
- **WHEN** a client deletes an identifier that matches no workflow, while workspaces exist
- **THEN** the response is 404, not 409

#### Scenario: A released workflow can be deleted
- **WHEN** the only workspace using a workflow is deleted, or updated to use another default workflow, and a client then deletes the workflow
- **THEN** the response is 204
