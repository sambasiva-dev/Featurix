# api-authentication Specification

## Purpose

Defines how the Featurix API authenticates callers with JWT bearer tokens, which callers may use which routes, and how authentication and authorization failures are reported and logged.

## Requirements

### Requirement: Every versioned API route requires a valid JWT
Every route under `/api/v1/**` SHALL require an `Authorization: Bearer` token. A request without one, or with a token that is not a well-formed JWT, SHALL get 401. There SHALL be no setting, profile, or header that turns authentication off.

#### Scenario: Valid token is accepted
- **WHEN** a client sends `GET /api/v1/environments` with a valid token
- **THEN** the response is 200

#### Scenario: Missing token is rejected
- **WHEN** a client sends `GET /api/v1/environments` without an `Authorization` header
- **THEN** the response is 401

#### Scenario: Malformed token is rejected
- **WHEN** a client sends `GET /api/v1/environments` with `Authorization: Bearer not-a-jwt`
- **THEN** the response is 401

#### Scenario: Non-bearer scheme is rejected
- **WHEN** a client sends `GET /api/v1/environments` with `Authorization: Basic dXNlcjpwYXNz`
- **THEN** the response is 401

#### Scenario: No profile disables authentication
- **WHEN** the API runs under each of the `default`, `local`, and `test` profiles and a client sends `GET /api/v1/workflows` without a token
- **THEN** the response is 401 under every profile

### Requirement: Token signature and issuer are verified
The system SHALL accept a token only if its signature verifies against the keys published by the configured issuer and its `iss` claim equals the configured issuer.

#### Scenario: Token signed by the configured issuer is accepted
- **WHEN** a client sends a token signed with the issuer's published key and `iss` equal to the configured issuer
- **THEN** the response to `GET /api/v1/environments` is 200

#### Scenario: Bad signature is rejected
- **WHEN** a client sends a token whose payload was altered after signing, or that was signed with a key the issuer does not publish
- **THEN** the response is 401

#### Scenario: Wrong issuer is rejected
- **WHEN** a client sends a correctly signed token whose `iss` differs from the configured issuer
- **THEN** the response is 401

#### Scenario: Unsigned token is rejected
- **WHEN** a client sends a token whose header sets `alg` to `none`
- **THEN** the response is 401

### Requirement: Token expiry and start time allow 60 seconds of leeway
The system SHALL reject a token whose `exp` is more than 60 seconds in the past and a token whose `nbf` is more than 60 seconds in the future. A token within 60 seconds of either bound SHALL be accepted.

#### Scenario: Token expired 30 seconds ago is accepted
- **WHEN** a client sends an otherwise valid token whose `exp` was 30 seconds ago
- **THEN** the response is 200

#### Scenario: Token expired 120 seconds ago is rejected
- **WHEN** a client sends an otherwise valid token whose `exp` was 120 seconds ago
- **THEN** the response is 401

#### Scenario: Token valid from 30 seconds in the future is accepted
- **WHEN** a client sends an otherwise valid token whose `nbf` is 30 seconds in the future
- **THEN** the response is 200

#### Scenario: Token not valid for another 120 seconds is rejected
- **WHEN** a client sends an otherwise valid token whose `nbf` is 120 seconds in the future
- **THEN** the response is 401

### Requirement: Token audience must match the configured audience
The system SHALL accept a token only if its `aud` claim contains the single configured audience. The default audience for local and test use SHALL be `featurix-api`.

#### Scenario: Matching audience is accepted
- **WHEN** a client sends an otherwise valid token with `aud` equal to `featurix-api` and the configured audience is `featurix-api`
- **THEN** the response is 200

#### Scenario: Wrong audience is rejected
- **WHEN** a client sends an otherwise valid token with `aud` equal to `other-api`
- **THEN** the response is 401

#### Scenario: Missing audience is rejected
- **WHEN** a client sends an otherwise valid token with no `aud` claim
- **THEN** the response is 401

### Requirement: Token tenant must match the configured tenant
The system SHALL accept a token only if the claim named by the configured tenant claim (default `tid`) equals the single configured tenant id.

#### Scenario: Matching tenant is accepted
- **WHEN** a client sends an otherwise valid token whose `tid` equals the configured tenant id
- **THEN** the response is 200

#### Scenario: Wrong tenant is rejected
- **WHEN** a client sends an otherwise valid token whose `tid` is a different GUID from the configured tenant id
- **THEN** the response is 401

#### Scenario: Missing tenant claim is rejected
- **WHEN** a client sends an otherwise valid token with no `tid` claim
- **THEN** the response is 401

### Requirement: Any valid token may call any route except role writes
A valid token, with or without any role, SHALL be allowed to call every `/api/v1/**` route except POST, PUT, and DELETE under `/api/v1/roles/**`. The system SHALL NOT consult stored roles or grants when deciding access.

#### Scenario: Token without roles reads and writes other resources
- **WHEN** a client with a valid token that has no `roles` claim sends `POST /api/v1/environments` with a valid body and then `GET /api/v1/feature-flags`
- **THEN** the responses are 201 and 200

