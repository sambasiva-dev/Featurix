# workspaces Specification

## Purpose

Defines the Workspace API capability: callers can list, create, retrieve, update, and delete named workspaces, each grouping a team's work under one default workflow, plus the protected built-in Global workspace that serves the whole organization.

## Requirements

### Requirement: Create a workspace
The system SHALL create a workspace on `POST /api/v1/workspaces` from a JSON body with `name`, `description`, and `defaultWorkflowId` (the identifier of an existing workflow). On success the response SHALL be 201 with a `Location` header identifying the workspace, an `ETag` header `"1"`, and a body as defined in "Workspace response body".

#### Scenario: Create a workspace
- **WHEN** the workflow `Standard Release` exists and a client sends `POST /api/v1/workspaces` with name `Payments team`, description `Payments toggles`, and `defaultWorkflowId` holding the `Standard Release` identifier
- **THEN** the response is 201 with `ETag` `"1"`, a `Location` ending `/api/v1/workspaces/{id}`, equal `createdAt` and `updatedAt`, the submitted `name` and `description`, and `defaultWorkflow` holding that identifier and the name `Standard Release`

#### Scenario: A workflow is shared by two workspaces
- **WHEN** a workspace already uses `Standard Release` as its default workflow and a client creates a differently named workspace with the same `defaultWorkflowId`
- **THEN** the response is 201 and both workspaces show `Standard Release` as `defaultWorkflow`

#### Scenario: A rejected create stores nothing
- **WHEN** a client sends a create request whose `defaultWorkflowId` is a well-formed UUID of no workflow
- **THEN** the response is 400 and the workspace list is the same as before the request

### Requirement: Workspace response body
Every workspace returned by the API SHALL contain exactly `id` (UUID), `name`, `description`, `defaultWorkflow`, `createdAt`, and `updatedAt` (ISO-8601 UTC). `defaultWorkflow` SHALL be an object containing exactly `id` (the workflow's identifier) and `name` (the workflow's current name). The version SHALL NOT appear in the body.

#### Scenario: Body properties
- **WHEN** a client creates a workspace and retrieves it
- **THEN** both bodies contain exactly the properties `id`, `name`, `description`, `defaultWorkflow`, `createdAt`, and `updatedAt`, and `defaultWorkflow` contains exactly `id` and `name`

#### Scenario: A renamed workflow shows its new name
- **WHEN** the default workflow of a workspace is renamed from `Release path` to `Release route` and the workspace is retrieved
- **THEN** `defaultWorkflow.name` is `Release route` and `defaultWorkflow.id` is unchanged

### Requirement: Workspace name rules
`name` SHALL be required, 5 to 35 characters, contain only the letters `A-Z` and `a-z`, digits `0-9`, spaces, and `-`, and start and end with a letter or digit. Consecutive inner spaces or hyphens SHALL be accepted. The name SHALL be stored exactly as submitted. A violation on create or update SHALL return 400 with an `errors` entry whose `field` is `name` and whose `code` and `message` are non-empty, changing nothing.

#### Scenario: Boundary lengths and repeated separators are accepted
- **WHEN** a client creates workspaces named with exactly 5 characters, with exactly 35 characters, and `Dev  --  Prod`
- **THEN** each response is 201 and returns the `name` exactly as submitted

#### Scenario: Missing name is rejected
- **WHEN** a client sends a create request without `name`
- **THEN** the response is 400 with an `errors` entry for `name`

#### Scenario: Name of the wrong length is rejected
- **WHEN** a client sends a create request with a 4-character or a 36-character `name`
- **THEN** the response is 400 with an `errors` entry for `name`

#### Scenario: Disallowed characters are rejected
- **WHEN** a client sends a create request with name `Payments_team`, `Payments.team`, `Paymént team`, or a name containing a tab
- **THEN** the response is 400 with an `errors` entry for `name`

#### Scenario: Leading or trailing separator is rejected
- **WHEN** a client sends a create request with name ` Payments`, `Payments `, `-Payments`, or `Payments-`
- **THEN** the response is 400 with an `errors` entry for `name`

### Requirement: Workspace names are unique ignoring case
No two workspaces SHALL have names that are equal ignoring letter case. A create or update that would break this SHALL return 409 `application/problem+json` and change nothing.

