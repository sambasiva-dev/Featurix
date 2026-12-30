# environments Specification

## Purpose

Defines the Environment API capability: callers can list, create, retrieve, update, and delete named environments such as Dev, Test, Stage, and Production, with field validation, case-sensitive unique names, seeded defaults, RFC 7807 error responses, and ETag/If-Match optimistic concurrency.

## Requirements

### Requirement: Default environments are seeded on initialization
The system SHALL provide four default environments when it is freshly initialized: name `Dev` with description `Development`, name `Test` with description `Test`, name `Stage` with description `Stage`, and name `Production` with description `Production`. Each default environment SHALL have a unique UUID identifier and ISO-8601 UTC `createdAt` and `updatedAt` timestamps.

#### Scenario: Default environments are returned on a fresh system
- **WHEN** a client lists environments on a freshly initialized system
- **THEN** the response is 200 with exactly four environments ordered by name: `Dev` (description `Development`), `Production` (description `Production`), `Stage` (description `Stage`), and `Test` (description `Test`)

#### Scenario: Seeded names reserve uniqueness
- **WHEN** a client attempts to create an environment with name `Dev` on a freshly initialized system
- **THEN** the response is 409 `application/problem+json` and the environment with name `Dev` and description `Development` still exists unchanged

### Requirement: List environments
The system SHALL return all environments on `GET /api/v1/environments` as a JSON array ordered ascending by `name`. Each environment SHALL contain `id` (UUID), `name`, `description` (nullable), `createdAt`, and `updatedAt` (ISO-8601 UTC timestamps).

#### Scenario: Environments are listed ordered by name
- **WHEN** a client sends `GET /api/v1/environments` and environments named `Stage` and `Dev` exist
- **THEN** the response is 200 with a JSON array where `Dev` appears before `Stage`, and every element has a UUID `id`, `name`, nullable `description`, and ISO-8601 UTC `createdAt` and `updatedAt`

#### Scenario: Listing returns an empty array when no environments exist
- **WHEN** a client sends `GET /api/v1/environments` and no environments exist
- **THEN** the response is 200 with an empty JSON array `[]`

### Requirement: Create an environment
The system SHALL create an environment on `POST /api/v1/environments` from a JSON body with required `name` and optional nullable `description`. On success the response SHALL be 201 with the created `Environment` body, a `Location` header identifying the created resource, and an `ETag` header with value `"1"`.

#### Scenario: Create an environment with name and description
- **WHEN** a client sends `POST /api/v1/environments` with body `{"name":"QA","description":"Quality assurance"}`
- **THEN** the response is 201, the body has a UUID `id`, `name` `QA`, `description` `Quality assurance`, equal ISO-8601 UTC `createdAt` and `updatedAt`, the `Location` header ends with `/api/v1/environments/{id}`, and the `ETag` header is `"1"`

#### Scenario: Create an environment with only a name
- **WHEN** a client sends `POST /api/v1/environments` with body `{"name":"QA"}`
- **THEN** the response is 201 and the returned `description` is `null`

#### Scenario: Create rejects a duplicate name
- **WHEN** an environment named `Stage` exists and a client sends `POST /api/v1/environments` with body `{"name":"Stage"}`
- **THEN** the response is 409 `application/problem+json` and no new environment is created

#### Scenario: Name uniqueness is case-sensitive and names are stored as submitted
- **WHEN** an environment named `Dev` exists and a client sends `POST /api/v1/environments` with body `{"name":" dev "}`
- **THEN** the response is 201 and the returned `name` is exactly ` dev ` without trimming or case change

#### Scenario: Concurrent creation of the same name yields one success and one conflict
- **WHEN** two clients concurrently send `POST /api/v1/environments` with the same name `Canary`
- **THEN** exactly one request returns 201 and the other returns 409 `application/problem+json`, leaving exactly one environment named `Canary`

### Requirement: Retrieve an environment
The system SHALL return a single environment on `GET /api/v1/environments/{environmentId}` with status 200, the `Environment` body, and the current `ETag` header. If no environment exists for the identifier, the system SHALL return 404.

#### Scenario: Retrieve an existing environment
- **WHEN** a client sends `GET /api/v1/environments/{environmentId}` for an existing environment
- **THEN** the response is 200 with `id` equal to `{environmentId}`, the stored `name`, nullable `description`, ISO-8601 UTC `createdAt` and `updatedAt`, and an `ETag` header equal to the quoted current version

