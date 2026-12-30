# Spec Delta

## REMOVED Requirements

### Requirement: Any valid token may read; writes need a stored grant
**Reason**: Its statement that workspace writes need only a valid token, and its scenario "Workspace writes still need only a valid token", are no longer true: workspace writes now need an administrator or `Manage-Workspace`.
**Migration**: See "Any valid token may read; every write needs a stored grant" and "Workspace writes need an administrator or Manage-Workspace" in this capability. Reads are unchanged, except that a team can be read only by an administrator or a `Manage-Workspace` holder.

## ADDED Requirements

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

## MODIFIED Requirements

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

### Requirement: Unregistered and unassigned callers are view-only
A valid token that is not the bootstrap token and matches no registered user, and a valid token that matches a registered user with no assignments (direct or through a team), SHALL be allowed every read except of `/api/v1/users/**` and of a team, and SHALL get 403 on every write this capability guards, including workspace writes, and on every user and team read. A caller SHALL NOT be refused another read for lacking a `View-*` grant.

#### Scenario: Unregistered token reads and cannot write
- **WHEN** a client with a valid token that matches no user sends `GET /api/v1/workspaces`, `POST /api/v1/users` with a valid body, and `POST /api/v1/workspaces` with a valid body
- **THEN** the responses are 200, 403, and 403

#### Scenario: A user whose role lacks View grants still reads
- **WHEN** a user assigned a role from which all four `View-*` grants on `Dev` were removed sends `GET /api/v1/features`
- **THEN** the response is 200