#### Scenario: Name differing only in case is rejected on create
- **WHEN** a workspace named `Payments team` exists and a client creates one named `PAYMENTS TEAM`
- **THEN** the response is 409 and only the original workspace exists

#### Scenario: Renaming to another workspace's name is rejected
- **WHEN** workspaces `Payments team` and `Search team` exist and a client updates `Search team` with name `payments team`
- **THEN** the response is 409 and `Search team` keeps its name, description, default workflow, and `ETag`

#### Scenario: A workspace can change the case of its own name
- **WHEN** a client updates `Payments team` with name `Payments Team`
- **THEN** the response is 200 with `name` `Payments Team`

#### Scenario: Concurrent creation of one name
- **WHEN** two clients concurrently create workspaces named `Canary team` and `canary TEAM`
- **THEN** exactly one response is 201, the other is 409, and one workspace with that name exists

### Requirement: Workspace description rules
`description` SHALL be required, not empty or whitespace-only, at most 255 characters, free of the character U+0000, and stored exactly as submitted. Length SHALL be counted in UTF-16 code units, so a supplementary character such as an emoji counts as 2. A violation on create or update SHALL return 400 with an `errors` entry whose `field` is `description`, changing nothing.

#### Scenario: Maximum length is accepted
- **WHEN** a client creates a workspace with a 255-character `description`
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
- **WHEN** a client creates workspaces with a `description` of 127 emoji plus one letter, and of 128 emoji, each emoji being one supplementary character
- **THEN** the first response is 201 and the second is 400 with an `errors` entry for `description`

### Requirement: Workspace default workflow rules
`defaultWorkflowId` SHALL be required on create and update and SHALL be the identifier of an existing workflow. A missing, null, or malformed (not a UUID) value SHALL return 400 with an `errors` entry whose `field` is `defaultWorkflowId`. A well-formed identifier that matches no workflow SHALL return 400 with an `errors` entry whose `field` is `defaultWorkflowId` and whose `code` is `UNKNOWN_WORKFLOW`. Nothing SHALL change on a violation. The response SHALL show the default workflow in `defaultWorkflow`; the request SHALL NOT accept `defaultWorkflow` as a property.

#### Scenario: Missing default workflow is rejected
- **WHEN** a client sends a create request without `defaultWorkflowId` or with `null`
- **THEN** the response is 400 with an `errors` entry for `defaultWorkflowId` and nothing is stored

#### Scenario: Malformed default workflow is rejected
- **WHEN** a client sends a create request with `defaultWorkflowId` `not-a-uuid`
- **THEN** the response is 400 with an `errors` entry for `defaultWorkflowId` and nothing is stored

#### Scenario: Unknown default workflow is rejected
- **WHEN** a client sends a create request with `defaultWorkflowId` a well-formed UUID of no workflow
- **THEN** the response is 400 with an `errors` entry whose `field` is `defaultWorkflowId` and `code` is `UNKNOWN_WORKFLOW`, and nothing is stored

#### Scenario: Update changes the default workflow
- **WHEN** a client updates a workspace whose default workflow is `Standard Release` with the identifier of workflow `Release path`
- **THEN** the response is 200 with `defaultWorkflow.name` `Release path`

#### Scenario: Update with an unknown default workflow changes nothing
- **WHEN** a client updates a workspace with `defaultWorkflowId` a well-formed UUID of no workflow
- **THEN** the response is 400 with an `errors` entry for `defaultWorkflowId`, and the workspace keeps its name, description, default workflow, and `ETag`

#### Scenario: The response-only object is not accepted in a request
- **WHEN** a create body is otherwise valid but also contains `defaultWorkflow`
- **THEN** the response is 400 with an `errors` entry for `defaultWorkflow` and nothing is stored

### Requirement: Global workspace exists from the start
The system SHALL provide, when freshly initialized, exactly one workspace named `Global`, shared by the whole organization, with a non-blank description of at most 255 characters, the workflow `Standard Release` as its default workflow, `ETag` `"1"`, and ISO-8601 UTC `createdAt` and `updatedAt`. Its identifier SHALL be a UUID and SHALL NOT change between retrievals.

#### Scenario: A fresh system lists only Global
- **WHEN** a client lists workspaces on a freshly initialized system
- **THEN** the response is 200 with exactly one workspace, named `Global`, whose `defaultWorkflow.name` is `Standard Release`

