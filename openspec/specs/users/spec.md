# users Specification

## Purpose

Defines the User API capability: administrators register the people who may use Featurix, matched to tokens by a configurable identity claim, and assign each user roles per environment; a user's effective rights are the role grants on the assigned environments only.

## Requirements

### Requirement: User response body
Every user returned by the API SHALL contain exactly `id` (UUID), `identity`, `assignments`, `effectiveGrants`, `createdAt`, and `updatedAt` (ISO-8601 UTC). An `assignments` element SHALL be exactly `role` and `environment` (each `id` and `name`); an `effectiveGrants` element exactly `responsibility` and `environment`. Both arrays SHALL be ordered by role or responsibility `name` ignoring case, then environment `name`.

#### Scenario: Body properties of a new user
- **WHEN** a client registers a user and retrieves it
- **THEN** both bodies contain exactly the properties `id`, `identity`, `assignments`, `effectiveGrants`, `createdAt`, and `updatedAt`, with `assignments` `[]` and `effectiveGrants` `[]`

#### Scenario: Assignment and grant elements have exactly their properties
- **WHEN** a user is assigned `Developer` on `Dev` and retrieved
- **THEN** every `assignments` element contains exactly `role` and `environment`, and every `effectiveGrants` element contains exactly `responsibility` and `environment`, each `role` and `environment` holding exactly `id` and `name`

### Requirement: Register a user
The system SHALL register a user on `POST /api/v1/users` from a JSON body with `identity` only, responding 201 with a `Location` header ending `/api/v1/users/{id}` and the user body with no assignments. `identity` SHALL be required, not blank, at most 255 characters, and stored as submitted. `assignments` and `effectiveGrants` SHALL NOT be accepted. A violation SHALL return 400 `application/problem+json` with an `errors` entry naming the field, changing nothing.

#### Scenario: Register a user
- **WHEN** an administrator sends `POST /api/v1/users` with body `{"identity":"3f2a9c1e-0000-4000-8000-000000000001"}`
- **THEN** the response is 201 with a `Location` ending `/api/v1/users/{id}`, `identity` `3f2a9c1e-0000-4000-8000-000000000001`, `assignments` `[]`, `effectiveGrants` `[]`, and equal `createdAt` and `updatedAt`

#### Scenario: Maximum identity length is accepted
- **WHEN** an administrator registers a user whose `identity` is 255 characters
- **THEN** the response is 201 and returns that `identity` exactly

#### Scenario: Over-long identity is rejected
- **WHEN** an administrator registers a user whose `identity` is 256 characters
- **THEN** the response is 400 with an `errors` entry for `identity` and no user is stored

#### Scenario: Missing, null, or blank identity is rejected
- **WHEN** an administrator registers a user without `identity`, with `null`, with `""`, or with `"   "`
- **THEN** each response is 400 with an `errors` entry for `identity` and no user is stored

#### Scenario: Assignments cannot be supplied on registration
- **WHEN** an administrator sends an otherwise valid register body that also contains `assignments`
- **THEN** the response is 400 with an `errors` entry for `assignments` and no user is stored

#### Scenario: Unknown property is rejected
- **WHEN** an administrator sends an otherwise valid register body that also contains `color`
- **THEN** the response is 400 with an `errors` entry for `color` and no user is stored

### Requirement: User identities are unique
No two users SHALL have the same `identity`; the comparison SHALL be exact, including letter case. A registration that would break this SHALL return 409 `application/problem+json` and change nothing.

#### Scenario: Duplicate identity is rejected
- **WHEN** a user with identity `u-100` exists and an administrator registers `u-100` again
- **THEN** the response is 409 and exactly one user with identity `u-100` exists

#### Scenario: Identity differing only in case is a different user
- **WHEN** a user with identity `u-abc` exists and an administrator registers `U-ABC`
- **THEN** the response is 201 and two users exist

#### Scenario: Concurrent registration of one identity
- **WHEN** two administrators concurrently register identity `u-200`
- **THEN** exactly one response is 201, the other is 409, and one user with that identity exists

