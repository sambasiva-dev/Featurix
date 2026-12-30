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

### Requirement: Administration writes require an administrator
POST, PUT, and DELETE under `/api/v1/roles/**` (including grants) and `/api/v1/users/**` (including assignments) SHALL require an administrator: a token carrying the bootstrap role value in the configured roles claim (default `roles`), or one matching a registered user assigned the stored role `Admin`, which is organization-wide whatever its environment. GET on roles and responsibilities SHALL need only a valid token. Any other valid token SHALL get 403 on a write.

#### Scenario: Admin creates a role
- **WHEN** a client with a valid token whose `roles` claim contains `featurix-admin` (the default bootstrap role value) sends `POST /api/v1/roles` with a valid body
- **THEN** the response is 201

#### Scenario: Stored administrator creates a role
- **WHEN** a client whose valid token matches a user assigned `Admin` on `Dev` sends `POST /api/v1/roles` with a valid body
- **THEN** the response is 201

#### Scenario: Non-admin role write is forbidden
- **WHEN** a client with a valid token whose `roles` claim is `["reader"]` and that matches no user sends `POST /api/v1/roles` with a valid body
- **THEN** the response is 403 and no role is stored

#### Scenario: Registered user without Admin cannot write roles
- **WHEN** a client whose valid token matches a user assigned only `Developer` on `Dev` sends `POST /api/v1/roles` with a valid body
- **THEN** the response is 403 and no role is stored

#### Scenario: Non-admin grant change is forbidden
- **WHEN** a client with a valid token that is not an administrator sends `PUT` or `DELETE` on `/api/v1/roles/{roleId}/grants/{responsibility}/environments/{environmentId}`
- **THEN** the response is 403 and the grants are unchanged

#### Scenario: Non-admin role update and delete are forbidden
- **WHEN** a client with a valid token that is not an administrator sends `PUT` and `DELETE` on `/api/v1/roles/{roleId}`
- **THEN** both responses are 403 and the role is unchanged

#### Scenario: Non-admin reads roles and responsibilities
- **WHEN** a client with a valid token that is not an administrator sends `GET /api/v1/roles` and `GET /api/v1/responsibilities`
- **THEN** both responses are 200

#### Scenario: Token role named Admin is not enough
- **WHEN** a client with a valid token whose `roles` claim is `["Admin"]` and that matches no user sends `POST /api/v1/roles` with a valid body
- **THEN** the response is 403

#### Scenario: Role name must match exactly
- **WHEN** a client with a valid token whose `roles` claim is `["ROLE_featurix-admin"]` or `["Featurix-Admin"]` and that matches no user sends `POST /api/v1/roles`
- **THEN** the response is 403

### Requirement: Client-credentials tokens are treated like user tokens
A token obtained through the client-credentials flow SHALL be validated by the same rules as a token issued to a UI user. Such a token SHALL be allowed every read that any valid token may make, whether or not it matches a user. Such a token carrying the bootstrap role value in the roles claim SHALL be treated as the bootstrap administrator. Such a token SHALL be able to write only when its identity claim matches a registered user whose assignments allow it.

#### Scenario: Client-credentials token with app role writes roles
- **WHEN** a client sends a valid client-credentials token whose `roles` claim contains `featurix-admin` (the bootstrap role value) to `POST /api/v1/roles` with a valid body
- **THEN** the response is 201

#### Scenario: Client-credentials token without app role is limited
- **WHEN** a client sends a valid client-credentials token with no `roles` claim that matches no user to `GET /api/v1/features`, to `GET /api/v1/roles`, and to `POST /api/v1/roles`
- **THEN** the responses are 200, 200, and 403

#### Scenario: Client-credentials token without a user cannot read users
- **WHEN** a client sends a valid client-credentials token that matches no user to `GET /api/v1/users`
- **THEN** the response is 403 `application/problem+json`

