# Spec Delta

## RENAMED Requirements

- FROM: `### Requirement: Feature Flag API requires a valid token`
- TO: `### Requirement: Feature Flag API requires a valid token and writes need a stored grant`

- FROM: `### Requirement: Feature flag name is unique within its owning workspace`
- TO: `### Requirement: Feature flag name is unique within its owning workspace and environment`

## MODIFIED Requirements

### Requirement: Create a feature flag
The system SHALL create a feature flag on `POST /api/v1/features` from a JSON body with `name`, `description`, `workspaceId`, `environmentId`, `type`, and `value`, and with optional `sharedWorkspaces` and `status`. On success the response SHALL be 201 with a `Location` header ending `/api/v1/features/{id}`, an `ETag` header `"1"`, and a body as defined in "Feature flag response body".

#### Scenario: Create a feature flag
- **WHEN** the workspace `Payments team` exists and a client sends `POST /api/v1/features` with name `payments-api`, description `Payments API toggle`, `workspaceId` the identifier of `Payments team`, `environmentId` the identifier of `Dev`, type `BOOLEAN`, and value `{"enabled": true}`
- **THEN** the response is 201 with `ETag` `"1"`, a `Location` ending `/api/v1/features/{id}`, `name` `PAYMENTS-API`, `environment` holding the identifier and name `Dev`, `sharedWorkspaces` `[]`, `status` `false`, and equal `createdAt` and `updatedAt`

#### Scenario: A create without a workspace is rejected
- **WHEN** a client sends `POST /api/v1/features` with an otherwise valid body that has no `workspaceId`
- **THEN** the response is 400 with an `errors` entry for `workspaceId` and no feature flag is stored

