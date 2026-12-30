# Spec Delta

## ADDED Requirements

### Requirement: Moving a feature flag to another workspace needs a write right there
A feature flag update that changes `workspaceId` SHALL be allowed only to a caller who may update the flag where it is, as defined by "Feature flag writes need a stored grant" in `api-authentication`, and who also holds `Edit-Flag` or `Manage-Flag` on the flag's environment in the target workspace: directly, through an assignment of a role that holds it on that environment (which counts in every workspace), or through the team of the target workspace. An administrator and the bootstrap token SHALL always be allowed. Any other caller SHALL get 403 `application/problem+json`, decided before validation, the check of `If-Match`, and every lookup, even when the target workspace does not exist, and nothing SHALL change. For a caller who holds the right directly, the target workspace adds no refusal, and faults in `workspaceId` are reported as 400 as before. An update that keeps the same `workspaceId` SHALL NOT be affected by this requirement. For a caller who holds the right only through teams, an update whose body has no readable `workspaceId` (missing, null, not a UUID, or a body that cannot be decoded) SHALL get 403.

#### Scenario: A team member cannot move a flag to a workspace where they hold nothing
- **GIVEN** a valid token that matches a user assigned `Developer` on `Dev` through `Payments team` only, and a flag owned by `Payments team` in `Dev` with `ETag` `"1"`
- **WHEN** the client sends a valid `PUT` for that flag with `workspaceId` the identifier of `Search team`
- **THEN** the response is 403 `application/problem+json` and the flag keeps its owner, fields, and `ETag` `"1"`

#### Scenario: A move within the caller's rights succeeds
- **GIVEN** a valid token that matches a user assigned `Developer` on `Dev` through `Payments team` and through `Search team`, and a flag owned by `Payments team` in `Dev`
- **WHEN** the client sends a valid `PUT` for that flag with `workspaceId` the identifier of `Search team`
- **THEN** the response is 200 and `workspaceId` is the identifier of `Search team`

#### Scenario: Edit-Flag in both workspaces is enough to move
- **GIVEN** a valid token that matches a user assigned `Tester` on `Test` through `Payments team` and through `Search team`, and a flag owned by `Payments team` in `Test`
- **WHEN** the client sends a valid `PUT` for that flag with `workspaceId` the identifier of `Search team`
- **THEN** the response is 200

#### Scenario: A right only in the target workspace does not allow the move
- **GIVEN** a valid token that matches a user assigned `Developer` on `Dev` through `Search team` only, and a flag owned by `Payments team` in `Dev`
- **WHEN** the client sends a valid `PUT` for that flag with `workspaceId` the identifier of `Search team`
- **THEN** the response is 403 and the flag still belongs to `Payments team`

#### Scenario: A direct grant on the environment allows a move to any workspace
- **GIVEN** a valid token that matches a user assigned `Developer` on `Dev` directly, and a flag owned by `Payments team` in `Dev`
- **WHEN** the client sends a valid `PUT` for that flag with `workspaceId` the identifier of `Search team`
- **THEN** the response is 200

#### Scenario: A direct grant is not refused for an unknown target workspace
- **GIVEN** a valid token that matches a user assigned `Developer` on `Dev` directly, and a flag owned by `Payments team` in `Dev`
- **WHEN** the client sends a valid `PUT` for that flag with `workspaceId` a well-formed UUID of no workspace
- **THEN** the response is 400 with an `errors` entry whose `field` is `workspaceId` and `code` is `UNKNOWN_WORKSPACE`

#### Scenario: The refusal comes before validation and lookup
- **GIVEN** a valid token that matches a user assigned `Developer` on `Dev` through `Payments team` only, and a flag owned by `Payments team` in `Dev`
- **WHEN** the client sends a `PUT` for that flag with a 2-character `name` and `workspaceId` the identifier of `Search team`, and another valid `PUT` with `workspaceId` a well-formed UUID of no workspace
- **THEN** both responses are 403, not 400, whereas an administrator gets 400 for each

#### Scenario: A team-only caller without a readable workspace is refused
- **GIVEN** a valid token that matches a user assigned `Developer` on `Dev` through `Payments team` only, and a flag owned by `Payments team` in `Dev`
- **WHEN** the client sends an otherwise valid `PUT` for that flag with no `workspaceId`, and another with `workspaceId` `not-a-uuid`
- **THEN** both responses are 403, whereas an administrator gets 400 with an `errors` entry for `workspaceId`

#### Scenario: Updating without moving is not affected
- **GIVEN** a valid token that matches a user assigned `Developer` on `Dev` through `Payments team` only, and a flag owned by `Payments team` in `Dev`
- **WHEN** the client sends a valid `PUT` for that flag with the same `workspaceId`
- **THEN** the response is 200

#### Scenario: An administrator moves a flag
- **GIVEN** a valid token carrying the bootstrap role value
- **WHEN** the client sends a valid `PUT` for a flag owned by `Payments team` with `workspaceId` the identifier of `Search team`
- **THEN** the response is 200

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
