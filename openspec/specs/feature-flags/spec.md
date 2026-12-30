# feature-flags Specification

## Purpose

Defines the Feature Flag API capability: callers can create, list, retrieve, and update named feature flags, each owned by one workspace, optionally shared with other workspaces, and carrying a typed value that decides when the feature applies. Deleting a feature flag is not part of this capability yet.

## Requirements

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

### Requirement: Feature flag name rules
`name` SHALL be required, SHALL be 3 to 64 characters long, SHALL contain only the letters `A-Z` and `a-z`, the digits `0-9`, and `-`, and SHALL start and end with a letter or digit. Consecutive `-` SHALL be accepted. The name SHALL be stored and returned in uppercase. A violation on create or update SHALL return 400 with an `errors` entry whose `field` is `name`, changing nothing.

#### Scenario: Boundary lengths and repeated hyphens are accepted
- **WHEN** a client creates feature flags named `a-b`, a 64-character name made of letters and digits, and `Dev--api`
- **THEN** each response is 201, and the returned `name` is `A-B`, the 64-character name in uppercase, and `DEV--API`

#### Scenario: A name shorter than 3 characters is rejected
- **WHEN** a client creates a feature flag named `ab`
- **THEN** the response is 400 with an `errors` entry for `name` and no feature flag is stored

#### Scenario: A name longer than 64 characters is rejected
- **WHEN** a client creates a feature flag with a 65-character name
- **THEN** the response is 400 with an `errors` entry for `name`

#### Scenario: Disallowed characters are rejected
- **WHEN** a client creates feature flags named `payments_api`, `payments.api`, `payments api`, or `paymént-api`
- **THEN** each response is 400 with an `errors` entry for `name`

#### Scenario: A leading or trailing hyphen is rejected
- **WHEN** a client creates feature flags named `-payments` or `payments-`
- **THEN** each response is 400 with an `errors` entry for `name`

### Requirement: Feature flag description rules
`description` SHALL be required, SHALL NOT be empty or whitespace-only, SHALL be at most 255 characters, SHALL NOT contain the character U+0000, and SHALL be stored exactly as submitted. Length SHALL be counted in UTF-16 code units. A violation on create or update SHALL return 400 with an `errors` entry whose `field` is `description`, changing nothing.

#### Scenario: Maximum length is accepted
- **WHEN** a client creates a feature flag with a 255-character `description`
- **THEN** the response is 201 and returns that `description` exactly

#### Scenario: A missing or blank description is rejected
- **WHEN** a client creates a feature flag without `description`, with `""`, or with `"   "`
- **THEN** the response is 400 with an `errors` entry for `description`

#### Scenario: An over-long description is rejected
- **WHEN** a client creates a feature flag with a 256-character `description`
- **THEN** the response is 400 with an `errors` entry for `description`

#### Scenario: U+0000 in a description is rejected
- **WHEN** a client creates a feature flag whose `description` contains U+0000
- **THEN** the response is 400 with an `errors` entry for `description` and nothing is stored

### Requirement: Owning workspace rules
`workspaceId` SHALL be required and SHALL be the identifier of an existing workspace; it is the owner of the feature flag. A missing, null, or malformed (not a UUID) value SHALL return 400 with an `errors` entry whose `field` is `workspaceId`. A well-formed identifier that matches no workspace SHALL return 400 with an `errors` entry whose `field` is `workspaceId` and whose `code` is `UNKNOWN_WORKSPACE`. The request SHALL NOT accept `workspaceName` as a property. The Global workspace MAY own feature flags. Nothing SHALL change on a violation.

#### Scenario: An unknown owning workspace is rejected
- **WHEN** a client creates a feature flag with `workspaceId` a well-formed UUID of no workspace
- **THEN** the response is 400 with an `errors` entry whose `field` is `workspaceId` and `code` is `UNKNOWN_WORKSPACE`, and nothing is stored

