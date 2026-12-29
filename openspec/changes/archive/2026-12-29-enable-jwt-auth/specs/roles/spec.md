## ADDED Requirements

### Requirement: Role API requires a valid token and role writes require featurix-admin
The Role API SHALL require a valid JWT bearer token on every request, as defined by the `api-authentication` capability. GET requests on roles and responsibilities SHALL need only a valid token. POST, PUT, and DELETE under `/api/v1/roles/**`, including grants, SHALL also require `featurix-admin` in the token's roles claim and SHALL get 403 otherwise. Stored roles and grants SHALL NOT restrict any other API; every other API needs only a valid token.

#### Scenario: Read with a valid token succeeds
- **WHEN** a client lists roles with a valid token that has no roles
- **THEN** the response is 200

#### Scenario: Admin write succeeds
- **WHEN** a client creates a valid role with a valid token whose `roles` claim contains `featurix-admin`
- **THEN** the response is 201

#### Scenario: Non-admin write is forbidden
- **WHEN** a client creates a valid role with a valid token that has no `featurix-admin` role
- **THEN** the response is 403 `application/problem+json` and no role is created

#### Scenario: Read without a token is rejected
- **WHEN** a client lists roles without an `Authorization` header
- **THEN** the response is 401 `application/problem+json`

#### Scenario: Write without a token is rejected
- **WHEN** a client creates a valid role without an `Authorization` header
- **THEN** the response is 401 `application/problem+json` and no role is created

#### Scenario: Roles do not restrict other APIs
- **WHEN** a client holding a valid token without `featurix-admin`, and holding a stored role without `Manage-Flag`, deletes an unused environment
- **THEN** the response is 204 and not 401 or 403

#### Scenario: Deleting an environment without a token is rejected
- **WHEN** a client deletes an unused environment without an `Authorization` header
- **THEN** the response is 401 and the environment still exists

## REMOVED Requirements

### Requirement: Unauthenticated access to the Role API
**Reason**: The API is no longer open; every `/api/v1/**` route requires a valid JWT, and role writes require `featurix-admin`. This also supersedes the scenario about deleting an unused environment without an `Authorization` header.
**Migration**: Send `Authorization: Bearer <token>` on every request; role writes need a token carrying `featurix-admin`. See "Role API requires a valid token and role writes require featurix-admin" and the `api-authentication` capability.
