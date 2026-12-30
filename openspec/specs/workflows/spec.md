# workflows Specification

## Purpose

Defines the Workflow API capability: callers can list, create, retrieve, update, and delete named workflows, each an ordered sequence of existing environments that describes a propagation path.

## Requirements

### Requirement: Create a workflow
The system SHALL create a workflow on `POST /api/v1/workflows` from a JSON body with `name`, `description`, and `environmentIds` (an ordered array of environment identifiers). On success the response SHALL be 201 with a `Location` header identifying the workflow, an `ETag` header `"1"`, and a body containing exactly `id` (UUID), `name`, `description`, `steps`, `createdAt`, and `updatedAt` (ISO-8601 UTC).

#### Scenario: Create a workflow
- **WHEN** environments `Dev` and `Production` exist and a client sends `POST /api/v1/workflows` with name `Release path`, description `Main release route`, and `environmentIds` holding the `Dev` identifier then the `Production` identifier
- **THEN** the response is 201 with `ETag` `"1"`, a `Location` ending `/api/v1/workflows/{id}`, equal `createdAt` and `updatedAt`, the submitted `name` and `description`, and two `steps` with names `Dev` then `Production`

#### Scenario: An environment is shared by two workflows
- **WHEN** a workflow already uses `Dev` and a client creates a differently named workflow that also uses `Dev`
- **THEN** the response is 201 and both workflows list `Dev` in their `steps`

#### Scenario: A rejected create stores nothing
- **WHEN** a client sends a create request whose second environment identifier does not exist
- **THEN** the response is 400 and the workflow list is the same as before the request