#### Scenario: A malformed owning workspace is rejected
- **WHEN** a client creates a feature flag with `workspaceId` `not-a-uuid`
- **THEN** the response is 400 with an `errors` entry for `workspaceId`

#### Scenario: The workspace name is not accepted as the owner
- **WHEN** a client creates an otherwise valid feature flag with a `workspaceName` property holding `Payments team`
- **THEN** the response is 400 with an `errors` entry for `workspaceName` and nothing is stored

#### Scenario: Global owns a feature flag
- **WHEN** a client creates a feature flag named `core-toggle` with `workspaceId` the identifier of the Global workspace
- **THEN** the response is 201 and its `workspaceId` equals the identifier of Global

### Requirement: Sharing with other workspaces
`sharedWorkspaces` SHALL be optional. When it is absent, the feature flag is shared with no workspace and the response shows `[]`. When present, each entry SHALL be the identifier of an existing workspace, and the list SHALL be returned in the submitted order. The owning workspace SHALL NOT appear in the list, no workspace SHALL appear more than once, and the Global workspace SHALL NOT appear in the list: Global is never a sharing target. A violation on create or update SHALL return 400, changing nothing. A share that would give the target workspace a second feature flag with the same name SHALL return 409 as defined in "A workspace sees each feature flag name at most once". `sharedWorkspaces` SHALL hold at most 50 workspace identifiers; a longer list SHALL return 400 with an `errors` entry whose `field` is `sharedWorkspaces` and whose `code` is `INVALID_LENGTH`.

#### Scenario: A feature flag is shared with two workspaces
- **WHEN** a client creates a feature flag owned by `Payments team` with `sharedWorkspaces` holding the identifiers of `Search team` then `Billing team`
- **THEN** the response is 201 and `sharedWorkspaces` holds those two identifiers in that order

#### Scenario: Naming the owning workspace is rejected
- **WHEN** a client creates a feature flag owned by `Payments team` with `sharedWorkspaces` holding the identifier of `Payments team`
- **THEN** the response is 400 with an `errors` entry whose `field` is `sharedWorkspaces[0]` and whose `code` is `SHARED_WITH_OWNER`, and nothing is stored

#### Scenario: A repeated workspace is rejected
- **WHEN** a client creates a feature flag with `sharedWorkspaces` holding the identifier of `Search team` twice
- **THEN** the response is 400 with an `errors` entry whose `field` is `sharedWorkspaces[1]` and whose `code` is `DUPLICATE`

#### Scenario: Global cannot be a sharing target
- **WHEN** a client creates a feature flag with `sharedWorkspaces` holding the identifier of Global
- **THEN** the response is 400 with an `errors` entry whose `field` is `sharedWorkspaces[0]` and whose `code` is `GLOBAL_NOT_SHAREABLE`

#### Scenario: An unknown shared workspace is rejected
- **WHEN** a client creates a feature flag with `sharedWorkspaces` holding a valid identifier followed by a well-formed UUID of no workspace
- **THEN** the response is 400 with an `errors` entry whose `field` is `sharedWorkspaces[1]` and whose `code` is `UNKNOWN_WORKSPACE`

#### Scenario: A malformed shared workspace is rejected
- **WHEN** a client creates a feature flag with `sharedWorkspaces` holding `not-a-uuid`
- **THEN** the response is 400 with an `errors` entry whose `field` is `sharedWorkspaces[0]`

#### Scenario: More than 50 shared workspaces is rejected
- **WHEN** a client creates a feature flag with `sharedWorkspaces` holding 51 distinct existing workspace identifiers
- **THEN** the response is 400 with an `errors` entry whose `field` is `sharedWorkspaces` and whose `code` is `INVALID_LENGTH`, and nothing is stored

#### Scenario: Exactly 50 shared workspaces is accepted
- **WHEN** a client creates a feature flag with `sharedWorkspaces` holding 50 distinct existing workspace identifiers, none of them the owner or Global
- **THEN** the response is 201 and `sharedWorkspaces` holds those 50 identifiers in submitted order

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