#### Scenario: Client-credentials token matched to a user writes within its assignments
- **WHEN** the identity claim is `oid`, a user with identity `svc-1` is assigned `Developer` on `Dev`, and a client sends a valid client-credentials token whose `oid` is `svc-1` to `POST /api/v1/features` with a valid body for environment `Dev`
- **THEN** the response is 201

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
A valid token that is not allowed to make a write SHALL get 403 with `Content-Type: application/problem+json`, `status` `403`, `title`, `detail`, and `instance` equal to the request path, with no stack trace or exception class name.

#### Scenario: 403 response shape
- **WHEN** a client with a valid token that is not an administrator sends `DELETE /api/v1/roles/{roleId}`
- **THEN** the response is 403 with `Content-Type: application/problem+json`, `status` `403`, `instance` equal to `/api/v1/roles/{roleId}`, and no `stackTrace` or `trace` property

#### Scenario: 403 carries no bearer challenge
- **WHEN** a client with a valid token that is not an administrator sends `POST /api/v1/roles`
- **THEN** the response is 403 and has no `WWW-Authenticate` header

#### Scenario: 403 on a feature flag write has the same shape
- **WHEN** a client whose valid token matches a user with no assignments sends `POST /api/v1/features` with a valid body
- **THEN** the response is 403 with `Content-Type: application/problem+json`, `status` `403`, `instance` `/api/v1/features`, and no `stackTrace` or `trace` property

### Requirement: Checks run in a fixed order
The system SHALL check the token (401) first, then the write rule (403), and only then validate the request or look up the resource. An unauthenticated or forbidden request SHALL NOT reveal whether a resource exists or whether its body is valid. This holds for workspace writes and for every team route.

#### Scenario: Missing token beats validation and not-found
- **WHEN** a client without a token sends `POST /api/v1/roles` with an invalid body, `GET /api/v1/environments/{unknownId}` for an unknown UUID, and `POST /api/v1/workspaces` with an invalid body
- **THEN** all responses are 401, not 400 or 404

#### Scenario: Missing admin role beats validation and not-found
- **WHEN** a client with a valid token that is not an administrator sends `POST /api/v1/roles` with an invalid body, and `DELETE /api/v1/roles/{unknownId}` for an unknown UUID
- **THEN** both responses are 403, not 400 or 404

#### Scenario: Forbidden feature flag write beats validation
- **WHEN** a client whose valid token matches no user sends `POST /api/v1/features` with an invalid body
- **THEN** the response is 403, not 400

#### Scenario: Forbidden environment or workflow write beats validation and not-found
- **WHEN** a client whose valid token matches no user sends `POST /api/v1/environments` with an invalid body, `DELETE /api/v1/environments/{unknownId}`, and `PUT /api/v1/workflows/{unknownId}`
- **THEN** every response is 403, not 400 or 404

#### Scenario: Forbidden workspace write beats validation, not-found, and preconditions
- **WHEN** a client whose valid token matches only a user assigned `Developer` on `Dev` sends `POST /api/v1/workspaces` with an invalid body, `PUT /api/v1/workspaces/{unknownId}` with a valid body, `DELETE /api/v1/workspaces/{unknownId}`, and `DELETE` on `Global` with `If-Match: abc`
- **THEN** every response is 403, not 400, 404, 409, or 412

#### Scenario: Forbidden team write beats not-found and validation
- **WHEN** a client whose valid token matches only a user assigned `Developer` on `Dev` sends a team assignment `PUT` for a workspace of no identifier, and one with `not-a-uuid` as the user
- **THEN** both responses are 403, not 404 or 400

#### Scenario: Forbidden user read beats not-found
- **WHEN** a client whose valid token matches a user assigned only `Tester` on `Test` sends `GET /api/v1/users/{unknownId}`
- **THEN** the response is 403, not 404, whereas an administrator gets 404

