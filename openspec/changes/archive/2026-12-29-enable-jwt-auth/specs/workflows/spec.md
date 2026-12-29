## ADDED Requirements

### Requirement: Workflow API requires a valid token
The Workflow API SHALL require a valid JWT bearer token on every request, as defined by the `api-authentication` capability. Any valid token SHALL be allowed to read and write workflows; no role is required.

#### Scenario: Read with a valid token succeeds
- **WHEN** a client lists workflows with a valid token that has no roles
- **THEN** the response is 200

#### Scenario: Write with a valid token succeeds
- **WHEN** a client creates a valid workflow with a valid token that has no roles
- **THEN** the response is 201

#### Scenario: Read without a token is rejected
- **WHEN** a client lists workflows without an `Authorization` header
- **THEN** the response is 401 `application/problem+json`

#### Scenario: Write without a token is rejected and stores nothing
- **WHEN** a client creates a valid workflow without an `Authorization` header
- **THEN** the response is 401 `application/problem+json` and no workflow is created

#### Scenario: Wrong-audience token is rejected
- **WHEN** a client lists workflows with a token whose `aud` is `other-api`
- **THEN** the response is 401

## REMOVED Requirements

### Requirement: Unauthenticated access to the Workflow API
**Reason**: The API is no longer open; every `/api/v1/**` route requires a valid JWT.
**Migration**: Send `Authorization: Bearer <token>` on every request. See "Workflow API requires a valid token" and the `api-authentication` capability.
