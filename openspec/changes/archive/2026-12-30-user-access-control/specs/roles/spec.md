# Spec Delta

## RENAMED Requirements

- FROM: `### Requirement: Role API requires a valid token and role writes require featurix-admin`
- TO: `### Requirement: Role API requires a valid token and role writes require an administrator`

## MODIFIED Requirements

### Requirement: Role API requires a valid token and role writes require an administrator
The Role API SHALL require a valid JWT bearer token on every request, as defined by the `api-authentication` capability. GET on roles and responsibilities SHALL need only a valid token. POST, PUT, and DELETE under `/api/v1/roles/**`, including grants, SHALL require an administrator as defined by `api-authentication`, else 403. Stored roles decide feature flag, environment, and workflow writes through user assignments; they SHALL NOT restrict workspace writes.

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

#### Scenario: Roles do not restrict other APIs
- **WHEN** a client holding a valid token that is not the bootstrap token, and matching a user assigned only `Developer` on `Dev`, lists feature flags and creates a valid workspace
- **THEN** the responses are 200 and 201, not 401 or 403; reads and workspace writes need only a valid token, while the same user's environment delete gets 403

#### Scenario: Deleting an environment without a token is rejected
- **WHEN** a client deletes an unused environment without an `Authorization` header
- **THEN** the response is 401 and the environment still exists
