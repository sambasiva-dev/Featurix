# workspace-teams Specification

## Purpose

Defines the team of a workspace: one unnamed team per workspace to which registered users are assigned with a role on an environment, so that those users hold the role's grants on that workspace's feature flags, and the rules for who may change or read it.

## Requirements

### Requirement: Every workspace has exactly one team
Every workspace, including `Global` and every workspace that existed before this change, SHALL have exactly one team. A team SHALL have no name, no description, and no identifier of its own: it is identified by its workspace. A workspace SHALL start with a team that has no assignments. Deleting a workspace SHALL delete its team. No request SHALL create a second team, and no property of the team SHALL be settable other than its assignments.

#### Scenario: A new workspace has an empty team
- **GIVEN** a workspace `Payments team` has just been created
- **WHEN** an administrator sends `GET /api/v1/workspaces/{workspaceId}/team` for it
- **THEN** the response is 200 and `assignments` is `[]`

#### Scenario: Global and pre-existing workspaces have a team
- **GIVEN** a freshly initialized system
- **WHEN** an administrator sends `GET /api/v1/workspaces/{globalId}/team`
- **THEN** the response is 200 with `workspaceId` equal to the identifier of Global and `assignments` `[]`

#### Scenario: A team cannot be created or renamed
- **WHEN** an administrator sends `POST /api/v1/workspaces/{workspaceId}/team` and `PUT /api/v1/workspaces/{workspaceId}/team` with a body that has a `name`
- **THEN** each response is 405 `application/problem+json` and the team of the workspace is unchanged

### Requirement: Team response body
Every team returned by the API SHALL contain exactly `workspaceId` (UUID) and `assignments`. An `assignments` element SHALL be exactly `user` (`id` and `identity`), `role` (`id` and `name`), and `environment` (`id` and `name`), showing current names. The array SHALL be ordered by user `identity` ignoring case, then user `id`, then role `name` ignoring case, then environment `name`. The body SHALL carry no `ETag`, no `name`, no `description`, and no timestamps.

#### Scenario: Body properties
- **GIVEN** `Payments team` has one assignment
- **WHEN** an administrator retrieves its team
- **THEN** the body contains exactly `workspaceId` and `assignments`, and the single element contains exactly `user`, `role`, and `environment`, each holding exactly the properties above, and the response has no `ETag` header

#### Scenario: Assignments are ordered
- **GIVEN** users `b-user` and `A-user` are assigned `Tester` on `Test` and `Developer` on `Dev` through `Payments team`, `b-user` holding `Tester` on `Test` and `A-user` holding `Developer` on `Dev`
- **WHEN** an administrator retrieves the team
- **THEN** the first element names `A-user` and the second names `b-user`

#### Scenario: A rename shows the new name
- **GIVEN** `A-user` is assigned `Developer` on `Dev` through `Payments team`
- **WHEN** `Dev` is renamed `Development` and an administrator retrieves the team
- **THEN** the element shows the same environment `id` and `name` `Development`

### Requirement: Retrieve a team
The system SHALL return the team of one workspace on `GET /api/v1/workspaces/{workspaceId}/team` with status 200, or 404 `application/problem+json` if the workspace does not exist. A malformed UUID in the path SHALL return 400. Access is defined by "Team access rules".

#### Scenario: Retrieve a team
- **GIVEN** `A-user` is assigned `Developer` on `Dev` through `Payments team`
- **WHEN** an administrator retrieves the team of `Payments team`
- **THEN** the response is 200 with `workspaceId` the identifier of `Payments team` and one assignment for `A-user`, `Developer`, `Dev`

#### Scenario: Unknown workspace
- **WHEN** an administrator retrieves the team of a well-formed UUID that matches no workspace
- **THEN** the response is 404 `application/problem+json`

#### Scenario: Malformed workspace identifier
- **WHEN** an administrator sends `GET /api/v1/workspaces/not-a-uuid/team`
- **THEN** the response is 400 `application/problem+json`