#### Scenario: Retrieve Global
- **WHEN** a client retrieves the Global workspace on a freshly initialized system
- **THEN** the response is 200 with `name` `Global`, `ETag` `"1"`, and a non-blank `description`

### Requirement: Global cannot be created
A client SHALL NOT be able to create a workspace named `Global`, in any letter case. A create with such a name SHALL return 409 `application/problem+json` whose `detail` states that the name `Global` is reserved, and change nothing.

#### Scenario: Create Global
- **WHEN** a client creates a workspace named `Global` with a valid description and default workflow
- **THEN** the response is 409 `application/problem+json` and only one workspace named `Global` exists

#### Scenario: Create Global in other letter case
- **WHEN** a client creates a workspace named `GLOBAL`, or `global`
- **THEN** each response is 409 and no such workspace is stored

### Requirement: Global's name is locked and other workspaces cannot take it
An update of the Global workspace whose `name` is not exactly `Global` SHALL return 409 `application/problem+json` whose `detail` states that the name of Global cannot be changed, and change nothing; an update that keeps the name `Global` SHALL be accepted. An update that renames any other workspace to `Global`, in any letter case, SHALL return 409 and change nothing.

#### Scenario: Renaming Global is refused
- **WHEN** a client updates Global with name `Everyone team`
- **THEN** the response is 409 and Global keeps its name, description, default workflow, and `ETag`

#### Scenario: Changing only the case of Global's name is refused
- **WHEN** a client updates Global with name `GLOBAL`
- **THEN** the response is 409 and Global's name is still `Global`

#### Scenario: Renaming another workspace to Global is refused
- **WHEN** a workspace `Payments team` exists and a client updates it with name `global`
- **THEN** the response is 409 and `Payments team` keeps its name, description, default workflow, and `ETag`

#### Scenario: Global keeps its name while other fields change
- **WHEN** a client updates Global with name `Global`, a new description `Shared by everyone`, and the identifier of workflow `Release path`
- **THEN** the response is 200 with name `Global`, description `Shared by everyone`, `defaultWorkflow.name` `Release path`, and `ETag` `"2"`

### Requirement: Global cannot be deleted
The system SHALL NOT delete the Global workspace. A delete of Global SHALL return 409 `application/problem+json` whose `detail` states that Global cannot be deleted, and change nothing. A stale `If-Match` SHALL still return 412.

#### Scenario: Delete Global
- **WHEN** a client deletes the Global workspace
- **THEN** the response is 409 `application/problem+json` and Global still exists unchanged

#### Scenario: Stale If-Match on Global
- **WHEN** Global has `ETag` `"2"` and is deleted with `If-Match: "1"`
- **THEN** the response is 412 and Global still exists

### Requirement: Workspace request size limit
A workspace request body SHALL be limited to 256 KB. A larger body SHALL get a 4xx, never a 5xx, and change nothing.

#### Scenario: Oversized request body is rejected
- **WHEN** a client sends a create request whose body is larger than 256 KB
- **THEN** the response is a 4xx `application/problem+json`, not a 5xx, and nothing is stored

### Requirement: List workspaces
The system SHALL return all workspaces on `GET /api/v1/workspaces`, without paging, as a JSON array ordered ascending by name ignoring case, each element having the workspace body properties.

#### Scenario: Workspaces are listed by name
- **WHEN** workspaces `payments team` and `Alpha team` exist alongside `Global` and a client lists workspaces
- **THEN** the response is 200 with `Alpha team`, then `Global`, then `payments team`, each with its `defaultWorkflow`

#### Scenario: Global alone on a fresh system
- **WHEN** a client lists workspaces on a freshly initialized system
- **THEN** the response is 200 with an array of one element, `Global`

### Requirement: Retrieve a workspace
The system SHALL return one workspace on `GET /api/v1/workspaces/{workspaceId}` with status 200 and its current `ETag`, or 404 if it does not exist.

#### Scenario: Retrieve an existing workspace
- **WHEN** a client retrieves an existing workspace
- **THEN** the response is 200 with its `id`, `name`, `description`, `defaultWorkflow`, timestamps, and quoted version `ETag`

#### Scenario: Unknown workspace
- **WHEN** a client retrieves an identifier that matches no workspace
- **THEN** the response is 404 `application/problem+json`

