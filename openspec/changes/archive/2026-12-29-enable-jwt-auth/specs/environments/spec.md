## ADDED Requirements

### Requirement: Environment API requires a valid token
The Environment API SHALL require a valid JWT bearer token on every request, as defined by the `api-authentication` capability. Any valid token SHALL be allowed to read and write environments; no role is required.

#### Scenario: Read with a valid token succeeds
- **WHEN** a client sends `GET /api/v1/environments` with a valid token that has no roles
- **THEN** the response is 200

#### Scenario: Write with a valid token succeeds
- **WHEN** a client sends `POST /api/v1/environments` with a valid body and a valid token that has no roles
- **THEN** the response is 201

#### Scenario: Read without a token is rejected
- **WHEN** a client sends `GET /api/v1/environments` without an `Authorization` header
- **THEN** the response is 401 `application/problem+json`

#### Scenario: Write without a token is rejected and stores nothing
- **WHEN** a client sends `POST /api/v1/environments` with a valid body and without an `Authorization` header
- **THEN** the response is 401 `application/problem+json` and no environment is created

#### Scenario: Expired token is rejected
- **WHEN** a client sends `GET /api/v1/environments` with a token that expired 120 seconds ago
- **THEN** the response is 401

## REMOVED Requirements

### Requirement: Unauthenticated access to the Environment API
**Reason**: The API is no longer open; every `/api/v1/**` route requires a valid JWT.
**Migration**: Send `Authorization: Bearer <token>` on every request. See "Environment API requires a valid token" and the `api-authentication` capability.
