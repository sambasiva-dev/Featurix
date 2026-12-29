# Spec Delta

## MODIFIED Requirements

### Requirement: Delete a workspace
The system SHALL delete a workspace on `DELETE /api/v1/workspaces/{workspaceId}` with a 204 empty response, deleting no workflow, or return 404 if it does not exist. As for update, a malformed `If-Match` (not a quoted decimal) SHALL return 412 even when the workspace is unknown. A workspace that owns a feature flag, or has a feature flag shared with it, SHALL NOT be deleted: the response SHALL be 409 `application/problem+json` whose `detail` names every such feature flag as `NAME (Environment)`, its stored name and its environment's current name, and states that the workspace is in use, and nothing SHALL change. When the refused delete's names query finds no blocking feature flag, because the blocker was removed between the refusal and the read, the service SHALL retry the delete up to 10 times; if every attempt is refused and its names query finds no blocking feature flag, the response SHALL be 409 with `title` `Concurrent update conflict`, whose `detail` names no feature flag, and the workspace SHALL NOT be deleted. When a delete has several faults, only the first in this order SHALL be reported: malformed `If-Match` (412), unknown workspace (404), stale `If-Match` (412), Global (409), workspace in use by feature flags (409).

#### Scenario: Delete with a malformed If-Match on an unknown workspace
- **WHEN** a client deletes an identifier that matches no workspace with `If-Match: abc`
- **THEN** the response is 412

#### Scenario: Delete an existing workspace
- **WHEN** a client deletes a workspace whose default workflow is `Standard Release` and that owns and shares no feature flag
- **THEN** the response is 204, retrieving the workspace returns 404, and `Standard Release` still exists

#### Scenario: Delete of an unknown workspace
- **WHEN** a client deletes an identifier that matches no workspace
- **THEN** the response is 404 `application/problem+json`

#### Scenario: Unknown workspace is reported before a stale tag
- **WHEN** a client deletes an identifier that matches no workspace with `If-Match: "1"`
- **THEN** the response is 404

#### Scenario: Delete a workspace that owns a feature flag
- **WHEN** `Payments team` owns the feature flag `PAY-API` in `Dev` and a client deletes `Payments team`
- **THEN** the response is 409 `application/problem+json` whose `detail` contains `PAY-API (Dev)`, and `Payments team` and `PAY-API` are unchanged

#### Scenario: Delete a workspace that has a feature flag shared with it
- **WHEN** `Search team` has the feature flag `SHARED-TOGGLE` in `Test` shared with it by `Payments team`, and a client deletes `Search team`
- **THEN** the response is 409 `application/problem+json` whose `detail` contains `SHARED-TOGGLE (Test)`, and `Search team` still exists

#### Scenario: A name held in two environments is listed with both qualifiers
- **WHEN** `Payments team` owns `PAY-API` in `Dev` and `PAY-API` in `Test`, and a client deletes `Payments team`
- **THEN** the response is 409 whose `detail` contains `PAY-API (Dev)` and `PAY-API (Test)`, and nothing changes

#### Scenario: The environment's current name is used
- **WHEN** `Payments team` owns `PAY-API` in `Dev`, `Dev` is renamed `Development`, and a client deletes `Payments team`
- **THEN** the response is 409 whose `detail` contains `PAY-API (Development)` and not `PAY-API (Dev)`

#### Scenario: A stale tag is reported before the in-use refusal
- **WHEN** `Payments team` owns `PAY-API` and a client deletes `Payments team` with `If-Match: "1"` while its `ETag` is `"2"`
- **THEN** the response is 412 and `Payments team` still exists

#### Scenario: Global is reported before the in-use refusal
- **WHEN** Global owns the feature flag `CORE-TOGGLE` and a client deletes Global
- **THEN** the response is 409 `application/problem+json` whose `detail` states that Global cannot be deleted, and Global and `CORE-TOGGLE` are unchanged

#### Scenario: Delete retries are exhausted when the names query finds no blocking flag
- **WHEN** a client deletes `Payments team`, the initial attempt and all 10 retries are each refused, and each refused delete's names query finds no blocking feature flag because the blocker was removed between the refusal and the read
- **THEN** the response is 409 with `title` `Concurrent update conflict`, the `detail` names no feature flag, and `Payments team` still exists