#### Scenario: Retrieve an unknown environment returns not found
- **WHEN** a client sends `GET /api/v1/environments/{environmentId}` for an identifier that does not exist
- **THEN** the response is 404 `application/problem+json`

### Requirement: Update an environment
The system SHALL replace an environment's `name` and `description` on `PUT /api/v1/environments/{environmentId}`. On success the response SHALL be 200 with the updated `Environment` body and an `ETag` header reflecting the incremented version; `createdAt` SHALL remain unchanged and `updatedAt` SHALL be updated. Uniqueness SHALL be enforced against all other environments and SHALL exclude the environment being updated.

#### Scenario: Update replaces name and description
- **WHEN** a client sends `PUT /api/v1/environments/{environmentId}` with body `{"name":"Production","description":"Live environment serving end users"}` for an existing environment
- **THEN** the response is 200 with `name` `Production`, `description` `Live environment serving end users`, `createdAt` unchanged, `updatedAt` not earlier than the pre-update value, and `ETag` equal to `"2"` when the prior `ETag` was `"1"`

#### Scenario: Update may keep the environment's own name
- **WHEN** a client sends `PUT /api/v1/environments/{environmentId}` with the environment's current name and a new description
- **THEN** the response is 200 with the new description and the `ETag` version incremented by one

#### Scenario: Update omitting description clears the description
- **WHEN** an environment has description `Old` and a client sends `PUT /api/v1/environments/{environmentId}` with body `{"name":"Stage"}`
- **THEN** the response is 200 and the returned `description` is `null`

#### Scenario: Update rejects a name used by another environment
- **WHEN** an environment named `Production` exists and a client sends `PUT /api/v1/environments/{environmentId}` renaming a different environment to `Production`
- **THEN** the response is 409 `application/problem+json` and the target environment's previous name and description remain unchanged

#### Scenario: Update of an unknown environment returns not found
- **WHEN** a client sends `PUT /api/v1/environments/{environmentId}` with a valid body for an identifier that does not exist
- **THEN** the response is 404 `application/problem+json`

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

### Requirement: Environment field validation
The system SHALL validate create and update payloads: `name` is required, SHALL be between 1 and 36 characters, SHALL NOT be empty or whitespace-only, and SHALL be stored exactly as submitted; `description` is optional, nullable, and SHALL be at most 500 characters. Valid boundary values SHALL be accepted.

#### Scenario: Boundary lengths are accepted
- **WHEN** a client sends `POST /api/v1/environments` with a 36-character `name` and a 500-character `description`
- **THEN** the response is 201 and the returned `name` and `description` match the submitted values exactly

#### Scenario: Missing or empty name is rejected
- **WHEN** a client sends `POST /api/v1/environments` with body `{"name":""}` or body without `name`
- **THEN** the response is 400 `application/problem+json` whose `errors` array contains an entry with `field` `name`, a non-empty `code`, and a non-empty `message`, and no environment is created

#### Scenario: Whitespace-only name is rejected
- **WHEN** a client sends `POST /api/v1/environments` with body `{"name":"   "}`
- **THEN** the response is 400 `application/problem+json` whose `errors` array contains an entry with `field` `name`

#### Scenario: Name longer than 36 characters is rejected
- **WHEN** a client sends `POST /api/v1/environments` with a 37-character `name`
- **THEN** the response is 400 `application/problem+json` whose `errors` array contains an entry with `field` `name`

#### Scenario: Description longer than 500 characters is rejected
- **WHEN** a client sends `POST /api/v1/environments` with a 501-character `description`
- **THEN** the response is 400 `application/problem+json` whose `errors` array contains an entry with `field` `description`

#### Scenario: Non-blank name whitespace is preserved exactly
- **WHEN** a client sends `POST /api/v1/environments` with body `{"name":" Stage "}`
- **THEN** the response is 201 and the returned `name` is exactly ` Stage ` (leading and trailing spaces preserved)

### Requirement: Malformed request handling
The system SHALL reject malformed requests with status 400 and an RFC 7807 `application/problem+json` body: invalid UUID in the path identifier, malformed JSON body, unknown JSON properties, and unsupported content type. Unknown or unreadable fields SHALL be reported as an entry in the problem details `errors` array.