### Requirement: Update a workspace
The system SHALL replace a workspace's name, description, and default workflow on `PUT /api/v1/workspaces/{workspaceId}`, returning 200 with the new body and incremented `ETag`, keeping `createdAt` and setting `updatedAt`. A missing workspace SHALL return 404.

#### Scenario: Update replaces all three fields
- **WHEN** a workspace with `ETag` `"1"` is updated with name `Billing team`, description `Billing toggles`, and the identifier of workflow `Release path`
- **THEN** the response is 200 with those values, `defaultWorkflow.name` `Release path`, `ETag` `"2"`, `createdAt` unchanged, and `updatedAt` not earlier than before

#### Scenario: A rejected update changes nothing
- **WHEN** an update carries a new name and an unknown `defaultWorkflowId`
- **THEN** the response is 400 and the workspace keeps its previous name, description, default workflow, and `ETag`

#### Scenario: Update of an unknown workspace
- **WHEN** a client sends a valid update for an identifier that matches no workspace
- **THEN** the response is 404 `application/problem+json`

### Requirement: Workspace create error precedence
When a create has several faults, only the first in this order SHALL be reported: invalid body (400; field rules, a missing, null, or malformed `defaultWorkflowId`, unknown properties, unreadable body), unknown default workflow (400), name `Global` in any letter case (409), duplicate name (409).

#### Scenario: Invalid body is reported before an unknown workflow
- **WHEN** a create has a 4-character `name` and a `defaultWorkflowId` of no workflow
- **THEN** the response is 400 with an `errors` entry for `name`

#### Scenario: Unknown workflow is reported before a reserved name
- **WHEN** a create has name `Global` and a `defaultWorkflowId` of no workflow
- **THEN** the response is 400 with an `errors` entry for `defaultWorkflowId`

#### Scenario: Reserved name is reported as reserved
- **WHEN** a create has name `global` and an existing workflow
- **THEN** the response is 409 whose `detail` states that the name `Global` is reserved

### Requirement: Workspace update error precedence
When an update has several faults, only the first in this order SHALL be reported: invalid body (400; field rules, a missing, null, or malformed `defaultWorkflowId`, unknown properties), unknown workspace (404), stale `If-Match` (412), unknown default workflow (400), changed name of Global (409), name taken by another workspace or `Global` (409).

#### Scenario: Invalid body is reported before an unknown workspace
- **WHEN** an update with a 4-character `name` targets an identifier that matches no workspace
- **THEN** the response is 400 with an `errors` entry for `name`

#### Scenario: Unknown workspace is reported before stale tag and bad workflow
- **WHEN** an update with `If-Match: "1"` and an unknown `defaultWorkflowId` targets an identifier that matches no workspace
- **THEN** the response is 404

#### Scenario: Stale tag is reported before a bad workflow
- **WHEN** a workspace with `ETag` `"2"` is updated with `If-Match: "1"` and an unknown `defaultWorkflowId`
- **THEN** the response is 412

#### Scenario: Bad workflow is reported before a locked name
- **WHEN** Global is updated with name `Everyone team` and an unknown `defaultWorkflowId`
- **THEN** the response is 400 with an `errors` entry for `defaultWorkflowId`

#### Scenario: Locked name is reported before a duplicate name
- **WHEN** workspace `Payments team` exists and Global is updated with name `Payments team` and an existing workflow
- **THEN** the response is 409 whose `detail` states that the name of Global cannot be changed

### Requirement: Conditional update of a missing workspace
As an exception to the update error precedence, matching workflows, a malformed `If-Match` (not a quoted decimal) SHALL return 412 even when the workspace is unknown; an invalid body is still reported first. A workspace deleted while an update with `If-Match` is running SHALL return 404.

#### Scenario: Malformed If-Match on an unknown workspace
- **WHEN** a valid update with `If-Match: abc` targets an identifier that matches no workspace
- **THEN** the response is 412

#### Scenario: Workspace deleted during a conditional update
- **WHEN** a workspace is deleted while an update carrying its current `If-Match` is running, after the update has read it
- **THEN** the update returns 404 and the workspace stays deleted

