# Spec Delta

## REMOVED Requirements

### Requirement: Workspace API requires a valid token
**Reason**: Its statement that any valid token may write workspaces, and its scenario "Write with a valid token succeeds", are no longer true: workspace writes now need an administrator or `Manage-Workspace`.
**Migration**: See "Workspace API requires a valid token and writes need Manage-Workspace" below and "Workspace writes need an administrator or Manage-Workspace" in `api-authentication`. Callers that write workspaces need a stored `Manage-Workspace` grant, the `Admin` role, or the bootstrap token.

## ADDED Requirements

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

## MODIFIED Requirements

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