#### Scenario: Valid request containing only allowed fields is accepted
- **WHEN** a client sends `POST /api/v1/environments` with `Content-Type: application/json` and body `{"name":"Canary","description":"Canary testing"}`
- **THEN** the response is 201

#### Scenario: Malformed JSON body is rejected
- **WHEN** a client sends `POST /api/v1/environments` with `Content-Type: application/json` and a syntactically invalid JSON body
- **THEN** the response is 400 with `Content-Type: application/problem+json` and a body containing `title`, `status` equal to `400`, `detail`, and `instance`

#### Scenario: Unknown JSON property is rejected
- **WHEN** a client sends `POST /api/v1/environments` with body `{"name":"QA","color":"blue"}`
- **THEN** the response is 400 `application/problem+json` whose `errors` array contains an entry with `field` `color`, a non-empty `code`, and a non-empty `message`

#### Scenario: Unsupported content type is rejected
- **WHEN** a client sends `POST /api/v1/environments` with `Content-Type: text/plain` and body `name=QA`
- **THEN** the response is 400 `application/problem+json`

#### Scenario: Invalid UUID in the path is rejected
- **WHEN** a client sends `GET /api/v1/environments/not-a-uuid`
- **THEN** the response is 400 `application/problem+json` with `status` equal to `400`

### Requirement: Optimistic concurrency with ETag and If-Match
The system SHALL maintain a monotonically incremented numeric version per environment, exposed as a quoted-decimal `ETag` header and omitted from the JSON body. Updates and deletes SHALL accept optional `If-Match`, proceed when it is omitted or matches the current ETag, and return 412 without changing state otherwise. An update without `If-Match` that still conflicts after 10 retries SHALL return 409 without applying the change.

#### Scenario: Create starts at version one and body has no version field
- **WHEN** a client creates an environment
- **THEN** the response `ETag` header is `"1"` and the JSON body contains exactly the properties `id`, `name`, `description`, `createdAt`, and `updatedAt`

#### Scenario: Update with matching If-Match succeeds and increments the version
- **WHEN** an environment has `ETag` `"1"` and a client sends `PUT /api/v1/environments/{environmentId}` with `If-Match: "1"` and a valid body
- **THEN** the response is 200 and the `ETag` header is `"2"`

#### Scenario: Update with stale If-Match is rejected
- **WHEN** an environment has `ETag` `"2"` and a client sends `PUT /api/v1/environments/{environmentId}` with `If-Match: "1"` and a valid body
- **THEN** the response is 412 `application/problem+json` and the environment's name, description, and `ETag` remain unchanged

#### Scenario: Update without If-Match proceeds
- **WHEN** an environment exists and a client sends `PUT /api/v1/environments/{environmentId}` without an `If-Match` header and a valid body
- **THEN** the response is 200 and the `ETag` version is incremented by one

#### Scenario: Update without If-Match gives up after repeated concurrent changes
- **WHEN** a client sends `PUT /api/v1/environments/{environmentId}` without an `If-Match` header and a valid body, and concurrent changes to that environment defeat the initial attempt and all 10 retries
- **THEN** the response is 409 `application/problem+json` with `title` `Concurrent update conflict` and a `detail` asking the client to retry, and the request's `name` and `description` are not applied

#### Scenario: Delete with matching If-Match succeeds
- **WHEN** an environment has `ETag` `"1"` and a client sends `DELETE /api/v1/environments/{environmentId}` with `If-Match: "1"`
- **THEN** the response is 204 and the environment no longer exists

#### Scenario: Delete with stale If-Match is rejected
- **WHEN** an environment has `ETag` `"2"` and a client sends `DELETE /api/v1/environments/{environmentId}` with `If-Match: "1"`
- **THEN** the response is 412 `application/problem+json` and the environment still exists

### Requirement: Error responses follow RFC 7807 problem details
All 4xx error responses SHALL use `Content-Type: application/problem+json` and SHALL contain `title`, `status`, `detail`, and `instance`. Validation errors SHALL include an `errors` array of entries with `field`, `code`, and `message`. Error responses SHALL NOT expose stack traces or internal exception details.

#### Scenario: Validation error returns field error entries
- **WHEN** a client sends a create or update request whose body fails validation
- **THEN** the response has `Content-Type: application/problem+json`, `status` `400`, and an `errors` array whose entries each contain `field`, `code`, and `message`