#### Scenario: Token without roles deletes an unused environment
- **WHEN** a client with a valid token that has no `roles` claim deletes an unused environment
- **THEN** the response is 204

#### Scenario: Stored roles do not affect access
- **WHEN** the caller's token carries no `featurix-admin` role, even though a stored role named `Admin` exists, and the caller sends `POST /api/v1/roles`
- **THEN** the response is 403

### Requirement: Role writes require the featurix-admin role
POST, PUT, and DELETE under `/api/v1/roles/**`, including role grants, SHALL require the value `featurix-admin` in the claim named by the configured roles claim (default `roles`). GET on roles and on responsibilities SHALL need only a valid token. A valid token without `featurix-admin` on a role write SHALL get 403.

#### Scenario: Admin creates a role
- **WHEN** a client with a valid token whose `roles` claim contains `featurix-admin` sends `POST /api/v1/roles` with a valid body
- **THEN** the response is 201

#### Scenario: Non-admin role write is forbidden
- **WHEN** a client with a valid token whose `roles` claim is `["reader"]` sends `POST /api/v1/roles` with a valid body
- **THEN** the response is 403 and no role is stored

#### Scenario: Non-admin grant change is forbidden
- **WHEN** a client with a valid token without `featurix-admin` sends `PUT` or `DELETE` on `/api/v1/roles/{roleId}/grants/{grantId}`
- **THEN** the response is 403 and the grants are unchanged

#### Scenario: Non-admin role update and delete are forbidden
- **WHEN** a client with a valid token without `featurix-admin` sends `PUT` and `DELETE` on `/api/v1/roles/{roleId}`
- **THEN** both responses are 403 and the role is unchanged

#### Scenario: Non-admin reads roles and responsibilities
- **WHEN** a client with a valid token without `featurix-admin` sends `GET /api/v1/roles` and `GET /api/v1/responsibilities`
- **THEN** both responses are 200

#### Scenario: Role name must match exactly
- **WHEN** a client with a valid token whose `roles` claim is `["ROLE_featurix-admin"]` or `["Featurix-Admin"]` sends `POST /api/v1/roles`
- **THEN** the response is 403

### Requirement: Client-credentials tokens are treated like user tokens
A token obtained through the client-credentials flow SHALL be validated by the same rules as a token issued to a UI user. Such a token carrying the app role `featurix-admin` in the roles claim SHALL be accepted on role writes.

#### Scenario: Client-credentials token with app role writes roles
- **WHEN** a client sends a valid client-credentials token whose `roles` claim contains `featurix-admin` to `POST /api/v1/roles` with a valid body
- **THEN** the response is 201

#### Scenario: Client-credentials token without app role is limited
- **WHEN** a client sends a valid client-credentials token with no `roles` claim to `POST /api/v1/roles` and then to `GET /api/v1/roles`
- **THEN** the responses are 403 and 200

### Requirement: Seeded Admin role is unrelated to the token role
The seeded role named `Admin` SHALL have no effect on authentication or authorization. Only the `featurix-admin` value in the token SHALL grant access to role writes.

#### Scenario: Token role named Admin is not enough
- **WHEN** a client with a valid token whose `roles` claim is `["Admin"]` sends `POST /api/v1/roles` with a valid body
- **THEN** the response is 403

#### Scenario: Admin token role is not needed for the seeded role to exist
- **WHEN** a client with a valid token without roles lists roles on a freshly initialized system
- **THEN** the response is 200 and includes the role named `Admin`

### Requirement: Authentication failures return 401 problem details
A request with a missing, malformed, expired, not-yet-valid, wrong-audience, wrong-tenant, wrong-issuer, or badly signed token SHALL get 401 with `Content-Type: application/problem+json`, `status` `401`, `title`, `detail`, `instance` equal to the request path, and a `WWW-Authenticate` header starting with `Bearer`. The body SHALL NOT contain a stack trace, exception class name, or the token.

#### Scenario: 401 response shape for a missing token
- **WHEN** a client sends `GET /api/v1/workspaces` without a token
- **THEN** the response is 401 with `Content-Type: application/problem+json`, `status` `401`, `instance` `/api/v1/workspaces`, a `WWW-Authenticate` header starting with `Bearer`, and no `stackTrace` or `trace` property

#### Scenario: Every rejection cause returns the same status
- **WHEN** a client sends a token that is expired by 120 seconds, not valid for 120 seconds, for audience `other-api`, for a different tenant, from a different issuer, or badly signed
- **THEN** each response is 401 `application/problem+json` with a `WWW-Authenticate` header starting with `Bearer`, and the `type` and `detail` values are identical across all six responses, so a caller cannot tell the cause apart

#### Scenario: Response does not echo the token
- **WHEN** a client sends `Authorization: Bearer abc.def.ghi`
- **THEN** the 401 response body does not contain `abc.def.ghi`