### Requirement: List users
The system SHALL return all users on `GET /api/v1/users`, without paging, as a JSON array ordered ascending by `identity` ignoring case, then by `id`, each element having the user body properties.

#### Scenario: Users are listed by identity
- **WHEN** users with identities `b-user`, `A-user`, and `c-user` exist and a client lists users
- **THEN** the response is 200 with the identities in the order `A-user`, `b-user`, `c-user`

#### Scenario: An empty registry lists nothing
- **WHEN** no user is registered and a client lists users
- **THEN** the response is 200 with `[]`

### Requirement: Retrieve a user
The system SHALL return one user on `GET /api/v1/users/{userId}` with status 200, or 404 `application/problem+json` if it does not exist. A malformed UUID in the path SHALL return 400.

#### Scenario: Retrieve an existing user
- **WHEN** a client retrieves a registered user
- **THEN** the response is 200 with its `id`, `identity`, `assignments`, `effectiveGrants`, and timestamps

#### Scenario: Unknown user
- **WHEN** a client retrieves a well-formed UUID that matches no user
- **THEN** the response is 404 `application/problem+json`

#### Scenario: Malformed identifier
- **WHEN** a client sends `GET /api/v1/users/not-a-uuid`
- **THEN** the response is 400 `application/problem+json`

### Requirement: Delete a user
The system SHALL delete a user on `DELETE /api/v1/users/{userId}` with a 204 empty response, removing the user together with all of its assignments and all of its team assignments in every workspace and deleting no role, no environment, and no workspace, or return 404 if it does not exist. The last registered user MAY be deleted.

#### Scenario: Delete a user with assignments
- **WHEN** an administrator deletes a user assigned `Developer` on `Dev`
- **THEN** the response is 204 with an empty body, retrieving the user returns 404, and `Developer` and `Dev` still exist

#### Scenario: Delete a user with team assignments
- **GIVEN** a user is assigned `Developer` on `Dev` through `Payments team` and `Tester` on `Test` through `Search team`
- **WHEN** an administrator deletes the user
- **THEN** the response is 204, the team of each workspace holds no assignment for that user, and both workspaces, `Developer`, and `Tester` still exist

#### Scenario: Deleted identity can be registered again
- **WHEN** an administrator deletes the user with identity `u-300` and registers `u-300` again
- **THEN** the second response is 201 with a new `id` and no assignments

#### Scenario: A re-registered identity does not regain team rights
- **GIVEN** `u-301` is assigned `Developer` on `Dev` through `Payments team`
- **WHEN** an administrator deletes `u-301`, registers `u-301` again, and the client of `u-301` sends `POST /api/v1/features` with a valid body owned by `Payments team` for `Dev`
- **THEN** the response to the flag create is 403

#### Scenario: Delete of an unknown user
- **WHEN** an administrator deletes a well-formed UUID that matches no user
- **THEN** the response is 404 `application/problem+json`

### Requirement: A token is matched to a user by the identity claim
The system SHALL match a valid token to a registered user by comparing the value of the claim named by the configured identity claim with the stored `identity`, exactly and including letter case. A token whose identity claim is absent, not a single string, or equal to no stored `identity` SHALL be treated as unregistered. Matching SHALL NOT use any other claim.

#### Scenario: Matching identity value
- **WHEN** the identity claim is configured as `oid`, a user with identity `u-400` is assigned `Developer` on `Dev`, and a client sends a valid token whose `oid` is `u-400` and whose `sub` is `other` to update a feature flag in `Dev`
- **THEN** the caller is treated as that user and the request is decided by that user's effective grants

#### Scenario: Matching works with a different configured claim
- **WHEN** the identity claim is configured as `preferred_username`, a user with identity `dev@example.com` is assigned `Developer` on `Dev`, and a client sends a valid token whose `preferred_username` is `dev@example.com` and whose `oid` is `other` to update a feature flag in `Dev`
- **THEN** the caller is treated as that user and the request is decided by that user's effective grants

