## ADDED Requirements

### Requirement: Feature Flag API requires a valid token
The Feature Flag API SHALL require a valid JWT bearer token on every request, as defined by the `api-authentication` capability. Any valid token SHALL be allowed to read and write feature flags; no role is required. The earlier accepted risk of an open API no longer applies.

#### Scenario: Read with a valid token succeeds
- **WHEN** a client lists feature flags with a valid token that has no roles
- **THEN** the response is 200

#### Scenario: Write with a valid token succeeds
- **WHEN** a client creates a valid feature flag with a valid token that has no roles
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

## REMOVED Requirements

### Requirement: Unauthenticated access to the Feature Flag API
**Reason**: The accepted risk of an open API ends; every `/api/v1/**` route requires a valid JWT.
**Migration**: Send `Authorization: Bearer <token>` on every request. See "Feature Flag API requires a valid token" and the `api-authentication` capability.