### Requirement: Assign a role on an environment through a team
The system SHALL add one assignment on `PUT /api/v1/workspaces/{workspaceId}/team/assignments/{userId}/{roleId}/environments/{environmentId}` (no request body) and respond 200 with the team body. The user SHALL be a registered user. An unknown workspace, user, role, or environment SHALL return 404 `application/problem+json`; a malformed UUID in the path SHALL return 400. A user MAY hold several roles on one environment, the same role on several environments, and assignments through the teams of several workspaces.

#### Scenario: Assign a role on an environment
- **GIVEN** `Payments team` and a registered user `dev-1` exist
- **WHEN** an administrator assigns `Developer` on `Dev` to `dev-1` through the team of `Payments team`
- **THEN** the response is 200 and `assignments` holds exactly one element: `dev-1`, `Developer`, `Dev`

#### Scenario: One user in two workspaces' teams
- **GIVEN** `dev-1` is assigned `Developer` on `Dev` through `Payments team`
- **WHEN** an administrator assigns `Tester` on `Test` to `dev-1` through the team of `Search team`
- **THEN** the response is 200, the team of `Search team` holds one assignment, and the team of `Payments team` still holds exactly its first assignment

#### Scenario: Assign an unknown user
- **WHEN** an administrator assigns `Developer` on `Dev` to a well-formed UUID that matches no user
- **THEN** the response is 404 `application/problem+json` and the team's `assignments` are unchanged

#### Scenario: Assign an unknown role or environment
- **WHEN** an administrator assigns a well-formed UUID that matches no role, and then `Developer` on a well-formed UUID that matches no environment
- **THEN** both responses are 404 and the team's `assignments` are unchanged

#### Scenario: Assign through an unknown workspace
- **WHEN** an administrator assigns `Developer` on `Dev` to a registered user through a well-formed UUID that matches no workspace
- **THEN** the response is 404 `application/problem+json`

#### Scenario: Malformed identifier in the path
- **WHEN** an administrator sends `PUT /api/v1/workspaces/{workspaceId}/team/assignments/not-a-uuid/{roleId}/environments/{environmentId}`
- **THEN** the response is 400 `application/problem+json`

### Requirement: Adding an existing team assignment is idempotent
Adding a team assignment that already exists SHALL succeed with 200, return the team body, and change nothing.

#### Scenario: Adding the same assignment twice
- **WHEN** an administrator assigns `Developer` on `Dev` to `dev-1` through the team of `Payments team` and repeats the request
- **THEN** both responses are 200 and `assignments` holds that assignment exactly once

### Requirement: Removal of a team assignment
The system SHALL remove one assignment on `DELETE /api/v1/workspaces/{workspaceId}/team/assignments/{userId}/{roleId}/environments/{environmentId}` with the same path rules as adding one (an unknown workspace, user, role, or environment SHALL return 404) and respond 200 with the team body. Removing an assignment that is not held, with all four parents existing, SHALL succeed with 200 and change nothing. Removing one assignment SHALL NOT remove any other, and SHALL NOT remove a direct assignment of the user.

#### Scenario: Remove an assignment
- **GIVEN** `dev-1` holds `Developer` on `Dev` and `Tester` on `Test` through `Payments team`
- **WHEN** an administrator removes `Developer` on `Dev`
- **THEN** the response is 200 and `assignments` holds exactly `dev-1`, `Tester`, `Test`

#### Scenario: Removing an assignment not held is idempotent
- **WHEN** an administrator removes `Developer` on `Dev` from `dev-1` through a team that does not hold it, and repeats the request
- **THEN** both responses are 200 and `assignments` is unchanged

#### Scenario: A direct assignment is not touched
- **GIVEN** `dev-1` is assigned `Developer` on `Dev` directly and through `Payments team`
- **WHEN** an administrator removes the team assignment
- **THEN** the response is 200 and retrieving the user shows `Developer` on `Dev` among its `assignments`

#### Scenario: Remove with an unknown role
- **WHEN** an administrator removes an assignment naming a well-formed UUID that matches no role
- **THEN** the response is 404 `application/problem+json` and the team's `assignments` are unchanged

