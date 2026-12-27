# Spec Delta

## ADDED Requirements

### Requirement: An environment used by a workflow is not deleted
If an environment is used by any workflow, the system SHALL NOT delete it and SHALL return 409 `application/problem+json` whose `detail` names every workflow using it. A stale `If-Match` SHALL still return 412.

#### Scenario: Delete of an environment in use is refused
- **WHEN** workflows `Release path` and `Hotfix path` use `Stage` and a client deletes `Stage`
- **THEN** the response is 409 `application/problem+json` whose `detail` contains `Release path` and `Hotfix path`, and `Stage` and both workflows are unchanged

#### Scenario: Stale If-Match on an environment in use
- **WHEN** an environment used by a workflow has `ETag` `"2"` and is deleted with `If-Match: "1"`
- **THEN** the response is 412 and the environment still exists

#### Scenario: A released environment can be deleted
- **WHEN** the only workflow using an environment is deleted, or updated to leave it out, and a client then deletes the environment
- **THEN** the response is 204

### Requirement: Environment deletion is safe against concurrent workflow saves
A deletion colliding with a workflow save SHALL never produce a 5xx or leave a workflow referring to a missing environment. If collisions persist so that no using workflow can be named, after 10 retries the system SHALL return 409 with `title` `Concurrent update conflict`, naming no workflow, and SHALL NOT delete the environment.

#### Scenario: Deletion retries are exhausted
- **WHEN** the initial delete and all 10 retries are each refused because of a workflow that is gone by the time its name is read
- **THEN** the response is 409 with `title` `Concurrent update conflict`, the `detail` names no workflow, and the environment still exists

#### Scenario: Environment deletion collides with a workflow save
- **WHEN** a client deletes an unused environment while another concurrently creates a workflow that includes it
- **THEN** either the create returns 201 and the delete returns 409, or the delete returns 204 and the create returns 400 with an `errors` entry for that `environmentIds[i]`

## MODIFIED Requirements

### Requirement: Delete an environment
The system SHALL delete an environment on `DELETE /api/v1/environments/{environmentId}` and respond with status 204 and an empty body. If no environment exists for the identifier, the system SHALL return 404. An environment used by a workflow SHALL NOT be deleted.

#### Scenario: Delete an existing environment
- **WHEN** a client sends `DELETE /api/v1/environments/{environmentId}` for an existing environment used by no workflow
- **THEN** the response is 204 with an empty body and a subsequent `GET /api/v1/environments/{environmentId}` returns 404 `application/problem+json`

#### Scenario: Delete of an unknown environment returns not found
- **WHEN** a client sends `DELETE /api/v1/environments/{environmentId}` for an identifier that does not exist
- **THEN** the response is 404 `application/problem+json`
