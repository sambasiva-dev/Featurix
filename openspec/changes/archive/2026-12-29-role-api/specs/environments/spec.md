# Spec Delta: environments

## MODIFIED Requirements

### Requirement: Delete an environment
The system SHALL delete an environment on `DELETE /api/v1/environments/{environmentId}` and respond with status 204 and an empty body. If no environment exists for the identifier, the system SHALL return 404. An environment used by a workflow SHALL NOT be deleted. Deleting an environment SHALL also remove every role grant that refers to it.

#### Scenario: Delete an existing environment
- **WHEN** a client sends `DELETE /api/v1/environments/{environmentId}` for an existing environment used by no workflow
- **THEN** the response is 204 with an empty body and a subsequent `GET /api/v1/environments/{environmentId}` returns 404 `application/problem+json`

#### Scenario: Delete of an unknown environment returns not found
- **WHEN** a client sends `DELETE /api/v1/environments/{environmentId}` for an identifier that does not exist
- **THEN** the response is 404 `application/problem+json`

#### Scenario: Delete removes the grants that refer to the environment
- **WHEN** an environment named `Sandbox` is created and used by no workflow, the role `Tester` is granted `View-Flag` on it, and a client calls `DELETE /api/v1/environments/{id}` for `Sandbox`
- **THEN** the response is 204, and `Tester`'s `grants` contain no grant for `Sandbox` while its 18 grants on `Dev`, `Test`, `Stage`, and `Production` are unchanged

#### Scenario: Deleting a seeded environment used by Standard Release is refused and keeps grants
- **WHEN** a client deletes the seeded environment `Test` on a freshly initialized system, where the seeded workflow `Standard Release` uses it
- **THEN** the response is 409 `application/problem+json` whose `detail` contains `Standard Release`, `Test` still exists, and every role still holds all its seeded grants (for example `Tester` still holds 18 grants including `Edit-Flag` on `Test`)

#### Scenario: Delete of an environment in use by a workflow still keeps its grants
- **WHEN** workflow `Release path` uses `Stage` and a client deletes `Stage`
- **THEN** the response is 409 `application/problem+json` whose `detail` contains `Release path`, and every role still holds its grants on `Stage`

#### Scenario: Delete with a stale If-Match keeps its grants
- **WHEN** an environment with grants has `ETag` `"2"` and is deleted with `If-Match: "1"`
- **THEN** the response is 412 and every role still holds its grants on that environment

## ADDED Requirements

### Requirement: Environment deletion leaves roles unchanged
When an environment is deleted, the roles that held grants on it SHALL still exist with unchanged names, descriptions, and grants on other environments. Removing grants this way SHALL NOT change the `ETag` or `updatedAt` of any role.

#### Scenario: Delete keeps grants on other environments and the roles
- **WHEN** an environment `Sandbox` used by no workflow has grants held by `Tester` and `Developer`, and a client deletes it
- **THEN** the response is 204, `Tester` and `Developer` still exist with their names, descriptions, and grants on other environments unchanged (18 and 17 grants), and no role holds a grant for `Sandbox`

#### Scenario: Cascade does not change role versions
- **WHEN** `Tester` has `ETag` `"2"` after being granted `View-Flag` on `Sandbox`, and `Sandbox` is deleted
- **THEN** the response is 204, and retrieving `Tester` returns `ETag` `"2"` and an `updatedAt` equal to the value before the delete