### Requirement: Feature flag type and value shapes
`type` SHALL be required and SHALL be exactly one of `BOOLEAN`, `ROLE-BASED`, `USER-BASED`, `JWT-CLAIM`, `HTTP-HEADER`, `REQUEST-BODY`, or `SCHEDULED`. `value` SHALL be required and SHALL be a JSON object whose exact shape depends on `type`:
- `BOOLEAN`: exactly the property `enabled`, a JSON boolean.
- `ROLE-BASED`: exactly the property `roles`, an array of one or more non-blank strings.
- `USER-BASED`: exactly the property `users`, an array of one or more non-blank strings.
- `JWT-CLAIM`: exactly the property `claims`, an array of one or more objects, each with exactly the properties `name` and `value`, both non-blank strings.
- `HTTP-HEADER`: exactly the properties `name` and `value`, both non-blank strings.
- `REQUEST-BODY`: exactly the property `expression`, a non-blank string holding the JSON expression text. The only check on `expression` is that it is non-blank. Its syntax and grammar are NOT validated by this capability; the text is stored as given and is not parsed or evaluated.
- `SCHEDULED`: exactly the property `cron`, a cron expression that satisfies "Scheduled value is a Unix cron expression in UTC".

For `ROLE-BASED`, `USER-BASED`, and `JWT-CLAIM`, duplicate entries SHALL be removed, and the stored array SHALL hold each entry once in first-occurrence order. Any other property, missing property, or wrong JSON type SHALL return 400 with an `errors` entry whose `field` is `value`. An unknown `type` SHALL return 400 with an `errors` entry whose `field` is `type`. Nothing SHALL change on a violation.

#### Scenario: A valid BOOLEAN value is accepted
- **WHEN** a client creates a `BOOLEAN` feature flag with value `{"enabled": false}`
- **THEN** the response is 201 and `value` is `{"enabled": false}`

#### Scenario: A BOOLEAN value with a non-boolean is rejected
- **WHEN** a client creates a `BOOLEAN` feature flag with value `{"enabled": "yes"}`
- **THEN** the response is 400 with an `errors` entry for `value`

#### Scenario: A BOOLEAN value with an extra property is rejected
- **WHEN** a client creates a `BOOLEAN` feature flag with value `{"enabled": true, "percent": 10}`
- **THEN** the response is 400 with an `errors` entry for `value`

#### Scenario: ROLE-BASED duplicates are removed
- **WHEN** a client creates a `ROLE-BASED` feature flag with value `{"roles": ["ADMIN", "BETA_TESTER", "ADMIN"]}`
- **THEN** the response is 201 and `value` is `{"roles": ["ADMIN", "BETA_TESTER"]}`

#### Scenario: An empty ROLE-BASED list is rejected
- **WHEN** a client creates a `ROLE-BASED` feature flag with value `{"roles": []}`
- **THEN** the response is 400 with an `errors` entry for `value`

#### Scenario: A blank USER-BASED entry is rejected
- **WHEN** a client creates a `USER-BASED` feature flag with value `{"users": ["alice", " "]}`
- **THEN** the response is 400 with an `errors` entry for `value`

#### Scenario: JWT-CLAIM pairs are validated
- **WHEN** a client creates a `JWT-CLAIM` feature flag with value `{"claims": [{"name": "tier", "value": "gold"}]}`, and then with value `{"claims": [{"name": "tier"}]}`
- **THEN** the first response is 201 with the same `value`, and the second is 400 with an `errors` entry for `value`

#### Scenario: HTTP-HEADER requires both name and value
- **WHEN** a client creates an `HTTP-HEADER` feature flag with value `{"name": "X-Region", "value": "eu"}`, and then with value `{"name": "X-Region"}`
- **THEN** the first response is 201 with the same `value`, and the second is 400 with an `errors` entry for `value`

#### Scenario: REQUEST-BODY takes one expression
- **WHEN** a client creates a `REQUEST-BODY` feature flag with value `{"expression": "$.plan == 'pro'"}`, and then with value `{"expression": ""}` or `{"attribute": "plan"}`
- **THEN** the first response is 201 with the same `value`, and each of the others is 400 with an `errors` entry for `value`