### Requirement: Admin cannot be assigned through a team
The system SHALL NOT assign the stored role `Admin` through a team. An add naming `Admin` SHALL return 409 `application/problem+json` whose `detail` states that Admin cannot be assigned through a team, and change nothing. The existence checks come first: an add naming `Admin` with an unknown workspace, user, or environment SHALL return 404, and the 409 SHALL be reported only when the workspace, user, role, and environment all exist. A team assignment SHALL NOT make its user an administrator.

#### Scenario: Assigning Admin through a team is refused
- **WHEN** an administrator assigns `Admin` on `Dev` to a registered user through the team of `Payments team`
- **THEN** the response is 409 `application/problem+json` and the team's `assignments` are unchanged

#### Scenario: Existence is checked before the Admin refusal
- **WHEN** an administrator assigns `Admin` through a well-formed UUID that matches no workspace, `Admin` to a well-formed UUID that matches no user, and `Admin` on a well-formed UUID that matches no environment
- **THEN** every response is 404 `application/problem+json`, not 409, and no team changes

#### Scenario: Removing Admin through a team is an idempotent no-op
- **WHEN** an administrator removes `Admin` on `Dev` from a registered user through the team of `Payments team`, with all four existing
- **THEN** the response is 200 and the team's `assignments` are unchanged

#### Scenario: A team role never makes an administrator
- **GIVEN** `dev-1` is assigned `Manager` on `Dev` through `Payments team` and holds no direct assignment
- **WHEN** the client of `dev-1` sends `POST /api/v1/roles` with a valid body
- **THEN** the response is 403 and no role is stored

### Requirement: A team assignment grants rights on that workspace's feature flags only
A user's rights through a team SHALL be, for every assignment the user holds through the team of workspace W, the effective grants of the assigned role (explicit grants plus the grants they imply) on the assigned environment. These rights SHALL apply only to the decisions about feature flags owned by W (`Manage-Flag` to create, `Edit-Flag` to update). A `Manage-Workspace` held through a team SHALL have no effect: it neither edits W nor writes any team, as defined in "Workspace writes need an administrator or Manage-Workspace". They SHALL be combined with the user's direct rights as a union. A flag owned by another workspace, including a flag that is shared with W, SHALL NOT be decided by W's team. A grant the role holds on any other environment SHALL NOT count. The user body's `assignments` and `effectiveGrants` SHALL NOT include team assignments.

#### Scenario: A team grant allows a flag write in its workspace
- **GIVEN** `dev-1` has no direct assignment and is assigned `Developer` on `Dev` through `Payments team`
- **WHEN** the client of `dev-1` sends `POST /api/v1/features` with a valid body owned by `Payments team` for environment `Dev`
- **THEN** the response is 201

#### Scenario: A team grant allows a flag update in its workspace
- **GIVEN** `tester-1` is assigned `Tester` on `Test` through `Payments team`, which owns a flag in `Test`
- **WHEN** the client of `tester-1` sends a valid `PUT` for that flag
- **THEN** the response is 200

#### Scenario: A team grant does not reach another workspace
- **GIVEN** `dev-1` is assigned `Developer` on `Dev` through `Payments team` only
- **WHEN** the client of `dev-1` sends `POST /api/v1/features` with a valid body owned by `Search team` for environment `Dev`, and a valid `PUT` on a flag owned by `Search team` in `Dev`
- **THEN** both responses are 403 and nothing is stored or changed

#### Scenario: A team grant does not reach a shared flag
- **GIVEN** `dev-1` is assigned `Developer` on `Dev` through `Search team`, and a flag owned by `Payments team` in `Dev` is shared with `Search team`
- **WHEN** the client of `dev-1` sends a valid `PUT` on that flag
- **THEN** the response is 403 and the flag is unchanged

