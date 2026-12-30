# Spec Delta

## MODIFIED Requirements

### Requirement: Feature Flag API requires a valid token and writes need a stored grant
The Feature Flag API SHALL require a valid JWT bearer token on every request, as defined by the `api-authentication` capability. Any valid token SHALL be allowed to read feature flags of any workspace. A create SHALL need `Manage-Flag` and an update `Edit-Flag` on the flag's environment, held directly or through the team of the workspace that owns the flag, as defined by "Feature flag writes need a stored grant" in `api-authentication`; any other caller SHALL get 403 `application/problem+json` and nothing SHALL change.

#### Scenario: Read with a valid token succeeds
- **WHEN** a client lists feature flags with a valid token that has no roles
- **THEN** the response is 200

#### Scenario: Write with a valid token and no stored grant is forbidden
- **WHEN** a client creates a valid feature flag with a valid token that has no roles and matches no registered user
- **THEN** the response is 403 `application/problem+json` and no feature flag is created

#### Scenario: Write with a valid token succeeds
- **WHEN** a client creates a valid feature flag for environment `Dev` with a valid token that has no roles claim but matches a user assigned `Developer` on `Dev`, which holds `Manage-Flag` there
- **THEN** the response is 201

#### Scenario: Write through the owning workspace's team succeeds
- **GIVEN** a valid token that has no roles claim and matches a user with no direct assignment, assigned `Developer` on `Dev` through `Payments team`
- **WHEN** the client creates a valid feature flag owned by `Payments team` for environment `Dev`, and then updates it
- **THEN** the responses are 201 and 200

#### Scenario: A team grant in another workspace is forbidden
- **GIVEN** a valid token that matches a user assigned `Developer` on `Dev` through `Payments team` only
- **WHEN** the client creates a valid feature flag owned by `Search team` for environment `Dev`
- **THEN** the response is 403 `application/problem+json` and no feature flag is created

#### Scenario: Update with an Edit-Flag assignment succeeds and create is forbidden
- **WHEN** a client whose valid token matches a user assigned `Tester` on `Test` updates a feature flag in `Test` with a valid body and then creates a valid feature flag for `Test`
- **THEN** the responses are 200 and 403

#### Scenario: Bootstrap token writes
- **WHEN** a client with a valid token carrying the bootstrap role value creates a valid feature flag
- **THEN** the response is 201

#### Scenario: Read without a token is rejected
- **WHEN** a client lists feature flags without an `Authorization` header
- **THEN** the response is 401 `application/problem+json`

#### Scenario: Write without a token is rejected and stores nothing
- **WHEN** a client creates a valid feature flag without an `Authorization` header
- **THEN** the response is 401 `application/problem+json` and no feature flag is created

#### Scenario: Token with a bad signature is rejected
- **WHEN** a client lists feature flags with a token whose payload was altered after signing
- **THEN** the response is 401