#### Scenario: REQUEST-BODY expression syntax is not validated
- **WHEN** a client creates a `REQUEST-BODY` feature flag with value `{"expression": "((("}`
- **THEN** the response is 201 and `value` is `{"expression": "((("}`, because the only check is that the expression is non-blank

#### Scenario: An unknown type is rejected
- **WHEN** a client creates a feature flag with `type` `PERCENTAGE`, and then with `type` `boolean`
- **THEN** each response is 400 with an `errors` entry for `type`

#### Scenario: A missing value is rejected
- **WHEN** a client creates a feature flag without `value`
- **THEN** the response is 400 with an `errors` entry for `value`

### Requirement: Scheduled value is a Unix cron expression in UTC
A `SCHEDULED` value's `cron` SHALL be exactly five whitespace-separated fields: minute (0 to 59), hour (0 to 23), day of month (1 to 31), month (1 to 12), and day of week (0 to 7, where 0 and 7 are Sunday). Each field SHALL accept `*`, lists separated by `,`, ranges with `-`, and steps with `/`. A range `a-b` SHALL satisfy `a <= b`, and a step SHALL be at least 1. A start with a step, `a/n`, SHALL mean start at `a`, running to the field maximum, with step `n` (for example `5/15` in the minute field is minutes 5, 20, 35, and 50); it SHALL be accepted under the same step rule. Month and day names SHALL NOT be accepted. A six-field expression or any other form SHALL return 400 with an `errors` entry whose `field` is `value`. The schedule SHALL be evaluated in UTC. The request SHALL NOT accept a timezone property.

#### Scenario: A weekday schedule is accepted
- **WHEN** a client creates a `SCHEDULED` feature flag with value `{"cron": "0 9 * * 1-5"}`
- **THEN** the response is 201 and `value` is `{"cron": "0 9 * * 1-5"}`

#### Scenario: A six-field expression is rejected
- **WHEN** a client creates a `SCHEDULED` feature flag with value `{"cron": "0 0 9 * * 1"}`
- **THEN** the response is 400 with an `errors` entry for `value`

#### Scenario: An out-of-range minute is rejected
- **WHEN** a client creates a `SCHEDULED` feature flag with value `{"cron": "60 * * * *"}`
- **THEN** the response is 400 with an `errors` entry for `value`

#### Scenario: Month and day names are rejected
- **WHEN** a client creates a `SCHEDULED` feature flag with value `{"cron": "0 9 * * MON"}`
- **THEN** the response is 400 with an `errors` entry for `value`

#### Scenario: A timezone property is rejected
- **WHEN** a client creates a `SCHEDULED` feature flag with value `{"cron": "0 9 * * 1-5"}` and a top-level `timezone` property of `Europe/Berlin`
- **THEN** the response is 400 with an `errors` entry for `timezone` and nothing is stored

#### Scenario: A range whose start is after its end is rejected
- **WHEN** a client creates a `SCHEDULED` feature flag with value `{"cron": "0 9-5 * * *"}`
- **THEN** the response is 400 with an `errors` entry for `value`

#### Scenario: A step of zero is rejected
- **WHEN** a client creates a `SCHEDULED` feature flag with value `{"cron": "*/0 * * * *"}`
- **THEN** the response is 400 with an `errors` entry for `value`

#### Scenario: A start with a step is accepted
- **WHEN** a client creates a `SCHEDULED` feature flag with value `{"cron": "5/15 * * * *"}`
- **THEN** the response is 201 and `value` is `{"cron": "5/15 * * * *"}`

#### Scenario: A range with a step is accepted
- **WHEN** a client creates a `SCHEDULED` feature flag with value `{"cron": "0 9-17/2 * * *"}`
- **THEN** the response is 201 and `value` is `{"cron": "0 9-17/2 * * *"}`