#### Scenario: Admin reaches validation and not-found
- **WHEN** a client with a valid token carrying the bootstrap role value sends `POST /api/v1/roles` with an invalid body, and `DELETE /api/v1/roles/{unknownId}` for an unknown UUID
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
The names of the tenant claim (default `tid`), the audience claim (default `aud`), the roles claim (default `roles`), and the identity claim SHALL be set through configuration, not code, and a configured name replaces the default. The bootstrap role value (default `featurix-admin`) SHALL be set through configuration, not code.

#### Scenario: Custom roles claim name is honored
- **WHEN** the roles claim name is configured as `groups` and a client sends a valid token whose `groups` claim contains `featurix-admin` to `POST /api/v1/roles` with a valid body
- **THEN** the response is 201

#### Scenario: Default roles claim is ignored when another is configured
- **WHEN** the roles claim name is configured as `groups` and a client sends a valid token whose `roles` claim contains `featurix-admin`, has no `groups` claim, and matches no user, to `POST /api/v1/roles`
- **THEN** the response is 403

#### Scenario: Custom bootstrap role value is honored
- **WHEN** the bootstrap role value is configured as `platform-owner` and a client sends a valid token whose `roles` claim contains `platform-owner` to `POST /api/v1/roles` with a valid body
- **THEN** the response is 201

#### Scenario: Default bootstrap role value is ignored when another is configured
- **WHEN** the bootstrap role value is configured as `platform-owner` and a client sends a valid token whose `roles` claim contains `featurix-admin` and that matches no user to `POST /api/v1/roles`
- **THEN** the response is 403

#### Scenario: Custom identity claim name is honored
- **WHEN** the identity claim is configured as `preferred_username`, a user with identity `dev@example.com` is assigned `Developer` on `Dev`, and a client sends a valid token whose `preferred_username` is `dev@example.com` to `POST /api/v1/features` with a valid body for environment `Dev`
- **THEN** the response is 201

#### Scenario: A different identity claim name is honored
- **WHEN** the identity claim is configured as `sub`, a user with identity `u-500` is assigned `Developer` on `Dev`, and a client sends a valid token whose `sub` is `u-500` to `POST /api/v1/features` with a valid body for environment `Dev`
- **THEN** the response is 201

### Requirement: Authentication failures are logged without the token
The system SHALL log each 401 and 403 with the failure reason, such as `expired`, `audience mismatch`, `tenant mismatch`, `issuer mismatch`, `invalid signature`, `missing token`, `not an administrator`, `user not registered`, or `missing grant`. The system SHALL NOT write the token, in whole or in part, to any log.

#### Scenario: Expiry failure is logged with its reason
- **WHEN** a client sends a token expired by 120 seconds
- **THEN** a log entry at warning level or higher contains the reason `expired`

#### Scenario: Token never appears in logs
- **WHEN** a client sends `Authorization: Bearer abc.def.ghi` and the request fails with 401
- **THEN** no log entry contains `abc.def.ghi`

#### Scenario: Forbidden role write is logged with its reason
- **WHEN** a client with a valid token that is not an administrator sends `POST /api/v1/roles`
- **THEN** a log entry contains the reason `not an administrator` and no token text

#### Scenario: Forbidden feature flag write is logged with its reason
- **WHEN** a client whose valid token matches no user sends `POST /api/v1/features`
- **THEN** a log entry contains the reason `user not registered` and no token text

#### Scenario: Missing grant is logged with its reason
- **WHEN** a client whose valid token matches a user assigned only `Tester` on `Test` sends `POST /api/v1/features` with a valid body
- **THEN** a log entry contains the reason `missing grant` and no token text

