# Spec Delta

## RENAMED Requirements

- FROM: `### Requirement: Workflow API requires a valid token`
- TO: `### Requirement: Workflow API requires a valid token and writes need a stored grant`

## MODIFIED Requirements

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