#### Scenario: Matching works with the sub claim
- **WHEN** the identity claim is configured as `sub`, a user with identity `u-401` is assigned `Developer` on `Dev`, and a client sends a valid token whose `sub` is `u-401` to update a feature flag in `Dev`
- **THEN** the caller is treated as that user and the request is decided by that user's effective grants

#### Scenario: Differently cased value does not match
- **WHEN** a user with identity `u-400` is assigned `Developer` on `Dev` and a client sends a valid token whose identity claim value is `U-400` to update a feature flag in `Dev`
- **THEN** the response is 403 and the feature flag is unchanged

#### Scenario: Token without the identity claim is unregistered
- **WHEN** a client sends a valid token that has no identity claim to `GET /api/v1/users`, to `GET /api/v1/features`, and to `POST /api/v1/features` with a valid body
- **THEN** the responses are 403, 200, and 403

#### Scenario: Another claim does not match
- **WHEN** the identity claim is configured as `oid`, a user with identity `u-400` exists, and a client sends a valid token whose `sub` is `u-400` and which has no `oid`
- **THEN** the caller is unregistered

### Requirement: Assignment of a role on an environment
The system SHALL add one assignment on `PUT /api/v1/users/{userId}/assignments/{roleId}/environments/{environmentId}` (no request body) and respond 200 with the user body, setting `updatedAt` when a new assignment is added. An unknown user, role, or environment SHALL return 404 `application/problem+json`; a malformed UUID in the path SHALL return 400. A user MAY hold several roles on one environment and the same role on several environments.

#### Scenario: Assign a role on an environment
- **WHEN** an administrator assigns `Developer` on `Dev` to a registered user
- **THEN** the response is 200 and `assignments` holds exactly one element, role `Developer` on `Dev`

#### Scenario: Several assignments accumulate
- **WHEN** an administrator assigns `Developer` on `Dev`, `Tester` on `Test`, and `Tester` on `Dev` to one user
- **THEN** the user has exactly three `assignments`

#### Scenario: Assign to an unknown user
- **WHEN** an administrator assigns a role to a well-formed UUID that matches no user
- **THEN** the response is 404 `application/problem+json`

#### Scenario: Assign an unknown role
- **WHEN** an administrator assigns a well-formed UUID that matches no role
- **THEN** the response is 404 and the user's `assignments` are unchanged

#### Scenario: Assign on an unknown environment
- **WHEN** an administrator assigns `Developer` on a well-formed UUID that matches no environment
- **THEN** the response is 404 and the user's `assignments` are unchanged

#### Scenario: Malformed identifier in the path
- **WHEN** an administrator sends `PUT /api/v1/users/not-a-uuid/assignments/{roleId}/environments/{environmentId}`
- **THEN** the response is 400 `application/problem+json`

### Requirement: Adding an existing assignment is idempotent
Adding an assignment the user already holds SHALL succeed with 200 and change nothing, leaving `updatedAt` unchanged.

#### Scenario: Adding the same assignment twice
- **WHEN** an administrator assigns `Developer` on `Dev` to a user and repeats the request
- **THEN** both responses are 200, `assignments` holds that assignment exactly once, and `updatedAt` after the second request equals `updatedAt` after the first

### Requirement: Removal of an assignment
The system SHALL remove one assignment on `DELETE /api/v1/users/{userId}/assignments/{roleId}/environments/{environmentId}` with the same path rules as adding one (an unknown user, role, or environment SHALL return 404) and respond 200 with the user body, setting `updatedAt` when an assignment is removed. Removing an assignment the user does not hold, with all three existing, SHALL succeed with 200 and change nothing. Removing one assignment SHALL NOT remove any other.

#### Scenario: Remove an assignment
- **WHEN** a user holds `Developer` on `Dev` and `Tester` on `Test` and an administrator removes `Developer` on `Dev`
- **THEN** the response is 200 and `assignments` holds exactly `Tester` on `Test`