### Requirement: Delete a workspace
The system SHALL delete a workspace on `DELETE /api/v1/workspaces/{workspaceId}` with a 204 empty response, deleting no workflow, or return 404 if it does not exist. Deleting a workspace SHALL also delete its team and every assignment in it, and SHALL delete no user, role, or environment. As for update, a malformed `If-Match` (not a quoted decimal) SHALL return 412 even when the workspace is unknown. A workspace that owns a feature flag, or has a feature flag shared with it, SHALL NOT be deleted: the response SHALL be 409 `application/problem+json` whose `detail` names every such feature flag as `NAME (Environment)`, its stored name and its environment's current name, and states that the workspace is in use, and nothing SHALL change, including the team. A team that holds assignments SHALL NOT by itself refuse a delete. When the refused delete's names query finds no blocking feature flag, because the blocker was removed between the refusal and the read, the service SHALL retry the delete up to 10 times; if every attempt is refused and its names query finds no blocking feature flag, the response SHALL be 409 with `title` `Concurrent update conflict`, whose `detail` names no feature flag, and the workspace SHALL NOT be deleted. When a delete has several faults, only the first in this order SHALL be reported: caller not allowed to delete (403), malformed `If-Match` (412), unknown workspace (404), stale `If-Match` (412), Global (409), workspace in use by feature flags (409).

#### Scenario: Delete with a malformed If-Match on an unknown workspace
- **WHEN** an administrator deletes an identifier that matches no workspace with `If-Match: abc`
- **THEN** the response is 412

#### Scenario: Delete an existing workspace
- **WHEN** an administrator deletes a workspace whose default workflow is `Standard Release` and that owns and shares no feature flag
- **THEN** the response is 204, retrieving the workspace returns 404, and `Standard Release` still exists

#### Scenario: Delete of an unknown workspace
- **WHEN** an administrator deletes an identifier that matches no workspace
- **THEN** the response is 404 `application/problem+json`

#### Scenario: Unknown workspace is reported before a stale tag
- **WHEN** an administrator deletes an identifier that matches no workspace with `If-Match: "1"`
- **THEN** the response is 404

#### Scenario: Delete a workspace that owns a feature flag
- **GIVEN** `Payments team` owns the feature flag `PAY-API` in `Dev`
- **WHEN** an administrator deletes `Payments team`
- **THEN** the response is 409 `application/problem+json` whose `detail` contains `PAY-API (Dev)`, and `Payments team` and `PAY-API` are unchanged

#### Scenario: Delete a workspace that has a feature flag shared with it
- **GIVEN** `Search team` has the feature flag `SHARED-TOGGLE` in `Test` shared with it by `Payments team`
- **WHEN** an administrator deletes `Search team`
- **THEN** the response is 409 `application/problem+json` whose `detail` contains `SHARED-TOGGLE (Test)`, and `Search team` still exists

#### Scenario: A name held in two environments is listed with both qualifiers
- **GIVEN** `Payments team` owns `PAY-API` in `Dev` and `PAY-API` in `Test`
- **WHEN** an administrator deletes `Payments team`
- **THEN** the response is 409 whose `detail` contains `PAY-API (Dev)` and `PAY-API (Test)`, and nothing changes

#### Scenario: The environment's current name is used
- **GIVEN** `Payments team` owns `PAY-API` in `Dev` and `Dev` is renamed `Development`
- **WHEN** an administrator deletes `Payments team`
- **THEN** the response is 409 whose `detail` contains `PAY-API (Development)` and not `PAY-API (Dev)`

#### Scenario: A stale tag is reported before the in-use refusal
- **GIVEN** `Payments team` owns `PAY-API` and has `ETag` `"2"`
- **WHEN** an administrator deletes `Payments team` with `If-Match: "1"`
- **THEN** the response is 412 and `Payments team` still exists

#### Scenario: Global is reported before the in-use refusal
- **GIVEN** Global owns the feature flag `CORE-TOGGLE`
- **WHEN** an administrator deletes Global
- **THEN** the response is 409 `application/problem+json` whose `detail` states that Global cannot be deleted, and Global and `CORE-TOGGLE` are unchanged

#### Scenario: Delete retries are exhausted when the names query finds no blocking flag
- **WHEN** an administrator deletes `Payments team`, the initial attempt and all 10 retries are each refused, and each refused delete's names query finds no blocking feature flag because the blocker was removed between the refusal and the read
- **THEN** the response is 409 with `title` `Concurrent update conflict`, the `detail` names no feature flag, and `Payments team` still exists