#### Scenario: A team grant does not reach another environment
- **GIVEN** `dev-1` is assigned `Developer` on `Dev` through `Payments team`
- **WHEN** the client of `dev-1` sends `POST /api/v1/features` with a valid body owned by `Payments team` for environment `Test`
- **THEN** the response is 403 and no flag is stored

#### Scenario: Team rights add to direct rights
- **GIVEN** `dev-1` is assigned `Tester` on `Test` directly and `Developer` on `Dev` through `Payments team`
- **WHEN** the client of `dev-1` updates a flag owned by `Search team` in `Test` and creates a flag owned by `Payments team` for `Dev`
- **THEN** the responses are 200 and 201

#### Scenario: The user body does not show team assignments
- **GIVEN** `dev-1` is assigned `Developer` on `Dev` through `Payments team` only
- **WHEN** an administrator retrieves `dev-1`
- **THEN** `assignments` is `[]` and `effectiveGrants` is `[]`

### Requirement: Team access rules
Writes to a team (`PUT` and `DELETE` on a team assignment) SHALL be allowed only to an administrator (the bootstrap token, or a registered user assigned `Admin`), or to a registered user who holds `Manage-Workspace` directly on at least one environment; a `Manage-Workspace` held through a team SHALL NOT allow any team write, not even of its own workspace. Reads of a team SHALL be allowed only to an administrator or to a registered user who holds `Manage-Workspace` directly on at least one environment. Role names SHALL NOT decide this: holding the grant does. Any other valid token, including a client-credentials token that matches no user, SHALL get 403 `application/problem+json`. The check order is 401, then 403, then validation or 404, so a caller who is refused gets 403 also for an unknown workspace, user, role, environment, or a malformed identifier.

#### Scenario: Administrator writes and reads
- **WHEN** a client with a token carrying the bootstrap role value assigns `Developer` on `Dev` to `dev-1` through `Payments team` and then retrieves the team
- **THEN** the responses are 200 and 200

#### Scenario: A direct manager writes any workspace's team
- **GIVEN** `mgr-1` is assigned `Manager` on `Dev` directly
- **WHEN** the client of `mgr-1` assigns `Developer` on `Dev` to `dev-1` through the team of `Search team`
- **THEN** the response is 200

#### Scenario: A team-only manager cannot write any team
- **GIVEN** `mgr-2` is assigned `Manager` on `Dev` through `Payments team` and has no direct assignment
- **WHEN** the client of `mgr-2` assigns `Developer` on `Dev` to `dev-1` through the team of `Payments team`, and then through the team of `Search team`
- **THEN** both responses are 403 and neither team changes

#### Scenario: A team-only manager cannot read teams
- **GIVEN** `mgr-2` is assigned `Manager` on `Dev` through `Payments team` and has no direct assignment
- **WHEN** the client of `mgr-2` retrieves the team of `Payments team`
- **THEN** the response is 403 `application/problem+json`

#### Scenario: A direct manager reads a team
- **GIVEN** `mgr-1` is assigned `Manager` on `Dev` directly
- **WHEN** the client of `mgr-1` retrieves the team of `Payments team`
- **THEN** the response is 200

#### Scenario: A renamed role holding Manage-Workspace still counts
- **GIVEN** `Manager` has been renamed `Workspace-Lead` and `mgr-1` is assigned it on `Dev` directly
- **WHEN** the client of `mgr-1` retrieves the team of `Payments team`
- **THEN** the response is 200

#### Scenario: Other callers are refused
- **WHEN** a client whose token matches no user, one matching a user assigned only `Developer` on `Dev`, and one matching a registered user with no assignments each send `GET` on the team of `Payments team` and `PUT` on a team assignment
- **THEN** every response is 403 `application/problem+json` and no team changes

#### Scenario: Forbidden beats validation and not-found
- **WHEN** a client whose valid token matches only a user assigned `Developer` on `Dev` retrieves the team of a well-formed UUID that matches no workspace and sends a team `PUT` with `not-a-uuid` as the user
- **THEN** both responses are 403, not 404 or 400, whereas an administrator gets 404 and 400