#### Scenario: Removing an assignment not held is idempotent
- **WHEN** an administrator removes `Developer` on `Dev` from a user who does not hold it, and repeats the request
- **THEN** both responses are 200 and `assignments` and `updatedAt` are unchanged

#### Scenario: Remove from an unknown user
- **WHEN** an administrator removes an assignment from a well-formed UUID that matches no user
- **THEN** the response is 404 `application/problem+json`

#### Scenario: Remove with an unknown role
- **WHEN** an administrator removes an assignment naming a well-formed UUID that matches no role, from a user holding `Developer` on `Dev`
- **THEN** the response is 404 `application/problem+json` and the user's `assignments` and `updatedAt` are unchanged

#### Scenario: Remove with an unknown environment
- **WHEN** an administrator removes `Developer` on a well-formed UUID that matches no environment, from a user holding `Developer` on `Dev`
- **THEN** the response is 404 `application/problem+json` and the user's `assignments` and `updatedAt` are unchanged

#### Scenario: The last stored administrator can be removed
- **WHEN** the only user assigned `Admin` has that assignment removed
- **THEN** the response is 200 and a token carrying the bootstrap role value can still create a role with 201

### Requirement: List a user's assignments
The system SHALL return the assignments of one user on `GET /api/v1/users/{userId}/assignments` as a JSON array in the order and shape defined for `assignments` in "User response body", or 404 if the user does not exist.

#### Scenario: Assignments are listed
- **WHEN** a user holds `Tester` on `Test` and `Developer` on `Dev` and a client lists its assignments
- **THEN** the response is 200 with `Developer` on `Dev` first, then `Tester` on `Test`

#### Scenario: Unknown user
- **WHEN** a client lists the assignments of a well-formed UUID that matches no user
- **THEN** the response is 404 `application/problem+json`

### Requirement: Effective rights are the role grants on the assigned environment only
A user's `effectiveGrants` SHALL be, for every assignment, the effective grants of the assigned role (explicit grants plus the grants they imply) that refer to the assigned environment, combined across assignments without duplicates. A grant the role holds on any other environment SHALL NOT be included.

#### Scenario: A role contributes only the assigned environment
- **WHEN** a user is assigned `Developer` on `Dev`
- **THEN** `effectiveGrants` holds exactly `Edit-Flag`, `Manage-Flag`, `View-Environment`, `View-Flag`, `View-Workflow`, and `View-Workspace`, each on `Dev`, and no grant on `Test`, `Stage`, or `Production`

#### Scenario: A role that grants more elsewhere adds nothing elsewhere
- **WHEN** a user is assigned `Manager` on `Dev` only
- **THEN** `effectiveGrants` contains `Manage-Flag` on `Dev` and contains no `Manage-Flag` on `Test`, `Stage`, or `Production`

#### Scenario: Assignments on different environments combine
- **WHEN** a user is assigned `Developer` on `Dev` and `Tester` on `Test`
- **THEN** `effectiveGrants` contains `Manage-Flag` on `Dev` and `Edit-Flag` on `Test`, and contains no `Manage-Flag` on `Test`

#### Scenario: Overlapping assignments do not duplicate grants
- **WHEN** a user is assigned `Developer` on `Dev` and `Tester` on `Dev`
- **THEN** `View-Flag` on `Dev` appears in `effectiveGrants` exactly once

#### Scenario: A change to a role's grants shows in its holders
- **WHEN** a user is assigned `Tester` on `Test` and an administrator then removes `Edit-Flag` on `Test` from `Tester`
- **THEN** retrieving the user shows `effectiveGrants` without `Edit-Flag` on `Test`

### Requirement: Assignments never refer to a missing role or environment
Deleting a role SHALL remove every assignment of that role, direct or through a team, and deleting an environment SHALL remove every assignment on that environment, direct or through a team. A deletion colliding with a concurrent assignment SHALL never produce a 5xx or leave an assignment referring to a missing role or environment.