### Requirement: Feature flag writes need a stored grant
A feature flag write SHALL be allowed to an administrator, or to a registered user who holds the responsibility on the flag's environment: `Manage-Flag` to create, `Edit-Flag` to update (`Manage-Flag` implies it). The responsibility SHALL be held either directly, through an assignment of a role that holds it on that environment, or through the team of the workspace that owns the flag (the `workspaceId` of the request on create, the flag's stored owning workspace on update), through an assignment in that team on that environment; the two sources are combined as a union. On create the environment is the request's `environmentId`; on update it is the flag's stored environment. A grant held through the team of a workspace that does not own the flag, including a workspace the flag is only shared with, SHALL NOT count. An update that changes the flag's `workspaceId` SHALL also need the same write right in the target workspace, as defined by "Moving a feature flag to another workspace needs a write right there" in `feature-flags`. Any other caller SHALL get 403, before validation or lookup, even when the flag, workspace, or environment does not exist. A caller who holds the responsibility directly SHALL NOT be refused for the `workspaceId` of the request: its faults are reported as 400 as before.

#### Scenario: Edit-Flag allows update on its environment
- **WHEN** a client whose valid token matches a user assigned `Tester` on `Test` sends a valid `PUT /api/v1/features/{featureId}` for a feature flag in `Test`
- **THEN** the response is 200

#### Scenario: Edit-Flag does not allow create
- **WHEN** a client whose valid token matches a user assigned `Tester` on `Test` sends `POST /api/v1/features` with a valid body for environment `Test`
- **THEN** the response is 403 and no feature flag is stored

#### Scenario: Manage-Flag allows create and update on its environment
- **WHEN** a client whose valid token matches a user assigned `Developer` on `Dev` sends `POST /api/v1/features` with a valid body for environment `Dev` and then a valid `PUT` on the created feature flag
- **THEN** the responses are 201 and 200

#### Scenario: A grant on another environment does not count for update
- **WHEN** a client whose valid token matches a user assigned `Developer` on `Dev` sends a valid `PUT /api/v1/features/{featureId}` for a feature flag in `Test`
- **THEN** the response is 403 and the feature flag is unchanged

#### Scenario: A grant on another environment does not count for create
- **WHEN** a client whose valid token matches a user assigned `Developer` on `Dev` sends `POST /api/v1/features` with a valid body for environment `Test`
- **THEN** the response is 403 and no feature flag is stored

#### Scenario: Views alone do not allow writes
- **WHEN** a client whose valid token matches a user assigned `Developer` on `Test` sends `POST /api/v1/features` with a valid body for environment `Test`
- **THEN** the response is 403 and no feature flag is stored

#### Scenario: A team grant allows create in its workspace
- **GIVEN** a valid token that matches a user with no direct assignment, assigned `Developer` on `Dev` through `Payments team`
- **WHEN** the client sends `POST /api/v1/features` with a valid body owned by `Payments team` for environment `Dev`
- **THEN** the response is 201

#### Scenario: A team grant allows update of its workspace's flag
- **GIVEN** a valid token that matches a user assigned `Tester` on `Test` through `Payments team` only, and a flag owned by `Payments team` in `Test`
- **WHEN** the client sends a valid `PUT` for that flag
- **THEN** the response is 200

#### Scenario: A team grant does not reach another workspace
- **GIVEN** a valid token that matches a user assigned `Developer` on `Dev` through `Payments team` only
- **WHEN** the client sends `POST /api/v1/features` with a valid body owned by `Search team` for environment `Dev`
- **THEN** the response is 403 and no feature flag is stored

#### Scenario: A team grant on another environment does not count
- **GIVEN** a valid token that matches a user assigned `Developer` on `Dev` through `Payments team` only
- **WHEN** the client sends `POST /api/v1/features` with a valid body owned by `Payments team` for environment `Test`
- **THEN** the response is 403 and no feature flag is stored

#### Scenario: Moving a flag needs the right in the target workspace too
- **GIVEN** a valid token that matches a user assigned `Developer` on `Dev` through `Payments team` only, and a flag owned by `Payments team` in `Dev`
- **WHEN** the client sends a valid `PUT` for that flag with `workspaceId` the identifier of `Search team`
- **THEN** the response is 403 and the flag is unchanged

#### Scenario: A shared flag is decided by its owner's team only
- **GIVEN** a valid token that matches a user assigned `Developer` on `Dev` through `Search team` only, and a flag owned by `Payments team` in `Dev` and shared with `Search team`
- **WHEN** the client sends a valid `PUT` for that flag
- **THEN** the response is 403 and the flag is unchanged