#### Scenario: Not-found error returns problem details without stack trace
- **WHEN** a client sends `GET /api/v1/environments/{environmentId}` for an unknown UUID
- **THEN** the response has `Content-Type: application/problem+json`, `status` `404`, `instance` equal to the request path, no `stackTrace` or `trace` properties, and `detail` free of exception class names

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

### Requirement: Environment deletion leaves roles unchanged
When an environment is deleted, the roles that held grants on it SHALL still exist with unchanged names, descriptions, and grants on other environments. Removing grants this way SHALL NOT change the `ETag` or `updatedAt` of any role.

#### Scenario: Delete keeps grants on other environments and the roles
- **WHEN** an environment `Sandbox` used by no workflow has grants held by `Tester` and `Developer`, and a client deletes it
- **THEN** the response is 204, `Tester` and `Developer` still exist with their names, descriptions, and grants on other environments unchanged (18 and 17 grants), and no role holds a grant for `Sandbox`

#### Scenario: Cascade does not change role versions
- **WHEN** `Tester` has `ETag` `"2"` after being granted `View-Flag` on `Sandbox`, and `Sandbox` is deleted
- **THEN** the response is 204, and retrieving `Tester` returns `ETag` `"2"` and an `updatedAt` equal to the value before the delete

### Requirement: Environment API requires a valid token and writes need an administrator
The Environment API SHALL require a valid JWT bearer token on every request, as defined by the `api-authentication` capability. Any valid token SHALL be allowed to read environments. POST, PUT, and DELETE SHALL need an administrator as defined by "Environment writes need an administrator" in `api-authentication`, else 403 `application/problem+json` with nothing changed.

#### Scenario: Read with a valid token succeeds
- **WHEN** a client sends `GET /api/v1/environments` with a valid token that has no roles
- **THEN** the response is 200

#### Scenario: Write with a valid token succeeds
- **WHEN** a client sends `POST /api/v1/environments` with a valid body and a valid token that has no roles claim but matches a user assigned `Admin` on `Dev`
- **THEN** the response is 201

#### Scenario: Write with a valid token and no stored grant is forbidden
- **WHEN** a client sends `POST /api/v1/environments` with a valid body and a valid token that has no roles and matches no user
- **THEN** the response is 403 `application/problem+json` and no environment is created

#### Scenario: Read without a token is rejected
- **WHEN** a client sends `GET /api/v1/environments` without an `Authorization` header
- **THEN** the response is 401 `application/problem+json`

#### Scenario: Write without a token is rejected and stores nothing
- **WHEN** a client sends `POST /api/v1/environments` with a valid body and without an `Authorization` header
- **THEN** the response is 401 `application/problem+json` and no environment is created

#### Scenario: Expired token is rejected
- **WHEN** a client sends `GET /api/v1/environments` with a token that expired 120 seconds ago
- **THEN** the response is 401

### Requirement: An environment used by a feature flag is not deleted
If an environment is used by any feature flag, the system SHALL NOT delete it and SHALL return 409 `application/problem+json` whose `detail` names every feature flag using it as `NAME (Workspace)`, its stored name and its owning workspace's current name, and every workflow using it if there are any. A stale `If-Match` SHALL still return 412. Nothing SHALL change on a refusal.

#### Scenario: Delete of an environment used by flags is refused
- **WHEN** feature flags `PAYMENTS-API` owned by `Payments team` and `PAYMENTS-API` owned by `Search team` are in `Sandbox`, no workflow uses it, and an administrator deletes `Sandbox`
- **THEN** the response is 409 `application/problem+json` whose `detail` contains `PAYMENTS-API (Payments team)` and `PAYMENTS-API (Search team)`, and `Sandbox` and both flags are unchanged

#### Scenario: Delete refusal keeps role grants and user assignments
- **WHEN** a feature flag is in `Sandbox`, `Tester` holds `View-Flag` on it, a user is assigned `Tester` on it, and an administrator deletes `Sandbox`
- **THEN** the response is 409 and the grant and the assignment still exist

#### Scenario: Stale If-Match on an environment used by a flag
- **WHEN** an environment used by a feature flag has `ETag` `"2"` and is deleted with `If-Match: "1"`
- **THEN** the response is 412 and the environment still exists

#### Scenario: An environment with no flags can be deleted
- **WHEN** `Sandbox` holds no feature flag, no workflow uses it, and an administrator deletes it
- **THEN** the response is 204