#### Scenario: Deleting a workspace deletes its team
- **GIVEN** `Payments team` owns and shares no feature flag and its team holds an assignment for `dev-1`
- **WHEN** an administrator deletes `Payments team`
- **THEN** the response is 204, `GET /api/v1/workspaces/{id}/team` returns 404, and `dev-1` and the assigned role still exist

#### Scenario: A team with assignments does not block the delete
- **GIVEN** `Payments team` owns and shares no feature flag and its team holds three assignments
- **WHEN** an administrator deletes `Payments team`
- **THEN** the response is 204, not 409

#### Scenario: A caller who may not delete is refused before every other outcome
- **GIVEN** a valid token that matches a user assigned only `Developer` on `Dev`
- **WHEN** the client deletes `Global` with `If-Match: abc`, and deletes an unknown identifier
- **THEN** both responses are 403, not 412, 409, or 404

### Requirement: Workspace optimistic concurrency
The system SHALL keep a numeric version per workspace, exposed as a quoted-decimal `ETag` and omitted from the body. Update and delete SHALL accept an optional `If-Match`, proceed when it is omitted or matches, and otherwise return 412 without changing state. An update without `If-Match` that still conflicts after 10 retries SHALL return 409 without applying the change.

#### Scenario: Matching If-Match
- **WHEN** a workspace with `ETag` `"1"` is updated with `If-Match: "1"`
- **THEN** the response is 200 with `ETag` `"2"`

#### Scenario: Stale If-Match on update
- **WHEN** a workspace with `ETag` `"2"` is updated with `If-Match: "1"`
- **THEN** the response is 412 and the name, description, default workflow, and `ETag` are unchanged

#### Scenario: Stale If-Match on delete
- **WHEN** a workspace with `ETag` `"2"` is deleted with `If-Match: "1"`
- **THEN** the response is 412 and the workspace still exists

#### Scenario: Retries are exhausted
- **WHEN** concurrent changes defeat an update without `If-Match` on the initial attempt and all 10 retries
- **THEN** the response is 409 with `title` `Concurrent update conflict` and the change is not applied

### Requirement: Workflow renames do not change workspace versions
Renaming a workflow SHALL NOT change the `ETag` or `updatedAt` of any workspace that uses it as its default workflow, even though the workspace's `defaultWorkflow` shows the new name.

#### Scenario: Version and timestamp survive a workflow rename
- **WHEN** a workspace with `ETag` `"1"` uses workflow `Release path`, that workflow is renamed `Release route`, and the workspace is retrieved
- **THEN** `defaultWorkflow.name` is `Release route`, the `ETag` is still `"1"`, and `updatedAt` is unchanged

#### Scenario: An If-Match taken before a workflow rename still succeeds
- **WHEN** the default workflow of a workspace with `ETag` `"1"` is renamed and the workspace is then updated with `If-Match: "1"`
- **THEN** the response is 200 with `ETag` `"2"`, not 412

### Requirement: Workspace saves are safe against concurrent workflow deletion
A workspace create or update colliding with the deletion of the workflow it names as default SHALL never produce a 5xx, leave a workspace referring to a missing workflow, or store a workspace the delete did not see. Each collision SHALL end in a 4xx for exactly one of the two requests, or both succeed in an order that leaves the default workflow existing.

#### Scenario: Workspace create collides with deletion of its default workflow
- **WHEN** a client deletes a workflow used by no workspace while another concurrently creates a workspace with that workflow as its default
- **THEN** either the create returns 201 and the delete returns 409, or the delete returns 204 and the create returns 400 with an `errors` entry for `defaultWorkflowId`

#### Scenario: Workspace update collides with deletion of its new default workflow
- **WHEN** a client deletes a workflow used by no workspace while another concurrently updates a workspace to use it as default
- **THEN** either the update returns 200 and the delete returns 409, or the delete returns 204 and the update returns 400 with an `errors` entry for `defaultWorkflowId`

#### Scenario: No workspace is left pointing at a missing workflow
- **WHEN** either collision above has finished
- **THEN** every listed workspace has a `defaultWorkflow` whose `id` can be retrieved from `/api/v1/workflows`

### Requirement: Workspace error and malformed request handling
Every workspace API error SHALL be `application/problem+json` containing `title`, `status`, `detail`, and `instance`, with no stack trace or exception class name. Malformed JSON, unknown properties, unsupported content type, and an invalid UUID in the path SHALL return 400. Field errors SHALL appear in an `errors` array of `field`, `code`, and `message`.