#### Scenario: Team and direct grants combine
- **GIVEN** a valid token that matches a user assigned `Tester` on `Test` directly and `Developer` on `Dev` through `Payments team`
- **WHEN** the client updates a flag owned by `Search team` in `Test` and creates a flag owned by `Payments team` for `Dev`
- **THEN** the responses are 200 and 201

#### Scenario: Existence is not revealed to a non-administrator
- **WHEN** a client whose valid token matches a user assigned `Developer` on `Dev` through `Payments team` only sends `PUT /api/v1/features/{unknownId}` and `POST /api/v1/features` with a `workspaceId` of no workspace
- **THEN** both responses are 403, whereas an administrator gets 404 and 400 respectively

#### Scenario: A missing or malformed workspace is 403 without a direct grant
- **GIVEN** a valid token that matches a user assigned `Developer` on `Dev` through `Payments team` only
- **WHEN** the client sends `POST /api/v1/features` with a body that has no `workspaceId`, and another with `workspaceId` `not-a-uuid`
- **THEN** both responses are 403, whereas an administrator gets 400 with an `errors` entry for `workspaceId`

#### Scenario: A direct grant keeps today's validation answers
- **GIVEN** a valid token that matches a user assigned `Developer` on `Dev` directly
- **WHEN** the client sends `POST /api/v1/features` with environment `Dev` and a `workspaceId` of no workspace
- **THEN** the response is 400 with an `errors` entry whose `field` is `workspaceId` and `code` is `UNKNOWN_WORKSPACE`

#### Scenario: A missing or malformed environment is 403 for a non-administrator
- **WHEN** a client whose valid token matches a user assigned `Developer` on `Dev` sends `POST /api/v1/features` with a body that has no `environmentId`, and another with `environmentId` `not-a-uuid`
- **THEN** both responses are 403, whereas an administrator gets 400 with an `errors` entry for `environmentId`

#### Scenario: Registered user without assignments is view-only
- **WHEN** a client whose valid token matches a registered user with no assignments sends `GET /api/v1/features` and `POST /api/v1/features` with a valid body
- **THEN** the responses are 200 and 403

#### Scenario: Revoking an assignment stops writes
- **WHEN** a user assigned `Developer` on `Dev` has that assignment removed and the user's client then sends `POST /api/v1/features` with a valid body for environment `Dev`
- **THEN** the response is 403 and no feature flag is stored

### Requirement: Environment writes need an administrator
POST, PUT, and DELETE under `/api/v1/environments/**` SHALL be allowed only to an administrator as defined by "Administration writes require an administrator", else 403. GET SHALL need only a valid token.

#### Scenario: Administrator creates an environment
- **WHEN** a client whose valid token matches a user assigned `Admin` on `Dev` sends `POST /api/v1/environments` with a valid body
- **THEN** the response is 201

#### Scenario: Bootstrap token deletes an unused environment
- **WHEN** a client with a valid token carrying the bootstrap role value deletes an unused environment
- **THEN** the response is 204

#### Scenario: Manage-Flag does not allow environment writes
- **WHEN** a client whose valid token matches a user assigned `Developer` on `Dev` sends `PUT /api/v1/environments/{environmentId}` with a valid body
- **THEN** the response is 403 and the environment is unchanged

#### Scenario: Registered user without assignments cannot write environments
- **WHEN** a client whose valid token matches a user with no assignments sends `GET /api/v1/environments` and `POST /api/v1/environments` with a valid body
- **THEN** the responses are 200 and 403