### Requirement: Feature flag status
`status` SHALL be a JSON boolean. When it is omitted on create, it SHALL default to `false`. `status` SHALL be settable on create and on update. On update, when `status` is omitted, the feature flag SHALL keep its current status. A non-boolean or null `status` SHALL return 400 with an `errors` entry whose `field` is `status`, changing nothing.

#### Scenario: Status defaults to false
- **WHEN** a client creates a feature flag without `status`
- **THEN** the response is 201 and `status` is `false`

#### Scenario: Status is set on create
- **WHEN** a client creates a feature flag with `status` `true`
- **THEN** the response is 201 and `status` is `true`

#### Scenario: Status is set on update
- **WHEN** a feature flag with `status` `false` and `ETag` `"1"` is updated with `status` `true`
- **THEN** the response is 200, `status` is `true`, and `ETag` is `"2"`

#### Scenario: A non-boolean status is rejected
- **WHEN** a client creates a feature flag with `status` `"yes"`
- **THEN** the response is 400 with an `errors` entry for `status` and nothing is stored

### Requirement: List feature flags filtered by workspace name
The system SHALL return feature flags on `GET /api/v1/features` as a JSON array ordered ascending by `name` in binary code-point order, so the order is deterministic, without paging. The optional query parameter `workspaceName` SHALL select a workspace by its name, matched ignoring letter case. When `workspaceName` is absent, the selected workspace SHALL be Global. The result SHALL contain every feature flag the selected workspace owns plus every feature flag shared with it. Feature flags that are neither owned by nor shared with the selected workspace SHALL NOT appear. A `workspaceName` that matches no workspace SHALL return 404 `application/problem+json`, the same not-found problem used for an unknown feature flag, with an `errors` entry whose `field` is `workspaceName` and whose `code` is `UNKNOWN_WORKSPACE`. An empty `workspaceName` SHALL return 400 with an `errors` entry whose `field` is `workspaceName`. The Global default applies only to this filter and does not change ownership of any feature flag. The filter is matched by name, not by identifier.

#### Scenario: The filter returns owned and shared flags
- **WHEN** `Payments team` owns `PAY-API`, `Search team` owns `SHARED-TOGGLE` and shares it with `Payments team`, `Search team` owns `SEARCH-ONLY`, and a client sends `GET /api/v1/features?workspaceName=Payments team`
- **THEN** the response is 200 with the array holding `PAY-API` then `SHARED-TOGGLE`, and `SEARCH-ONLY` is absent

#### Scenario: The workspace name is matched ignoring case
- **WHEN** a client sends `GET /api/v1/features?workspaceName=PAYMENTS TEAM` with `Payments team` existing
- **THEN** the response is 200 with the same array as for `Payments team`

#### Scenario: The filter defaults to Global
- **WHEN** Global owns `core-toggle`, `Payments team` owns `PAY-API`, and a client sends `GET /api/v1/features` without `workspaceName`
- **THEN** the response is 200 with the array holding only `CORE-TOGGLE`

#### Scenario: A fresh system lists an empty array
- **WHEN** no feature flag exists and a client sends `GET /api/v1/features`
- **THEN** the response is 200 with `[]`

#### Scenario: An unknown workspace name is rejected
- **WHEN** a client sends `GET /api/v1/features?workspaceName=No such team`
- **THEN** the response is 404 `application/problem+json` with an `errors` entry whose `field` is `workspaceName` and whose `code` is `UNKNOWN_WORKSPACE`

#### Scenario: A workspace identifier is not accepted as the filter
- **WHEN** a client sends `GET /api/v1/features?workspaceName=` followed by the identifier of `Payments team`
- **THEN** the response is 404 `application/problem+json` with an `errors` entry whose `field` is `workspaceName` and whose `code` is `UNKNOWN_WORKSPACE`, because no workspace has that name

#### Scenario: An empty filter is rejected
- **WHEN** a client sends `GET /api/v1/features?workspaceName=`
- **THEN** the response is 400 with an `errors` entry whose `field` is `workspaceName`