#### Scenario: Deleting a role removes its assignments
- **WHEN** a user is assigned `Tester` on `Test` and `Developer` on `Dev` and an administrator deletes `Tester`
- **THEN** the delete returns 204 and the user's `assignments` holds exactly `Developer` on `Dev`

#### Scenario: Deleting a role removes its team assignments
- **GIVEN** a user is assigned `Tester` on `Test` through `Payments team`
- **WHEN** an administrator deletes `Tester`
- **THEN** the delete returns 204 and the team of `Payments team` holds no assignment of `Tester`

#### Scenario: Deleting an environment removes its assignments
- **WHEN** a user is assigned `Developer` on an environment used by no workflow and an administrator deletes that environment
- **THEN** the delete returns 204 and the user's `assignments` and `effectiveGrants` hold nothing that refers to it

#### Scenario: Deleting an environment removes its team assignments
- **GIVEN** a user is assigned `Developer` on an environment used by no workflow and no flag through `Payments team`
- **WHEN** an administrator deletes that environment
- **THEN** the delete returns 204 and the team of `Payments team` holds nothing that refers to it

#### Scenario: Assignment collides with role deletion
- **WHEN** one administrator deletes a role while another concurrently assigns it to a user
- **THEN** the delete returns 204, the assignment returns 200 or 404, and afterwards no assignment refers to the role

#### Scenario: Renaming shows the new name
- **WHEN** a user is assigned `Developer` on `Dev` and `Dev` is renamed `Development`
- **THEN** the assignment still refers to the same environment `id`, shows `name` `Development`, and no assignment is added or removed

#### Scenario: Collision ends with the deletion succeeding
- **WHEN** the collision above has finished
- **THEN** the delete returned 204, the add returned 200 or 404, and no response was a 5xx

### Requirement: User API requires a valid token, reads need an administrator or Manage-Workspace, writes an administrator
The User API SHALL require a valid JWT bearer token on every request, as defined by the `api-authentication` capability. GET under `/api/v1/users/**` SHALL need an administrator or `Manage-Workspace` on at least one environment, as defined by "Reading users needs an administrator or Manage-Workspace". POST, PUT, and DELETE SHALL need an administrator. Any other valid token SHALL get 403 `application/problem+json`. The read scenarios in this capability assume an allowed caller.

#### Scenario: Read with a valid unregistered token is forbidden
- **WHEN** a client lists users with a valid token that matches no user
- **THEN** the response is 403 `application/problem+json` and no user is returned

#### Scenario: Manager reads the user list
- **WHEN** a client whose valid token matches a user assigned `Manager` on `Dev` lists users
- **THEN** the response is 200

#### Scenario: Administrator registers a user
- **WHEN** a client with a token carrying the bootstrap role value sends `POST /api/v1/users` with a valid body
- **THEN** the response is 201

#### Scenario: Non-administrator write is forbidden
- **WHEN** a client whose token matches a user assigned only `Developer` on `Dev` sends `POST /api/v1/users` with a valid body, `PUT` on an assignment, and `DELETE /api/v1/users/{userId}`
- **THEN** every response is 403 `application/problem+json` and nothing changes

#### Scenario: Request without a token is rejected
- **WHEN** a client sends `GET /api/v1/users` without an `Authorization` header
- **THEN** the response is 401 `application/problem+json`

### Requirement: User error handling
Every User API error SHALL be `application/problem+json` containing `title`, `status`, `detail`, and `instance`, with no stack trace or exception class name. Malformed JSON, unsupported content type, and an invalid UUID in the path SHALL return 400. Field errors SHALL appear in an `errors` array of `field`, `code`, and `message`.

#### Scenario: Unreadable request is rejected
- **WHEN** an administrator sends malformed JSON or a `text/plain` body to `POST /api/v1/users`
- **THEN** the response is 400 `application/problem+json` with `status` `400` and no stack trace

#### Scenario: Not-found error has no internals
- **WHEN** a client retrieves an unknown user
- **THEN** the response has `status` `404`, `instance` equal to the request path, no `stackTrace` or `trace` properties, and a `detail` free of exception class names