#### Scenario: Request without a token is rejected
- **WHEN** a client sends `GET /api/v1/workspaces/{workspaceId}/team` without an `Authorization` header
- **THEN** the response is 401 `application/problem+json`

### Requirement: Team assignments never refer to a missing user, role, environment, or workspace
Deleting a user SHALL remove every team assignment of that user. Deleting a role SHALL remove every team assignment of that role. Deleting an environment SHALL remove every team assignment on that environment. Deleting a workspace SHALL remove its team assignments. A deletion colliding with a concurrent team assignment SHALL never produce a 5xx or leave a team assignment referring to a missing user, role, environment, or workspace. A refused deletion SHALL leave team assignments unchanged.

#### Scenario: Deleting a user removes its team assignments
- **GIVEN** `dev-1` is assigned `Developer` on `Dev` through `Payments team`
- **WHEN** an administrator deletes `dev-1`
- **THEN** the delete returns 204 and the team of `Payments team` holds no assignment for `dev-1`

#### Scenario: Deleting a role removes its team assignments
- **GIVEN** `tester-1` is assigned `Tester` on `Test` and `Developer` on `Dev` through `Payments team`
- **WHEN** an administrator deletes `Tester`
- **THEN** the delete returns 204 and the team holds exactly `tester-1`, `Developer`, `Dev`

#### Scenario: Deleting an environment removes its team assignments
- **GIVEN** `dev-1` is assigned `Developer` on an environment used by no flag and no workflow through `Payments team`
- **WHEN** an administrator deletes that environment
- **THEN** the delete returns 204 and the team holds nothing that refers to it

#### Scenario: Deleting a workspace removes its team
- **GIVEN** `Payments team` owns no flag, shares none, and its team holds an assignment for `dev-1`
- **WHEN** an administrator deletes `Payments team`
- **THEN** the response is 204, retrieving its team returns 404, and `dev-1` and the assigned role still exist

#### Scenario: A refused delete keeps team assignments
- **GIVEN** `Payments team` owns the flag `PAY-API` and its team holds an assignment for `dev-1`
- **WHEN** an administrator deletes `Payments team`
- **THEN** the response is 409 and the team of `Payments team` still holds that assignment

#### Scenario: Assignment collides with role deletion
- **WHEN** one administrator deletes a role while another concurrently assigns it to a user through a team
- **THEN** the delete returns 204, the assignment returns 200 or 404, no response is a 5xx, and afterwards no team assignment refers to the role

### Requirement: Team assignment changes apply to the next request
A change to a team's assignments SHALL decide the very next write the affected caller makes. The system SHALL NOT keep deciding access from an earlier state after the change has returned.

#### Scenario: A new team assignment allows the next write
- **WHEN** an administrator assigns `Developer` on `Dev` to `dev-1` through `Payments team` and the client of `dev-1` sends `POST /api/v1/features` with a valid body owned by `Payments team` for `Dev` immediately after the response
- **THEN** the response is 201

#### Scenario: A removed team assignment stops the next write
- **GIVEN** `dev-1` is assigned `Developer` on `Dev` through `Payments team` only
- **WHEN** an administrator removes that assignment and the client of `dev-1` then sends `POST /api/v1/features` with a valid body owned by `Payments team` for `Dev`
- **THEN** the response is 403 and no flag is stored

### Requirement: Team error handling
Every team API error SHALL be `application/problem+json` containing `title`, `status`, `detail`, and `instance`, with no stack trace or exception class name. An invalid UUID in the path SHALL return 400.

#### Scenario: Not-found error has no internals
- **WHEN** an administrator retrieves the team of an unknown workspace
- **THEN** the response has `status` `404`, `instance` equal to the request path, no `stackTrace` or `trace` properties, and a `detail` free of exception class names

#### Scenario: Invalid identifier
- **WHEN** an administrator sends `DELETE /api/v1/workspaces/{workspaceId}/team/assignments/{userId}/not-a-uuid/environments/{environmentId}`
- **THEN** the response is 400 `application/problem+json`