### Requirement: Retrieve a feature flag
The system SHALL return one feature flag on `GET /api/v1/features/{featureId}` with status 200, its body, and its current `ETag`, or 404 `application/problem+json` if it does not exist.

#### Scenario: Retrieve an existing feature flag
- **WHEN** a client retrieves an existing feature flag whose version is 1
- **THEN** the response is 200 with its body and `ETag` `"1"`

#### Scenario: Retrieve an unknown feature flag
- **WHEN** a client retrieves an identifier that matches no feature flag
- **THEN** the response is 404 `application/problem+json`

### Requirement: Update a feature flag
The system SHALL replace a feature flag's fields on `PUT /api/v1/features/{featureId}` with a body that follows the same rules as create, including `workspaceId`, `sharedWorkspaces`, `type`, and `value`. The response SHALL be 200 with the new body and an incremented `ETag`, keeping `createdAt` and setting `updatedAt`. The request MAY carry `If-Match`: when it is omitted or matches the current `ETag` the update proceeds; otherwise the response SHALL be 412 and nothing SHALL change. A malformed `If-Match` (not a quoted decimal) SHALL return 412 before the feature flag is looked up, even when it is unknown; an invalid body is still reported first. When an update changes `workspaceId` or `name`, every share the flag keeps SHALL be re-checked: a share to the new owner SHALL return 400 with an `errors` entry whose `field` is `sharedWorkspaces[i]` and whose `code` is `SHARED_WITH_OWNER`, and a name clash with a kept share target SHALL return 409 as defined in "A workspace sees each feature flag name at most once". A missing feature flag SHALL return 404. An update without `If-Match` that still conflicts after 10 retries SHALL return 409 `application/problem+json` with `title` `Concurrent update conflict`, and the change SHALL NOT be applied.

#### Scenario: Update replaces the fields
- **WHEN** a feature flag with `ETag` `"1"` is updated with a new `description`, the same `workspaceId`, type `ROLE-BASED`, value `{"roles": ["ADMIN"]}`, and `status` `true`
- **THEN** the response is 200 with those values, `ETag` `"2"`, `createdAt` unchanged, and `updatedAt` not earlier than before

#### Scenario: A matching If-Match succeeds
- **WHEN** a feature flag with `ETag` `"1"` is updated with `If-Match: "1"`
- **THEN** the response is 200 with `ETag` `"2"`

#### Scenario: A stale If-Match is rejected
- **WHEN** a feature flag with `ETag` `"2"` is updated with `If-Match: "1"`
- **THEN** the response is 412 and the feature flag's name, description, sharing, value, status, and `ETag` are unchanged

#### Scenario: An update without If-Match proceeds
- **WHEN** a feature flag with `ETag` `"1"` is updated without an `If-Match` header and with a valid body
- **THEN** the response is 200 with `ETag` `"2"`

#### Scenario: Updating an unknown feature flag
- **WHEN** a client sends a valid update for an identifier that matches no feature flag
- **THEN** the response is 404 `application/problem+json`

#### Scenario: Retries are exhausted
- **WHEN** concurrent changes defeat an update without `If-Match` on the initial attempt and all 10 retries
- **THEN** the response is 409 `application/problem+json` with `title` `Concurrent update conflict`, and the change is not applied

#### Scenario: An owner change refuses a kept share to the new owner
- **WHEN** `Payments team` owns `PAY-API` with `ETag` `"1"`, shares it with `Search team`, and a client updates `PAY-API` with `workspaceId` of `Search team` and `sharedWorkspaces` holding `Search team`
- **THEN** the response is 400 with an `errors` entry whose `field` is `sharedWorkspaces[0]` and whose `code` is `SHARED_WITH_OWNER`, and `PAY-API` keeps its owner, sharing, and `ETag` `"1"`

#### Scenario: A malformed If-Match on an unknown flag is reported before the lookup
- **WHEN** a client updates an identifier that matches no feature flag with `If-Match: abc`
- **THEN** the response is 412, not 404