### Requirement: Reading users needs an administrator or Manage-Workspace
`GET` under `/api/v1/users/**` (the list, one user, a user's assignments) SHALL be allowed only to an administrator, or to a registered user whose effective grants include `Manage-Workspace` on at least one environment, else 403. Role names SHALL NOT decide this: holding the grant does.

#### Scenario: Bootstrap token lists users
- **WHEN** a client with a valid token carrying the bootstrap role value sends `GET /api/v1/users`
- **THEN** the response is 200

#### Scenario: Stored administrator reads one user
- **WHEN** a client whose valid token matches a user assigned `Admin` on `Dev` sends `GET /api/v1/users/{userId}`
- **THEN** the response is 200

#### Scenario: Manage-Workspace allows reading users
- **WHEN** a client whose valid token matches a user assigned `Manager` on `Dev` sends `GET /api/v1/users`, `GET /api/v1/users/{userId}`, and `GET /api/v1/users/{userId}/assignments`
- **THEN** every response is 200

#### Scenario: A renamed role holding Manage-Workspace still reads
- **WHEN** `Manager` is renamed `Workspace-Lead` and a client whose valid token matches a user assigned it on `Dev` sends `GET /api/v1/users`
- **THEN** the response is 200

#### Scenario: Other roles cannot read users
- **WHEN** a client whose valid token matches a user assigned only `Tester` on `Test` sends `GET /api/v1/users`
- **THEN** the response is 403 `application/problem+json`

#### Scenario: Unregistered and unassigned tokens cannot read users
- **WHEN** a client with a valid token that matches no user, and another matching a user with no assignments, send `GET /api/v1/users`
- **THEN** both responses are 403

#### Scenario: Reading users without a token is rejected
- **WHEN** a client sends `GET /api/v1/users` without an `Authorization` header
- **THEN** the response is 401 `application/problem+json`

### Requirement: Workflow writes need an administrator
POST, PUT, and DELETE under `/api/v1/workflows/**` SHALL be allowed only to an administrator as defined by "Administration writes require an administrator", else 403. GET SHALL need only a valid token. No other grant, including `Approve-Propagation`, SHALL play a part.

#### Scenario: Administrator writes a workflow
- **WHEN** a client with a valid token carrying the bootstrap role value deletes an unused workflow
- **THEN** the response is 204

#### Scenario: Stored administrator creates a workflow
- **WHEN** a client whose valid token matches a user assigned `Admin` on `Dev` sends `POST /api/v1/workflows` with a valid body
- **THEN** the response is 201

#### Scenario: Approve-Propagation plays no part in workflow writes
- **WHEN** a client whose valid token matches a user assigned `Tester` on `Test`, and another assigned `Team-Lead` on `Stage`, each send `POST /api/v1/workflows` with a valid body
- **THEN** both responses are 403 and no workflow is stored

#### Scenario: A role without administrator rights cannot write workflows
- **WHEN** a client whose valid token matches a user assigned `Developer` on `Dev` sends `POST /api/v1/workflows` with a valid body
- **THEN** the response is 403 and no workflow is stored

#### Scenario: Unregistered token cannot write workflows
- **WHEN** a client with a valid token that matches no user sends `GET /api/v1/workflows` and `DELETE /api/v1/workflows/{workflowId}`
- **THEN** the responses are 200 and 403 and the workflow still exists

### Requirement: The bootstrap token acts as Admin always
A valid token carrying the bootstrap role value in the configured roles claim SHALL be allowed every write the API serves, on every request, whether or not a stored administrator exists or the token matches a user. Stored assignments SHALL NOT reduce what it may do.

#### Scenario: Bootstrap token writes a feature flag before any user exists
- **WHEN** no user is registered and a client with a valid token whose `roles` claim contains `featurix-admin` sends `POST /api/v1/features` with a valid body
- **THEN** the response is 201

#### Scenario: Bootstrap token is not limited by a matching user's assignments
- **WHEN** a client with a valid token whose `roles` claim contains `featurix-admin` and whose identity claim matches a user with no assignments sends `POST /api/v1/features` with a valid body
- **THEN** the response is 201

#### Scenario: Bootstrap token still works after a stored administrator exists
- **WHEN** a user assigned `Admin` on `Dev` exists and a client with a valid token carrying `featurix-admin` sends `DELETE /api/v1/users/{userId}`
- **THEN** the response is 204

### Requirement: Unregistered and unassigned callers are view-only
A valid token that is not the bootstrap token and matches no registered user, and a valid token that matches a registered user with no assignments (direct or through a team), SHALL be allowed every read except of `/api/v1/users/**` and of a team, and SHALL get 403 on every write this capability guards, including workspace writes, and on every user and team read. A caller SHALL NOT be refused another read for lacking a `View-*` grant.

#### Scenario: Unregistered token reads and cannot write
- **WHEN** a client with a valid token that matches no user sends `GET /api/v1/workspaces`, `POST /api/v1/users` with a valid body, and `POST /api/v1/workspaces` with a valid body
- **THEN** the responses are 200, 403, and 403

#### Scenario: A user whose role lacks View grants still reads
- **WHEN** a user assigned a role from which all four `View-*` grants on `Dev` were removed sends `GET /api/v1/features`
- **THEN** the response is 200

### Requirement: The identity claim must be configured
The name of the claim that identifies a user SHALL be set through application configuration, not code. There SHALL be no default: different identity providers use different claims, and the system SHALL refuse to start if it is not set.

#### Scenario: Missing identity claim setting stops startup
- **WHEN** the API is started with no identity claim configured
- **THEN** startup fails, the failure names the identity claim setting, and no request is served

#### Scenario: No default identity claim is assumed
- **WHEN** the API is started with every other required setting and no identity claim, and the identity provider's tokens carry both `sub` and `oid`
- **THEN** startup fails and no claim is used as a fallback

#### Scenario: Configured identity claim starts the API
- **WHEN** the API is started with the identity claim configured as `oid` and every other required setting
- **THEN** `GET /actuator/health` responds 200 with body `status` equal to `UP`

### Requirement: Assignment changes apply to the next request
A change to a user's assignments, to the grants of a role, or to the user registry SHALL decide the very next write the affected caller makes. The system SHALL NOT keep deciding access from a token's earlier state after the change has returned.

#### Scenario: A new assignment allows the next write
- **WHEN** an administrator assigns `Developer` on `Dev` to a user and that user's client sends `POST /api/v1/features` with a valid body for environment `Dev` immediately after the assignment response
- **THEN** the response is 201

#### Scenario: A deleted user is refused on the next write
- **WHEN** an administrator deletes a user assigned `Developer` on `Dev` and that user's client then sends `POST /api/v1/features` with a valid body for environment `Dev`
- **THEN** the response is 403

### Requirement: Workspace writes need an administrator or Manage-Workspace
POST and DELETE on `/api/v1/workspaces` and `/api/v1/workspaces/{workspaceId}` SHALL be allowed only to an administrator as defined by "Administration writes require an administrator", or to a registered user who holds `Manage-Workspace` directly on at least one environment, through an assignment of a role whose grants include it on that environment. PUT on `/api/v1/workspaces/{workspaceId}` SHALL be allowed to the same callers and also to a registered user who holds `Manage-Workspace` through an assignment in the team of that workspace. A workspace is not tied to an environment, so the environment of the assignment SHALL NOT narrow which workspace may be written. Role names SHALL NOT decide this: holding the grant does. Any other valid token SHALL get 403, before validation or lookup. GET SHALL need only a valid token.

#### Scenario: Administrator writes a workspace
- **GIVEN** a valid token that matches a user assigned `Admin` on `Dev`
- **WHEN** the client sends `POST /api/v1/workspaces` with a valid body
- **THEN** the response is 201

#### Scenario: Manage-Workspace on one environment allows every workspace
- **GIVEN** a valid token that matches a user assigned `Manager` on `Test`, and two workspaces exist
- **WHEN** the client sends a valid `PUT` on each workspace
- **THEN** both responses are 200

#### Scenario: A renamed role holding Manage-Workspace still writes
- **GIVEN** `Manager` has been renamed `Workspace-Lead` and a valid token matches a user assigned it on `Dev`
- **WHEN** the client sends `POST /api/v1/workspaces` with a valid body
- **THEN** the response is 201

#### Scenario: Team Manage-Workspace allows editing its own workspace only
- **GIVEN** a valid token that matches a user assigned `Manager` on `Dev` through `Payments team` and holding no direct assignment
- **WHEN** the client sends a valid `PUT` on `Payments team`, a valid `PUT` on `Search team`, `DELETE` on `Payments team`, and `POST /api/v1/workspaces`
- **THEN** the responses are 200, 403, 403, and 403

#### Scenario: Manage-Flag does not allow workspace writes
- **GIVEN** a valid token that matches a user assigned `Developer` on `Dev`, who holds `Manage-Flag` but not `Manage-Workspace`
- **WHEN** the client sends `POST /api/v1/workspaces` with a valid body
- **THEN** the response is 403 and no workspace is created

#### Scenario: A registered user without assignments is view-only on workspaces
- **GIVEN** a valid token that matches a registered user with no assignments
- **WHEN** the client sends `GET /api/v1/workspaces` and `POST /api/v1/workspaces` with a valid body
- **THEN** the responses are 200 and 403

#### Scenario: A client-credentials token cannot write a workspace
- **GIVEN** a valid client-credentials token that has no `roles` claim and matches no user
- **WHEN** the client sends `POST /api/v1/workspaces` with a valid body
- **THEN** the response is 403

### Requirement: Any valid token may read; every write needs a stored grant
A valid token, with or without any role, SHALL be allowed every GET under `/api/v1/**` except `/api/v1/users/**` and `/api/v1/workspaces/{workspaceId}/team`, including the feature flags of any workspace, whether issued to a user or through the client-credentials flow. Reading users needs what "Reading users needs an administrator or Manage-Workspace" states, and reading a team needs what "Team access rules" in `workspace-teams` states. Writes to workspaces, feature flags, environments, workflows, users, assignments, roles, role grants, and teams SHALL need what the requirements that govern those writes state, else 403.

#### Scenario: Token without roles reads and writes other resources
- **WHEN** a client with a valid token that has no `roles` claim and matches no user sends `POST /api/v1/environments` with a valid body and then `GET /api/v1/features`
- **THEN** the responses are 403 and 200, and no environment is created

#### Scenario: Token without roles deletes an unused environment
- **WHEN** a client with a valid token that has no `roles` claim and matches no user deletes an unused environment
- **THEN** the response is 403 and the environment still exists

#### Scenario: Workspace writes need a stored grant
- **WHEN** a client with a valid token that has no `roles` claim and matches no user sends `POST /api/v1/workspaces` with a valid body
- **THEN** the response is 403 and no workspace is created

#### Scenario: Token without roles reads everything
- **WHEN** a client with a valid token that has no `roles` claim and matches no user sends `GET /api/v1/features`, `GET /api/v1/roles`, `GET /api/v1/workflows`, `GET /api/v1/workspaces`, and `GET /api/v1/environments`
- **THEN** every response is 200, whereas `GET /api/v1/users` and `GET /api/v1/workspaces/{workspaceId}/team` are 403

#### Scenario: Any valid token reads the feature flags of any workspace
- **WHEN** a client with a valid token that matches no user sends `GET /api/v1/features/{featureId}` for a feature flag owned by a workspace other than `Global`
- **THEN** the response is 200 with that feature flag

#### Scenario: Unregistered token cannot write a feature flag
- **WHEN** a client with a valid token that matches no user sends `POST /api/v1/features` with a valid body
- **THEN** the response is 403 and no feature flag is stored

#### Scenario: Stored roles do not affect access
- **WHEN** the caller's token does not carry the bootstrap role value and matches no user, even though a stored role named `Admin` exists, and the caller sends `POST /api/v1/roles`
- **THEN** the response is 403