#### Scenario: Unknown property is rejected
- **WHEN** a create body is otherwise valid but also contains `color`
- **THEN** the response is 400 with an `errors` entry for `color` and nothing is stored

#### Scenario: Unreadable request is rejected
- **WHEN** a client sends malformed JSON, a `text/plain` body, or `GET /api/v1/workspaces/not-a-uuid`
- **THEN** the response is 400 `application/problem+json` with `status` `400` and no stack trace

### Requirement: Workspace API requires a valid token and writes need Manage-Workspace
The Workspace API SHALL require a valid JWT bearer token on every request, as defined by the `api-authentication` capability. Any valid token SHALL be allowed to read workspaces; no role is required. A create or a delete SHALL be allowed only to an administrator, or to a registered user who holds `Manage-Workspace` directly on at least one environment. An update SHALL be allowed to the same callers and also to a registered user who holds `Manage-Workspace` through the team of the workspace being updated, as defined by "Workspace writes need an administrator or Manage-Workspace" in `api-authentication`. Any other caller SHALL get 403 `application/problem+json` and nothing SHALL change. The 403 SHALL precede every validation, lookup, and precondition outcome of this capability.

#### Scenario: Read with a valid token succeeds
- **GIVEN** a valid token that has no roles and matches no user
- **WHEN** a client lists workspaces
- **THEN** the response is 200

#### Scenario: Write with a valid token and no stored grant is forbidden
- **GIVEN** a valid token that has no roles and matches no user
- **WHEN** a client creates a valid workspace
- **THEN** the response is 403 `application/problem+json` and no workspace is created

#### Scenario: A manager by grant creates a workspace
- **GIVEN** a valid token that matches a user assigned `Manager` on `Dev`
- **WHEN** the client creates a valid workspace
- **THEN** the response is 201

#### Scenario: Bootstrap token writes a workspace
- **GIVEN** a valid token carrying the bootstrap role value
- **WHEN** the client creates a valid workspace
- **THEN** the response is 201

#### Scenario: A role without Manage-Workspace cannot write
- **GIVEN** a valid token that matches a user assigned only `Developer` on `Dev`
- **WHEN** the client sends `POST /api/v1/workspaces` with a valid body, `PUT` on an existing workspace, and `DELETE` on an unused workspace
- **THEN** every response is 403, no workspace is created, and the other two workspaces are unchanged

#### Scenario: A team-only manager edits only its own workspace
- **GIVEN** a valid token that matches a user assigned `Manager` on `Dev` through `Payments team` and holding no direct assignment
- **WHEN** the client sends a valid `PUT` on `Payments team`, a valid `PUT` on `Search team`, `DELETE` on `Payments team`, and `POST /api/v1/workspaces` with a valid body
- **THEN** the responses are 200, 403, 403, and 403

#### Scenario: Forbidden beats validation and not-found
- **GIVEN** a valid token that matches no user
- **WHEN** the client sends `POST /api/v1/workspaces` with an invalid body, `PUT /api/v1/workspaces/{unknownId}` with a valid body, `DELETE /api/v1/workspaces/{unknownId}`, and `DELETE` on `Global` with `If-Match: abc`
- **THEN** every response is 403, not 400, 404, 409, or 412

#### Scenario: A permitted caller reaches validation and not-found
- **GIVEN** a valid token carrying the bootstrap role value
- **WHEN** the client sends `POST /api/v1/workspaces` with an invalid body and `DELETE /api/v1/workspaces/{unknownId}`
- **THEN** the responses are 400 and 404

#### Scenario: A refused write is logged with its reason
- **GIVEN** a valid token that matches no user
- **WHEN** the client sends `POST /api/v1/workspaces` with a valid body
- **THEN** a log entry contains the reason `user not registered` and no token text

#### Scenario: Read without a token is rejected
- **WHEN** a client lists workspaces without an `Authorization` header
- **THEN** the response is 401 `application/problem+json`

#### Scenario: Write without a token is rejected and stores nothing
- **WHEN** a client creates a valid workspace without an `Authorization` header
- **THEN** the response is 401 `application/problem+json` and no workspace is created

#### Scenario: Wrong-tenant token is rejected
- **WHEN** a client lists workspaces with a token whose `tid` differs from the configured tenant id
- **THEN** the response is 401