#### Scenario: A malformed If-Match on an existing flag changes nothing
- **WHEN** a feature flag with `ETag` `"1"` is updated with `If-Match: abc` and a valid body
- **THEN** the response is 412 and the feature flag keeps its fields and `ETag` `"1"`

### Requirement: Type change on update re-validates the value
An update MAY change `type`. The `value` in the same request SHALL match the shape of the new `type`, and SHALL be validated against that type only. A mismatch SHALL return 400 with an `errors` entry whose `field` is `value`, changing nothing.

#### Scenario: A type change with a matching value is accepted
- **WHEN** a `BOOLEAN` feature flag with value `{"enabled": true}` is updated to type `HTTP-HEADER` with value `{"name": "X-Region", "value": "eu"}`
- **THEN** the response is 200 with `type` `HTTP-HEADER` and that `value`

#### Scenario: A type change with the old value is rejected
- **WHEN** a `BOOLEAN` feature flag with value `{"enabled": true}` and `ETag` `"1"` is updated to type `SCHEDULED` with value `{"enabled": true}`
- **THEN** the response is 400 with an `errors` entry for `value`, and the feature flag is still `BOOLEAN` with `ETag` `"1"`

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

### Requirement: Feature flag writes are safe against concurrent workspace deletion
A create or update naming a workspace that a concurrent delete removes SHALL never produce a 5xx, and SHALL never leave a feature flag that refers to a missing workspace. Each collision SHALL end in one of two outcomes: the write returns 201 or 200 and the workspace delete returns 409, because the workspace is now in use; or the workspace delete returns 204 and the write returns 400 with an `errors` entry whose `code` is `UNKNOWN_WORKSPACE`.

#### Scenario: A create collides with deletion of its owning workspace
- **WHEN** a client creates a feature flag owned by `Payments team` while another client deletes `Payments team`
- **THEN** either the create returns 201 and the delete returns 409, or the delete returns 204 and the create returns 400 with an `errors` entry whose `code` is `UNKNOWN_WORKSPACE`, and no feature flag refers to a missing workspace afterward

### Requirement: Delete is not offered
The Feature Flag API SHALL NOT offer deletion of a feature flag in this capability. A `DELETE /api/v1/features/{featureId}` request SHALL return 405 and change nothing.

#### Scenario: A delete request is refused
- **WHEN** a client sends `DELETE /api/v1/features/{featureId}` for an existing feature flag
- **THEN** the response is 405 and the feature flag still exists unchanged

### Requirement: Feature flag error and malformed request handling
Every feature flag API error SHALL be `application/problem+json` containing `title`, `status`, `detail`, and `instance`, with no stack trace or exception class name. Malformed JSON, unknown properties, unsupported content type, and an invalid UUID in the path SHALL return 400. Field errors SHALL appear in an `errors` array of `field`, `code`, and `message`. A request body larger than 256 KB SHALL get a 4xx, never a 5xx, and change nothing.

#### Scenario: Malformed JSON is rejected
- **WHEN** a client sends malformed JSON to `POST /api/v1/features`
- **THEN** the response is 400 `application/problem+json` with `status` `400` and no stack trace

#### Scenario: Unsupported content type is rejected
- **WHEN** a client sends a `text/plain` body to `POST /api/v1/features`
- **THEN** the response is 400 `application/problem+json`

#### Scenario: An invalid path identifier is rejected
- **WHEN** a client sends `GET /api/v1/features/not-a-uuid`
- **THEN** the response is 400 `application/problem+json` with `status` `400`

#### Scenario: An unknown property is rejected
- **WHEN** a create body is otherwise valid but also contains `color`
- **THEN** the response is 400 with an `errors` entry for `color` and nothing is stored

#### Scenario: An oversized body is rejected
- **WHEN** a client sends a create request whose body is larger than 256 KB
- **THEN** the response is a 4xx `application/problem+json`, not a 5xx, and nothing is stored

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