### Requirement: Feature flag response body
Every feature flag returned by the API SHALL contain exactly `id` (UUID), `name`, `description`, `workspaceId`, `environment`, `sharedWorkspaces` (an array of workspace identifiers, empty when none is shared), `type`, `value`, `status`, `createdAt`, and `updatedAt` (ISO-8601 UTC). `environment` SHALL be an object of exactly `id` and `name` (the environment's current name). The version SHALL NOT appear in the body.

#### Scenario: Body properties
- **WHEN** a client creates a feature flag without sharing it and retrieves it
- **THEN** both bodies contain exactly the properties `id`, `name`, `description`, `workspaceId`, `environment`, `sharedWorkspaces`, `type`, `value`, `status`, `createdAt`, and `updatedAt`, `environment` contains exactly `id` and `name`, and `sharedWorkspaces` is `[]`

#### Scenario: A renamed environment shows its new name
- **WHEN** a feature flag is in `Dev` and `Dev` is renamed `Development`
- **THEN** retrieving the flag shows `environment.name` `Development` and the same `environment.id`

### Requirement: Feature flag name is unique within its owning workspace and environment
No two feature flags SHALL have the same owning workspace, the same environment, and the same stored uppercase name. The key is `(workspaceId, environmentId, name)`. The same name MAY exist in different workspaces, and in different environments of one workspace. Sharing SHALL NOT take part in the database key. A create or update that would break the key SHALL return 409 `application/problem+json` and change nothing. Shared-in clashes are checked by the service.

#### Scenario: The same name in the same workspace is rejected
- **WHEN** a feature flag `PAYMENTS-API` owned by `Payments team` in `Dev` exists and a client creates a feature flag named `payments-api` owned by `Payments team` in `Dev`
- **THEN** the response is 409 `application/problem+json` and only the original feature flag exists

#### Scenario: The same name in another workspace is accepted
- **WHEN** a feature flag `PAYMENTS-API` owned by `Payments team` in `Dev` exists and a client creates a feature flag named `payments-api` owned by `Search team` in `Dev`
- **THEN** the response is 201 and `name` is `PAYMENTS-API`

#### Scenario: A share that clashes with a name in the target workspace is rejected
- **WHEN** a feature flag `PAYMENTS-API` owned by `Payments team` in `Dev` exists, `Search team` owns a feature flag `PAYMENTS-API` in `Dev`, and a client updates the `Payments team` flag to share it with `Search team`
- **THEN** the response is 409 `application/problem+json`, and the `Payments team` flag keeps its `sharedWorkspaces` and `ETag`

#### Scenario: Concurrent creation of one name in one workspace
- **WHEN** two clients concurrently create feature flags named `canary-flag` and `CANARY-FLAG`, both owned by `Payments team` in `Dev`
- **THEN** exactly one response is 201, the other is 409, and one feature flag with that name exists in `Payments team` in `Dev`

#### Scenario: The same name in two environments of one workspace is accepted
- **WHEN** a feature flag `PAYMENTS-API` owned by `Payments team` in `Dev` exists and a client creates `payments-api` owned by `Payments team` in `Test`
- **THEN** the response is 201, `name` is `PAYMENTS-API`, `environment.name` is `Test`, and the `Dev` flag is unchanged

#### Scenario: The same name twice in one environment is rejected
- **WHEN** `Payments team` owns `PAYMENTS-API` in `Test` and a client creates `Payments-Api` owned by `Payments team` in `Test`
- **THEN** the response is 409 `application/problem+json` and only the original exists

#### Scenario: Concurrent creation of one name in one environment
- **WHEN** two clients concurrently create `canary-flag` owned by `Payments team` in `Test`
- **THEN** exactly one response is 201, the other is 409, and one such flag exists in `Test`

### Requirement: A workspace sees each feature flag name at most once
A workspace sees the feature flags it owns and those shared into it. Within one environment of that view each stored name SHALL appear at most once; the same name MAY appear in different environments. A create, an update changing `workspaceId` or `name`, and a share into a workspace SHALL return 409 `application/problem+json` and change nothing when they would break this. The flag itself is excluded from the comparison.

#### Scenario: A create is refused when the workspace owns the name
- **WHEN** `Payments team` owns `PAYMENTS-API` in `Dev`, and a client creates a feature flag named `payments-api` owned by `Payments team` in `Dev`
- **THEN** the response is 409 `application/problem+json`, and only the original `PAYMENTS-API` exists in `Payments team` in `Dev`

#### Scenario: A create is refused when the workspace is shared the name
- **WHEN** `Payments team` owns `PAYMENTS-API` in `Dev` and shares it with `Search team`, and a client creates a feature flag named `payments-api` owned by `Search team` in `Dev`
- **THEN** the response is 409 `application/problem+json`, and `Search team` still sees only the shared `PAYMENTS-API` in `Dev`

#### Scenario: An update that changes the owner is refused when the new owner is shared the name
- **WHEN** `Payments team` owns `CORE-SWITCH` in `Dev` and shares it with `Search team`, `Billing team` owns `CORE-SWITCH` in `Dev` with `ETag` `"1"`, and a client updates the `Billing team` flag with `workspaceId` of `Search team` and `environmentId` of `Dev`
- **THEN** the response is 409 `application/problem+json`, and the `Billing team` flag keeps its owner and `ETag` `"1"`

#### Scenario: An update that changes the name is refused when a kept share target holds the name
- **WHEN** `Payments team` owns `PAYMENTS-API` in `Dev` and shares it with `Billing team`, `Search team` owns `ORDERS` in `Dev` with `ETag` `"1"` and shares it with `Billing team`, and a client updates `ORDERS` with name `payments-api` and `sharedWorkspaces` holding `Billing team`
- **THEN** the response is 409 `application/problem+json`, and `ORDERS` keeps its name and `ETag` `"1"`

#### Scenario: A share is refused when the target owns the name
- **WHEN** `Payments team` owns `RATE-LIMIT` in `Dev`, `Billing team` owns its own `RATE-LIMIT` in `Dev`, and a client updates the `Billing team` flag to share it with `Payments team`
- **THEN** the response is 409 `application/problem+json`, and the `Billing team` flag keeps its `sharedWorkspaces` and `ETag`

#### Scenario: A share is refused when the target is already shared the name
- **WHEN** `Payments team` owns `RATE-LIMIT` in `Dev` and shares it with `Search team`, `Billing team` owns its own `RATE-LIMIT` in `Dev`, and a client updates the `Billing team` flag to share it with `Search team`
- **THEN** the response is 409 `application/problem+json`, and the `Billing team` flag keeps its `sharedWorkspaces` and `ETag`

#### Scenario: A re-share listed twice in one request is rejected with 400
- **WHEN** `Payments team` owns `RATE-LIMIT` and shares it with `Search team`, and a client updates `RATE-LIMIT` with `sharedWorkspaces` holding `Search team` twice
- **THEN** the response is 400 with an `errors` entry whose `field` is `sharedWorkspaces[1]` and whose `code` is `DUPLICATE`, and `RATE-LIMIT` keeps its `sharedWorkspaces` and `ETag`

#### Scenario: A kept share unchanged in an update is not a repeat
- **WHEN** `Payments team` owns `RATE-LIMIT` with `ETag` `"1"` and shares it with `Search team`, and a client updates `RATE-LIMIT` with the same name, owner, environment, and `sharedWorkspaces` holding `Search team` once
- **THEN** the response is 200 and `ETag` is `"2"`

#### Scenario: The same name in a different workspace is accepted
- **WHEN** `Payments team` owns `PAYMENTS-API` in `Dev` and shares it with `Search team`, and a client creates a feature flag named `payments-api` owned by `Billing team` in `Dev`
- **THEN** the response is 201 and `name` is `PAYMENTS-API`

#### Scenario: The same name in a different environment is accepted
- **WHEN** `Payments team` owns `PAYMENTS-API` in `Dev` and shares it with `Search team`, and a client creates a feature flag named `payments-api` owned by `Search team` in `Test`
- **THEN** the response is 201 and `Search team` sees both flags

#### Scenario: A share into a workspace holding the name in another environment is accepted
- **WHEN** `Search team` owns `RATE-LIMIT` in `Test`, `Payments team` owns its own `RATE-LIMIT` in `Dev`, and a client updates the `Payments team` flag to share it with `Search team`
- **THEN** the response is 200 and `sharedWorkspaces` holds `Search team`

### Requirement: Feature flag error precedence
When a create or update has several faults, only the first SHALL be reported, in this order: invalid body (400; field rules, unknown properties, missing or malformed `workspaceId`, value shape, status, more than 50 shared identifiers); malformed `If-Match` (412, update only); unknown feature flag (404, update only); stale `If-Match` (412, update only); unknown owning or shared workspace (400); sharing rules (400); name clash in the same workspace and environment, owned or shared in (409).

#### Scenario: An invalid body is reported before an unknown workspace
- **WHEN** a create has a 2-character `name` and a `workspaceId` of no workspace
- **THEN** the response is 400 with an `errors` entry for `name`

#### Scenario: An unknown owner is reported before a sharing rule
- **WHEN** a create has a `workspaceId` of no workspace and `sharedWorkspaces` holding the identifier of Global
- **THEN** the response is 400 with an `errors` entry for `workspaceId`

#### Scenario: A sharing rule is reported before a name clash
- **WHEN** a create names the owning workspace in `sharedWorkspaces`, and the owning workspace already owns a feature flag with the same name in the same environment
- **THEN** the response is 400 with an `errors` entry for `sharedWorkspaces[0]`

#### Scenario: A name clash is reported last
- **WHEN** a create has a valid body and the owning workspace already owns a feature flag with the same name in the same environment
- **THEN** the response is 409 `application/problem+json`

### Requirement: Feature Flag API requires a valid token and writes need a stored grant
The Feature Flag API SHALL require a valid JWT bearer token on every request, as defined by the `api-authentication` capability. Any valid token SHALL be allowed to read feature flags of any workspace. A create SHALL need `Manage-Flag` and an update `Edit-Flag` on the flag's environment, as defined by "Feature flag writes need a stored grant" in `api-authentication`; any other caller SHALL get 403 `application/problem+json` and nothing SHALL change.

#### Scenario: Read with a valid token succeeds
- **WHEN** a client lists feature flags with a valid token that has no roles
- **THEN** the response is 200

#### Scenario: Write with a valid token and no stored grant is forbidden
- **WHEN** a client creates a valid feature flag with a valid token that has no roles and matches no registered user
- **THEN** the response is 403 `application/problem+json` and no feature flag is created

#### Scenario: Write with a valid token succeeds
- **WHEN** a client creates a valid feature flag for environment `Dev` with a valid token that has no roles claim but matches a user assigned `Developer` on `Dev`, which holds `Manage-Flag` there
- **THEN** the response is 201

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

## ADDED Requirements

### Requirement: Feature flag environment rules
`environmentId` SHALL be required on create and update and SHALL be the identifier of an existing environment. A missing, null, or malformed value SHALL return 400 with an `errors` entry whose `field` is `environmentId`. A well-formed identifier of no environment SHALL return 400 with `field` `environmentId` and `code` `UNKNOWN_ENVIRONMENT`. The request SHALL NOT accept `environment` as a property. Nothing SHALL change on a violation.

#### Scenario: A create without an environment is rejected
- **WHEN** an administrator creates a feature flag with an otherwise valid body that has no `environmentId`, or with `null`
- **THEN** each response is 400 with an `errors` entry for `environmentId` and nothing is stored

#### Scenario: A malformed environment is rejected
- **WHEN** an administrator creates a feature flag with `environmentId` `not-a-uuid`
- **THEN** the response is 400 with an `errors` entry for `environmentId`

#### Scenario: An unknown environment is rejected
- **WHEN** an administrator creates a feature flag with `environmentId` a well-formed UUID of no environment
- **THEN** the response is 400 with an `errors` entry whose `field` is `environmentId` and `code` is `UNKNOWN_ENVIRONMENT`, and nothing is stored

#### Scenario: The environment object is not accepted as input
- **WHEN** an administrator creates an otherwise valid feature flag with an `environment` property
- **THEN** the response is 400 with an `errors` entry for `environment` and nothing is stored

#### Scenario: An update without an environment is rejected
- **WHEN** an administrator updates a feature flag with an otherwise valid body that has no `environmentId`
- **THEN** the response is 400 with an `errors` entry for `environmentId` and the flag keeps its fields and `ETag`

### Requirement: A feature flag stays in its environment
A feature flag's environment SHALL NOT change after create. An update whose `environmentId` differs from the flag's environment SHALL return 400 with an `errors` entry whose `field` is `environmentId` and `code` `ENVIRONMENT_IMMUTABLE`, changing nothing. This is reported after a stale `If-Match` and before the workspace checks.

#### Scenario: Changing the environment on update is rejected
- **WHEN** an administrator updates a feature flag in `Dev` with `ETag` `"1"` and `environmentId` of `Test`
- **THEN** the response is 400 with an `errors` entry whose `field` is `environmentId` and `code` is `ENVIRONMENT_IMMUTABLE`, and the flag stays in `Dev` with `ETag` `"1"`

#### Scenario: A different unknown environment on update is reported as immutable
- **WHEN** an administrator updates a feature flag in `Dev` with `environmentId` a well-formed UUID of no environment
- **THEN** the response is 400 with an `errors` entry whose `field` is `environmentId` and `code` is `ENVIRONMENT_IMMUTABLE`, not `UNKNOWN_ENVIRONMENT`

#### Scenario: Repeating the same environment on update is accepted
- **WHEN** an administrator updates a feature flag in `Dev` with `ETag` `"1"` and `environmentId` of `Dev`
- **THEN** the response is 200 with `environment` `Dev` and `ETag` `"2"`

### Requirement: Feature flag environment errors in the precedence order
An invalid body, including a missing or malformed `environmentId`, SHALL be reported first. An unknown `environmentId` SHALL be reported after an unknown owning workspace and before the sharing rules. A name clash is reported last, as defined in "Feature flag error precedence".

#### Scenario: A malformed environment is reported with the invalid body
- **WHEN** an administrator creates a feature flag with a 2-character `name` and `environmentId` of no environment
- **THEN** the response is 400 with an `errors` entry for `name`

#### Scenario: An unknown owner is reported before an unknown environment
- **WHEN** an administrator creates a feature flag with a `workspaceId` of no workspace and an `environmentId` of no environment
- **THEN** the response is 400 with an `errors` entry whose `code` is `UNKNOWN_WORKSPACE`

### Requirement: Feature flags that existed before environments are placed in Dev
A feature flag stored before this change SHALL be placed in the seeded `Dev` environment, with its other fields and `ETag` unchanged.

#### Scenario: An existing flag shows Dev after the upgrade
- **WHEN** a feature flag created before this change is retrieved after the upgrade
- **THEN** the response is 200 with `environment` holding the identifier and name of `Dev`, and its `ETag` and other fields are unchanged