### Requirement: Authorization failures return 403 problem details
A valid token that lacks `featurix-admin` on a role write SHALL get 403 with `Content-Type: application/problem+json`, `status` `403`, `title`, `detail`, and `instance` equal to the request path, with no stack trace or exception class name.

#### Scenario: 403 response shape
- **WHEN** a client with a valid token without `featurix-admin` sends `DELETE /api/v1/roles/{roleId}`
- **THEN** the response is 403 with `Content-Type: application/problem+json`, `status` `403`, `instance` equal to `/api/v1/roles/{roleId}`, and no `stackTrace` or `trace` property

#### Scenario: 403 carries no bearer challenge
- **WHEN** a client with a valid token without `featurix-admin` sends `POST /api/v1/roles`
- **THEN** the response is 403 and has no `WWW-Authenticate` header

### Requirement: Checks run in a fixed order
The system SHALL check the token (401) first, then the admin rule (403), and only then validate the request or look up the resource. An unauthenticated or forbidden request SHALL NOT reveal whether a resource exists or whether its body is valid.

#### Scenario: Missing token beats validation and not-found
- **WHEN** a client without a token sends `POST /api/v1/roles` with an invalid body, and `GET /api/v1/environments/{unknownId}` for an unknown UUID
- **THEN** both responses are 401, not 400 or 404

#### Scenario: Missing admin role beats validation and not-found
- **WHEN** a client with a valid token without `featurix-admin` sends `POST /api/v1/roles` with an invalid body, and `DELETE /api/v1/roles/{unknownId}` for an unknown UUID
- **THEN** both responses are 403, not 400 or 404

#### Scenario: Admin reaches validation and not-found
- **WHEN** a client with a valid token containing `featurix-admin` sends `POST /api/v1/roles` with an invalid body, and `DELETE /api/v1/roles/{unknownId}` for an unknown UUID
- **THEN** the responses are 400 and 404

### Requirement: Health endpoint is open and everything else under actuator is protected
`GET /actuator/health` SHALL respond without a token. Every other actuator route, and every route the API does not serve (including `/v3/api-docs`), SHALL require a valid token, so that an unknown route answers 401 without a token and 404 with one.

#### Scenario: Health without token
- **WHEN** a client sends `GET /actuator/health` without an `Authorization` header
- **THEN** the response is 200 with body `status` equal to `UP`

#### Scenario: Other actuator route without token
- **WHEN** a client sends `GET /actuator/info` without an `Authorization` header
- **THEN** the response is 401

#### Scenario: Unserved OpenAPI route requires a token
- **WHEN** a client sends `GET /v3/api-docs` without a token, and then with a valid token
- **THEN** the responses are 401 and 404

### Requirement: Required authentication settings must be set
The issuer, the single tenant id, and the single audience SHALL be set through configuration, not code. The system SHALL refuse to start if the issuer, tenant id, or audience is not set.

#### Scenario: Missing audience setting stops startup
- **WHEN** the API is started with no audience configured
- **THEN** startup fails and no request is served

#### Scenario: Missing issuer setting stops startup
- **WHEN** the API is started with no issuer configured
- **THEN** startup fails, the failure names the issuer setting, and no request is served

#### Scenario: Missing tenant id setting stops startup
- **WHEN** the API is started with no tenant id configured
- **THEN** startup fails, the failure names the tenant id setting, and no request is served

### Requirement: Claim names are configurable
The names of the tenant claim (default `tid`), the audience claim (default `aud`), and the roles claim (default `roles`) SHALL be set through configuration, not code. A configured name replaces the default.

#### Scenario: Custom roles claim name is honored
- **WHEN** the roles claim name is configured as `groups` and a client sends a valid token whose `groups` claim contains `featurix-admin` to `POST /api/v1/roles` with a valid body
- **THEN** the response is 201

#### Scenario: Default roles claim is ignored when another is configured
- **WHEN** the roles claim name is configured as `groups` and a client sends a valid token whose `roles` claim contains `featurix-admin` and has no `groups` claim to `POST /api/v1/roles`
- **THEN** the response is 403

### Requirement: Authentication failures are logged without the token
The system SHALL log each 401 and 403 with the failure reason, such as `expired`, `audience mismatch`, `tenant mismatch`, `issuer mismatch`, `invalid signature`, `missing token`, or `missing role featurix-admin`. The system SHALL NOT write the token, in whole or in part, to any log.

#### Scenario: Expiry failure is logged with its reason
- **WHEN** a client sends a token expired by 120 seconds
- **THEN** a log entry at warning level or higher contains the reason `expired`

#### Scenario: Token never appears in logs
- **WHEN** a client sends `Authorization: Bearer abc.def.ghi` and the request fails with 401
- **THEN** no log entry contains `abc.def.ghi`

#### Scenario: Forbidden role write is logged with its reason
- **WHEN** a client with a valid token without `featurix-admin` sends `POST /api/v1/roles`
- **THEN** a log entry contains the reason `missing role featurix-admin` and no token text
