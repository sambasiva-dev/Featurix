# Spec Delta

## REMOVED Requirements

### Requirement: Role API requires a valid token and role writes require an administrator
**Reason**: Its statement that stored roles "SHALL NOT restrict workspace writes", and its scenario "Roles do not restrict other APIs", are no longer true: stored roles now decide workspace writes through `Manage-Workspace`.
**Migration**: See "Role API requires a valid token, role writes require an administrator, and stored roles decide other writes" below. Role write rules are unchanged; only the workspace sentence and its scenarios change.

## ADDED Requirements

### Requirement: Role API requires a valid token, role writes require an administrator, and stored roles decide other writes
The Role API SHALL require a valid JWT bearer token on every request, as defined by the `api-authentication` capability. GET on roles and responsibilities SHALL need only a valid token. POST, PUT, and DELETE under `/api/v1/roles/**`, including grants, SHALL require an administrator as defined by `api-authentication`, else 403. Stored roles decide feature flag, environment, workflow, and workspace writes through user assignments, and feature flag writes and workspace edits also through team assignments, as defined by `api-authentication` and `workspace-teams`: `Manage-Workspace` decides workspace writes, and no role restricts a read other than of users and teams.

#### Scenario: Read with a valid token succeeds
- **WHEN** a client lists roles with a valid token that has no roles
- **THEN** the response is 200

#### Scenario: Admin write succeeds
- **WHEN** a client creates a valid role with a valid token whose `roles` claim contains `featurix-admin` (the bootstrap role value)
- **THEN** the response is 201

#### Scenario: Stored administrator write succeeds
- **WHEN** a client whose valid token matches a user assigned `Admin` on `Dev` creates a valid role
- **THEN** the response is 201

#### Scenario: Non-admin write is forbidden
- **WHEN** a client creates a valid role with a valid token that is not the bootstrap token and matches no user assigned `Admin`
- **THEN** the response is 403 `application/problem+json` and no role is created

#### Scenario: Read without a token is rejected
- **WHEN** a client lists roles without an `Authorization` header
- **THEN** the response is 401 `application/problem+json`

#### Scenario: Write without a token is rejected
- **WHEN** a client creates a valid role without an `Authorization` header
- **THEN** the response is 401 `application/problem+json` and no role is created

#### Scenario: Roles restrict workspace writes but not reads
- **GIVEN** a valid token that is not the bootstrap token and matches a user assigned only `Developer` on `Dev`
- **WHEN** the client lists feature flags and creates a valid workspace
- **THEN** the responses are 200 and 403, and no workspace is created; the same user's environment delete also gets 403

#### Scenario: Manage-Workspace in a stored role allows workspace writes
- **GIVEN** a valid token that matches a user assigned `Manager` on `Dev`, which holds `Manage-Workspace`
- **WHEN** the client creates a valid workspace
- **THEN** the response is 201

#### Scenario: Removing Manage-Workspace from a role removes the workspace write
- **GIVEN** a user is assigned `Manager` on `Dev` and an administrator removes `Manage-Workspace` on `Dev` from `Manager`
- **WHEN** the user's client creates a valid workspace
- **THEN** the response is 403 and no workspace is created

#### Scenario: Deleting an environment without a token is rejected
- **WHEN** a client deletes an unused environment without an `Authorization` header
- **THEN** the response is 401 and the environment still exists