### Requirement: Workflow steps and complete saving
`steps` SHALL list, in the submitted order, one object per environment containing exactly `environmentId` and `name` (the environment's current name). A workflow SHALL be saved completely or not at all.

#### Scenario: Submitted order is preserved
- **WHEN** a client creates a workflow with `environmentIds` for `Production`, `Dev`, `Stage` in that order and then retrieves it
- **THEN** `steps` are `Production`, `Dev`, `Stage` in that order

#### Scenario: A write that fails partway saves nothing
- **WHEN** storing a step fails after the workflow itself has been written, during a create or an update
- **THEN** the request fails, a create leaves no workflow, and an update leaves the previous name, description, steps, `ETag`, and `updatedAt`

### Requirement: Workflow name rules
`name` SHALL be required, 5 to 35 characters, contain only the letters `A-Z` and `a-z`, digits `0-9`, spaces, and `-`, and start and end with a letter or digit. Consecutive inner spaces or hyphens SHALL be accepted. The name SHALL be stored exactly as submitted. A violation on create or update SHALL return 400 with an `errors` entry whose `field` is `name` and whose `code` and `message` are non-empty, changing nothing.

#### Scenario: Boundary lengths and repeated separators are accepted
- **WHEN** a client creates workflows named with exactly 5 characters, with exactly 35 characters, and `Dev  --  Prod`
- **THEN** each response is 201 and returns the `name` exactly as submitted

#### Scenario: Missing name is rejected
- **WHEN** a client sends a create request without `name`
- **THEN** the response is 400 with an `errors` entry for `name`

#### Scenario: Name of the wrong length is rejected
- **WHEN** a client sends a create request with a 4-character or a 36-character `name`
- **THEN** the response is 400 with an `errors` entry for `name`

#### Scenario: Disallowed characters are rejected
- **WHEN** a client sends a create request with name `Release_path`, `Release.path`, `Relése path`, or a name containing a tab
- **THEN** the response is 400 with an `errors` entry for `name`

#### Scenario: Leading or trailing separator is rejected
- **WHEN** a client sends a create request with name ` Release`, `Release `, `-Release`, or `Release-`
- **THEN** the response is 400 with an `errors` entry for `name`

### Requirement: Workflow names are unique ignoring case
No two workflows SHALL have names that are equal ignoring letter case. A create or update that would break this SHALL return 409 `application/problem+json` and change nothing.

#### Scenario: Name differing only in case is rejected on create
- **WHEN** a workflow named `Release path` exists and a client creates one named `RELEASE PATH`
- **THEN** the response is 409 and only the original workflow exists

#### Scenario: Renaming to another workflow's name is rejected
- **WHEN** workflows `Release path` and `Hotfix path` exist and a client updates `Hotfix path` with name `release path`
- **THEN** the response is 409 and `Hotfix path` keeps its name, description, steps, and `ETag`

#### Scenario: A workflow can change the case of its own name
- **WHEN** a client updates `Release path` with name `Release Path`
- **THEN** the response is 200 with `name` `Release Path`

#### Scenario: Concurrent creation of one name
- **WHEN** two clients concurrently create workflows named `Canary path` and `canary PATH`
- **THEN** exactly one response is 201, the other is 409, and one workflow exists

### Requirement: Workflow description rules
`description` SHALL be required, not empty or whitespace-only, at most 255 characters, free of the character U+0000, and stored exactly as submitted. Length SHALL be counted in UTF-16 code units, so a supplementary character such as an emoji counts as 2. A violation on create or update SHALL return 400 with an `errors` entry whose `field` is `description`, changing nothing.

#### Scenario: Maximum length is accepted
- **WHEN** a client creates a workflow with a 255-character `description`
- **THEN** the response is 201 and returns that `description` exactly

#### Scenario: Missing or blank description is rejected
- **WHEN** a client sends a create request without `description`, with `""`, or with `"   "`
- **THEN** the response is 400 with an `errors` entry for `description`

#### Scenario: Over-long description is rejected
- **WHEN** a client sends a create request with a 256-character `description`
- **THEN** the response is 400 with an `errors` entry for `description`

#### Scenario: U+0000 in a description is rejected
- **WHEN** a client sends a create request whose `description` contains U+0000
- **THEN** the response is 400 with an `errors` entry for `description` and nothing is stored

#### Scenario: Supplementary characters count as two
- **WHEN** a client creates workflows with a `description` of 127 emoji plus one letter, and of 128 emoji, each emoji being one supplementary character
- **THEN** the first response is 201 and the second is 400 with an `errors` entry for `description`

### Requirement: Workflow environment sequence rules
`environmentIds` SHALL be required, contain two to ten entries, contain no environment more than once, and contain only identifiers of existing environments. A violation on create or update SHALL return 400, changing nothing.

#### Scenario: A ten-environment sequence is accepted
- **WHEN** a client creates a workflow with 10 distinct existing environments
- **THEN** the response is 201 with 10 `steps` in the submitted order

#### Scenario: An eleven-environment sequence is rejected
- **WHEN** a client sends a create request with 11 distinct existing environments
- **THEN** the response is 400 with an `errors` entry whose `field` is `environmentIds`, `code` is `INVALID_LENGTH`, and `message` is `Provide between 2 and 10 environment identifiers.`, and nothing is stored

#### Scenario: Missing or too-short sequence is rejected
- **WHEN** a client sends a create request without `environmentIds`, with `[]`, or with one identifier
- **THEN** the response is 400 with an `errors` entry for `environmentIds`

#### Scenario: Repeated environment is rejected
- **WHEN** a client sends `environmentIds` for `Dev`, `Stage`, `Dev`
- **THEN** the response is 400 with an `errors` entry for `environmentIds[2]`

#### Scenario: Unknown environment is rejected
- **WHEN** the second entry of `environmentIds` is a well-formed UUID of no environment
- **THEN** the response is 400 with an `errors` entry for `environmentIds[1]`

### Requirement: Workflow sequence error reporting
A sequence violation's `errors` entry SHALL have `field` `environmentIds` when the array is missing, too short, or too long, and `environmentIds[i]` (zero-based) for an offending entry: a null, malformed, unknown, or repeated identifier. For a repeat, `i` is the later occurrence. When an unknown identifier is listed twice, the first entry SHALL be reported as an unknown environment and the later one as a duplicate.

#### Scenario: Unknown environment listed twice
- **WHEN** `environmentIds` holds an existing identifier followed by the same unknown identifier twice
- **THEN** the response is 400 with an `errors` entry for `environmentIds[1]` with `code` `UNKNOWN_ENVIRONMENT` and one for `environmentIds[2]` with `code` `DUPLICATE`

#### Scenario: Null or malformed entry is rejected
- **WHEN** the second entry of `environmentIds` is `null` or `"not-a-uuid"`
- **THEN** the response is 400 with an `errors` entry for `environmentIds[1]`

### Requirement: Workflow request size limit
A workflow request body SHALL be limited to 256 KB. A larger body SHALL get a 4xx, never a 5xx, and change nothing.

#### Scenario: Oversized request body is rejected
- **WHEN** a client sends a create request whose body is larger than 256 KB
- **THEN** the response is a 4xx `application/problem+json`, not a 5xx, and nothing is stored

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

### Requirement: Retrieve a workflow
The system SHALL return one workflow on `GET /api/v1/workflows/{workflowId}` with status 200 and its current `ETag`, or 404 if it does not exist.

#### Scenario: Retrieve an existing workflow
- **WHEN** a client retrieves an existing workflow
- **THEN** the response is 200 with its `id`, `name`, `description`, ordered `steps`, timestamps, and quoted version `ETag`

#### Scenario: A renamed environment shows its new name
- **WHEN** an environment used by a workflow is renamed from `Stage` to `Staging` and the workflow is retrieved
- **THEN** the step with that `environmentId` has `name` `Staging`

#### Scenario: Unknown workflow
- **WHEN** a client retrieves an identifier that matches no workflow
- **THEN** the response is 404 `application/problem+json`

### Requirement: Update a workflow
The system SHALL replace a workflow's name, description, and whole sequence on `PUT /api/v1/workflows/{workflowId}`, returning 200 with the new body and incremented `ETag`, keeping `createdAt` and setting `updatedAt`. A missing workflow SHALL return 404.

#### Scenario: Update replaces the sequence
- **WHEN** a workflow with `ETag` `"1"` and steps `Dev`, `Stage` is updated with `environmentIds` for `Test`, `Production`
- **THEN** the response is 200 with steps `Test`, `Production`, `ETag` `"2"`, `createdAt` unchanged, and `updatedAt` not earlier than before

#### Scenario: A rejected update changes nothing
- **WHEN** an update carries a new name and an unknown environment identifier
- **THEN** the response is 400 and the workflow keeps its previous name, description, steps, and `ETag`

#### Scenario: Update of an unknown workflow
- **WHEN** a client sends a valid update for an identifier that matches no workflow
- **THEN** the response is 404 `application/problem+json`

### Requirement: Workflow update error precedence
When an update has several faults, only the first in this order SHALL be reported: invalid body (400; field rules, a missing, too-short, or too-long sequence, null or malformed entries), unknown workflow (404), stale `If-Match` (412), unknown or repeated environment (400), duplicate name (409).

#### Scenario: Invalid body is reported before an unknown workflow
- **WHEN** an update with a 4-character `name` targets an identifier that matches no workflow
- **THEN** the response is 400 with an `errors` entry for `name`

#### Scenario: Unknown workflow is reported before stale tag and bad environment
- **WHEN** an update with `If-Match: "1"` and an unknown environment identifier targets an identifier that matches no workflow
- **THEN** the response is 404

#### Scenario: Stale tag is reported before a bad environment
- **WHEN** a workflow with `ETag` `"2"` is updated with `If-Match: "1"` and an unknown environment identifier
- **THEN** the response is 412

#### Scenario: Bad environment is reported before a duplicate name
- **WHEN** an update carries another workflow's name and an unknown environment identifier
- **THEN** the response is 400 with an `errors` entry for that `environmentIds[i]`

### Requirement: Conditional update of a missing workflow
As an exception to the update error precedence, matching environments, a malformed `If-Match` (not a quoted decimal) SHALL return 412 even when the workflow is unknown; an invalid body is still reported first. A workflow deleted while an update with `If-Match` is running SHALL return 404.

#### Scenario: Malformed If-Match on an unknown workflow
- **WHEN** a valid update with `If-Match: abc` targets an identifier that matches no workflow
- **THEN** the response is 412

#### Scenario: Workflow deleted during a conditional update
- **WHEN** a workflow is deleted while an update carrying its current `If-Match` is running, after the update has read it
- **THEN** the update returns 404 and the workflow stays deleted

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

### Requirement: Workflow optimistic concurrency
The system SHALL keep a numeric version per workflow, exposed as a quoted-decimal `ETag` and omitted from the body. Update and delete SHALL accept an optional `If-Match`, proceed when it is omitted or matches, and otherwise return 412 without changing state. An update without `If-Match` that still conflicts after 10 retries SHALL return 409 without applying the change.

#### Scenario: Matching If-Match
- **WHEN** a workflow with `ETag` `"1"` is updated with `If-Match: "1"`
- **THEN** the response is 200 with `ETag` `"2"`

#### Scenario: Stale If-Match on update
- **WHEN** a workflow with `ETag` `"2"` is updated with `If-Match: "1"`
- **THEN** the response is 412 and the name, description, steps, and `ETag` are unchanged

#### Scenario: Stale If-Match on delete
- **WHEN** a workflow with `ETag` `"2"` is deleted with `If-Match: "1"`
- **THEN** the response is 412 and the workflow still exists

#### Scenario: Retries are exhausted
- **WHEN** concurrent changes defeat an update without `If-Match` on the initial attempt and all 10 retries
- **THEN** the response is 409 with `title` `Concurrent update conflict` and the change is not applied

### Requirement: Environment renames do not change workflow versions
Renaming an environment SHALL NOT change the `ETag` or `updatedAt` of any workflow that uses it, even though the workflow's `steps` show the new name.

#### Scenario: Version and timestamp survive an environment rename
- **WHEN** a workflow with `ETag` `"1"` uses `Stage`, `Stage` is renamed to `Staging`, and the workflow is retrieved
- **THEN** the step shows `Staging`, the `ETag` is still `"1"`, and `updatedAt` is unchanged

#### Scenario: An If-Match taken before a rename still succeeds
- **WHEN** an environment used by a workflow with `ETag` `"1"` is renamed and the workflow is then updated with `If-Match: "1"`
- **THEN** the response is 200 with `ETag` `"2"`, not 412

### Requirement: Workflow error and malformed request handling
Every workflow API error SHALL be `application/problem+json` containing `title`, `status`, `detail`, and `instance`, with no stack trace or exception class name. Malformed JSON, unknown properties, unsupported content type, and an invalid UUID in the path SHALL return 400. Field errors SHALL appear in an `errors` array of `field`, `code`, and `message`.

#### Scenario: Unknown property is rejected
- **WHEN** a create body is otherwise valid but also contains `color`
- **THEN** the response is 400 with an `errors` entry for `color` and nothing is stored

#### Scenario: Unreadable request is rejected
- **WHEN** a client sends malformed JSON, a `text/plain` body, or `GET /api/v1/workflows/not-a-uuid`
- **THEN** the response is 400 `application/problem+json` with `status` `400` and no stack trace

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

### Requirement: Workflow API requires a valid token and writes need a stored grant
The Workflow API SHALL require a valid JWT bearer token on every request, as defined by the `api-authentication` capability. Any valid token SHALL be allowed to read workflows. POST, PUT, and DELETE SHALL need an administrator, as defined by "Workflow writes need an administrator" in `api-authentication`, else 403 `application/problem+json` with nothing changed.

#### Scenario: Read with a valid token succeeds
- **WHEN** a client lists workflows with a valid token that has no roles
- **THEN** the response is 200

#### Scenario: Write with a valid token succeeds
- **WHEN** a client creates a valid workflow with a valid token that has no roles claim but matches a user assigned `Admin` on `Dev`
- **THEN** the response is 201

#### Scenario: Write with a valid token and no stored grant is forbidden
- **WHEN** a client creates a valid workflow with a valid token that has no roles and matches no user
- **THEN** the response is 403 `application/problem+json` and no workflow is created

#### Scenario: Approve-Propagation does not allow workflow writes
- **WHEN** a client creates a valid workflow with a valid token that matches a user assigned `Tester` on `Test`
- **THEN** the response is 403 `application/problem+json` and no workflow is created

#### Scenario: Read without a token is rejected
- **WHEN** a client lists workflows without an `Authorization` header
- **THEN** the response is 401 `application/problem+json`

#### Scenario: Write without a token is rejected and stores nothing
- **WHEN** a client creates a valid workflow without an `Authorization` header
- **THEN** the response is 401 `application/problem+json` and no workflow is created

#### Scenario: Wrong-audience token is rejected
- **WHEN** a client lists workflows with a token whose `aud` is `other-api`
- **THEN** the response is 401
