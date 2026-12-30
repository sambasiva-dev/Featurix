# roles Specification

## Purpose

Defines the Role API capability: callers can list, create, retrieve, update, and delete named roles, read the fixed list of responsibilities, and add or remove per-environment grants of those responsibilities, with six seeded roles and a protected Admin role. Stored roles now decide who may change flags, environments and workflows and who administers users and roles, and Manage-Workspace decides workspace writes.

## Requirements

### Requirement: Responsibilities are a fixed read-only list
The system SHALL return exactly eight predefined responsibilities on `GET /api/v1/responsibilities` as a JSON array ordered ascending by `name` ignoring case: `Approve-Propagation`, `Edit-Flag`, `Manage-Flag`, `Manage-Workspace`, `View-Environment`, `View-Flag`, `View-Workflow`, `View-Workspace`. Each element SHALL contain exactly `name` and `implies`. Responsibilities SHALL NOT be creatable, changeable, or deletable through the API.

#### Scenario: The eight responsibilities are listed
- **WHEN** a client sends `GET /api/v1/responsibilities`
- **THEN** the response is 200 with exactly eight elements in the order `Approve-Propagation`, `Edit-Flag`, `Manage-Flag`, `Manage-Workspace`, `View-Environment`, `View-Flag`, `View-Workflow`, `View-Workspace`, each containing exactly `name` and `implies`

#### Scenario: Responsibilities cannot be written
- **WHEN** a client sends `POST /api/v1/responsibilities` with body `{"name":"Delete-Flag"}`
- **THEN** the response is 405 `application/problem+json` and a later list still returns exactly eight elements

### Requirement: Responsibility implications
The `implies` array of a responsibility SHALL hold the names of the other responsibilities it covers. `Manage-Flag` means create, edit, and delete of flags and SHALL imply `Edit-Flag` and `View-Flag`; `Manage-Workspace` means create, edit, and delete of workspaces and SHALL imply `View-Workspace` (there is no separate edit-workspace responsibility); every other responsibility SHALL imply nothing.

#### Scenario: Implications are reported
- **WHEN** a client lists the responsibilities
- **THEN** `Manage-Flag` has `implies` `["Edit-Flag","View-Flag"]` (in that order), `Manage-Workspace` has `["View-Workspace"]`, and the other six have `[]`

### Requirement: Role response body
Every role returned by the API SHALL contain exactly `id` (UUID), `name`, `description`, `grants`, `effectiveGrants`, `createdAt`, and `updatedAt` (ISO-8601 UTC). `grants` SHALL be the explicitly granted responsibilities and `effectiveGrants` the explicit grants plus the grants they imply on the same environment, without duplicates. The version SHALL NOT appear in the body.

#### Scenario: Effective grants include implied grants
- **WHEN** a role's only explicit grant is `Manage-Flag` on `Dev`
- **THEN** `grants` contains exactly one element, `Manage-Flag` on `Dev`, and `effectiveGrants` contains exactly `Edit-Flag` on `Dev`, `Manage-Flag` on `Dev`, and `View-Flag` on `Dev`

#### Scenario: Implied grants do not duplicate explicit ones
- **WHEN** a role has explicit grants `Manage-Flag` and `Edit-Flag` on `Dev`
- **THEN** `effectiveGrants` contains `Edit-Flag` on `Dev` exactly once

#### Scenario: Implication stays within one environment
- **WHEN** a role's only explicit grant is `Manage-Flag` on `Dev`
- **THEN** `effectiveGrants` contains no grant on `Test`, `Stage`, or `Production`

### Requirement: Role grant elements
Each element of `grants` and of `effectiveGrants` SHALL contain exactly `responsibility` and `environment`, where `environment` is an object of exactly `id` and `name` (the environment's current name). Both arrays SHALL be ordered ascending by `responsibility` ignoring case, then by environment `name`.

#### Scenario: Body properties
- **WHEN** a client creates a role and retrieves it
- **THEN** both bodies contain exactly the properties `id`, `name`, `description`, `grants`, `effectiveGrants`, `createdAt`, and `updatedAt`, and every grant contains exactly `responsibility` and `environment`, where `environment` contains exactly `id` and `name`

### Requirement: Create a role
The system SHALL create a role on `POST /api/v1/roles` from a JSON body with `name` and `description` only. On success the response SHALL be 201 with a `Location` header ending `/api/v1/roles/{id}`, an `ETag` header `"1"`, and a body as defined in "Role response body". A request SHALL NOT accept `grants` or `effectiveGrants` as properties.

#### Scenario: Create a role
- **WHEN** a client sends `POST /api/v1/roles` with body `{"name":"Auditor","description":"Reads everything"}` on a system with the four seeded environments
- **THEN** the response is 201 with `ETag` `"1"`, a `Location` ending `/api/v1/roles/{id}`, equal `createdAt` and `updatedAt`, the submitted `name` and `description`, and `grants` holding exactly 16 elements: each of the four default views on `Dev`, `Production`, `Stage`, and `Test`

#### Scenario: Grants cannot be supplied on create
- **WHEN** a client sends a create body that is otherwise valid but also contains `grants`
- **THEN** the response is 400 with an `errors` entry for `grants` and no role is stored

### Requirement: A new role starts with default grants
A new role SHALL start with the default grants `View-Environment`, `View-Flag`, `View-Workflow`, and `View-Workspace` on every environment that exists at creation.

#### Scenario: A new role's effective grants equal its default grants
- **WHEN** a client creates a role
- **THEN** `effectiveGrants` has the same 16 elements as `grants`

### Requirement: Role name rules
`name` SHALL be required, 3 to 35 characters, and contain only the letters `A-Z` and `a-z`, digits `0-9`, and `-`. The name SHALL be stored exactly as submitted. A violation on create or update SHALL return 400 `application/problem+json` with an `errors` entry whose `field` is `name` and whose `code` and `message` are non-empty, changing nothing.

#### Scenario: Boundary lengths are accepted
- **WHEN** a client creates roles named `abc` (3 characters) and a 35-character name of letters, digits, and hyphens
- **THEN** each response is 201 and returns the `name` exactly as submitted

#### Scenario: Hyphens and digits are accepted
- **WHEN** a client creates a role named `QA-Lead-2`
- **THEN** the response is 201 and the `name` is `QA-Lead-2`

#### Scenario: Name that is too short is rejected
- **WHEN** a client creates a role named `ab` (2 characters)
- **THEN** the response is 400 with an `errors` entry for `name` and no role is stored

#### Scenario: Name that is too long is rejected
- **WHEN** a client creates a role with a 36-character `name` of letters
- **THEN** the response is 400 with an `errors` entry for `name` and no role is stored

#### Scenario: Missing, null, or blank name is rejected
- **WHEN** a client creates a role without `name`, with `null`, with `""`, or with `"   "`
- **THEN** each response is 400 with an `errors` entry for `name`

#### Scenario: Disallowed characters are rejected
- **WHEN** a client creates a role named `Team_Lead`, `Team Lead`, `Team.Lead`, or `Équipe`
- **THEN** each response is 400 with an `errors` entry for `name` and no role is stored

#### Scenario: Name is stored as submitted
- **WHEN** a client creates a role named `qa-LEAD`
- **THEN** the response is 201 and the `name` is exactly `qa-LEAD`

### Requirement: Role names are unique ignoring case
No two roles SHALL have names that are equal ignoring letter case. A create or update that would break this SHALL return 409 `application/problem+json` and change nothing. This differs deliberately from environment names, which are unique case-sensitively.

#### Scenario: Name differing only in case is rejected on create
- **WHEN** a role named `Developer` exists and a client creates a role named `DEVELOPER`
- **THEN** the response is 409 and only the original role exists

#### Scenario: Creating a role named Admin in any case is rejected
- **WHEN** a client creates a role named `admin`
- **THEN** the response is 409 and only the seeded `Admin` role exists

#### Scenario: Renaming to another role's name is rejected
- **WHEN** roles `Auditor` and `Reviewer` exist and a client updates `Reviewer` with name `auditor`
- **THEN** the response is 409 and `Reviewer` keeps its name, description, grants, and `ETag`

#### Scenario: A role can change the case of its own name
- **WHEN** a client updates `Auditor` with name `AUDITOR`
- **THEN** the response is 200 with `name` `AUDITOR`

#### Scenario: Concurrent creation of one name
- **WHEN** two clients concurrently create roles named `Canary` and `canary`
- **THEN** exactly one response is 201, the other is 409, and one role with that name exists

### Requirement: Role description rules
`description` SHALL be required, not null, not empty or whitespace-only, at most 255 characters, and stored exactly as submitted. A violation on create or update SHALL return 400 with an `errors` entry whose `field` is `description`, changing nothing.

#### Scenario: Maximum length is accepted
- **WHEN** a client creates a role with a 255-character `description`
- **THEN** the response is 201 and returns that `description` exactly

#### Scenario: Over-long description is rejected
- **WHEN** a client creates a role with a 256-character `description`
- **THEN** the response is 400 with an `errors` entry for `description` and no role is stored

#### Scenario: Missing, null, or blank description is rejected
- **WHEN** a client creates a role without `description`, with `null`, with `""`, or with `"   "`
- **THEN** each response is 400 with an `errors` entry for `description`

### Requirement: Seeded roles exist from the start
The system SHALL provide, when freshly initialized, exactly six roles: `Admin`, `Business-Owner`, `Developer`, `Manager`, `Team-Lead`, and `Tester` (hyphenated to satisfy the role name rules). Each SHALL have a non-blank description (at most 255 characters), `ETag` `"1"`, ISO-8601 UTC timestamps, and a UUID that does not change between retrievals, and SHALL use the same body as any other role.

#### Scenario: A fresh system lists the six roles
- **WHEN** a client lists roles on a freshly initialized system
- **THEN** the response is 200 with exactly six roles in the order `Admin`, `Business-Owner`, `Developer`, `Manager`, `Team-Lead`, `Tester`, each with `ETag` `"1"` when retrieved

#### Scenario: Seeded roles are retrievable by identifier
- **WHEN** a client retrieves the `Developer` role by the `id` from the list
- **THEN** the response is 200 with `name` `Developer` and a non-blank `description`

### Requirement: Seeded role grants
On a freshly initialized system every seeded role SHALL hold `View-Environment`, `View-Flag`, `View-Workflow`, and `View-Workspace` on all four seeded environments (`Dev`, `Test`, `Stage`, `Production`), plus exactly the further explicit grants stated in this and the next two requirements and no others. `Admin` SHALL hold all eight responsibilities on all four environments; `Developer` SHALL also hold `Manage-Flag` on `Dev`.

#### Scenario: Admin holds everything
- **WHEN** a client retrieves `Admin` on a freshly initialized system
- **THEN** `grants` contains exactly 32 elements, every one of the eight responsibilities on each of `Dev`, `Test`, `Stage`, and `Production`

#### Scenario: Developer can manage flags only in Dev
- **WHEN** a client retrieves `Developer` on a freshly initialized system
- **THEN** `grants` contains exactly 17 elements: the four default views on all four environments plus `Manage-Flag` on `Dev`, and `effectiveGrants` contains exactly 18 elements, the same 17 plus `Edit-Flag` on `Dev`

#### Scenario: Every seeded role can view everything
- **WHEN** a client retrieves each of the six seeded roles on a freshly initialized system
- **THEN** each `grants` array contains `View-Environment`, `View-Flag`, `View-Workflow`, and `View-Workspace` on `Dev`, `Test`, `Stage`, and `Production`

#### Scenario: No seeded role holds more than listed
- **WHEN** a client retrieves `Tester` on a freshly initialized system
- **THEN** `grants` contains no `Manage-Flag`, no `Manage-Workspace`, no `Edit-Flag` on `Dev`, `Stage`, or `Production`, and no `Approve-Propagation` outside `Test`

### Requirement: Seeded Tester and Team-Lead grants
In addition to the default views, `Tester` SHALL hold `Edit-Flag` and `Approve-Propagation` on `Test`, and `Team-Lead` SHALL hold `Edit-Flag` and `Approve-Propagation` on `Test` and `Stage`, on a freshly initialized system.

#### Scenario: Tester edits and approves in Test only
- **WHEN** a client retrieves `Tester` on a freshly initialized system
- **THEN** `grants` contains exactly 18 elements: the four default views on all four environments plus `Edit-Flag` on `Test` and `Approve-Propagation` on `Test`

#### Scenario: Team-Lead edits and approves in Test and Stage
- **WHEN** a client retrieves `Team-Lead` on a freshly initialized system
- **THEN** `grants` contains exactly 20 elements: the four default views on all four environments plus `Edit-Flag` and `Approve-Propagation` on each of `Test` and `Stage`

### Requirement: Seeded Manager and Business-Owner grants
In addition to the default views, `Manager` SHALL hold `Manage-Flag`, `Manage-Workspace`, and `Approve-Propagation` on all four environments, and `Business-Owner` SHALL hold `Edit-Flag` and `Approve-Propagation` on `Stage` and `Production`, on a freshly initialized system.

#### Scenario: Manager manages everywhere
- **WHEN** a client retrieves `Manager` on a freshly initialized system
- **THEN** `grants` contains exactly 28 elements: the four default views plus `Manage-Flag`, `Manage-Workspace`, and `Approve-Propagation`, each on all four environments, and `effectiveGrants` contains exactly 32 elements, the same 28 plus `Edit-Flag` on all four environments

#### Scenario: Business-Owner edits and approves in Stage and Production
- **WHEN** a client retrieves `Business-Owner` on a freshly initialized system
- **THEN** `grants` contains exactly 20 elements: the four default views on all four environments plus `Edit-Flag` and `Approve-Propagation` on each of `Stage` and `Production`

### Requirement: List roles
The system SHALL return all roles on `GET /api/v1/roles`, without paging, as a JSON array ordered ascending by name ignoring case, each element having the role body properties.

#### Scenario: Roles are listed by name
- **WHEN** a role `auditor` exists alongside the six seeded roles and a client lists roles
- **THEN** the response is 200 with `Admin`, `auditor`, `Business-Owner`, `Developer`, `Manager`, `Team-Lead`, `Tester`, each with its `grants` and `effectiveGrants`

#### Scenario: Roles list stays six after a rejected create
- **WHEN** a client's create with a 2-character name is rejected with 400 and the roles are then listed
- **THEN** the list has the same six roles as before

### Requirement: Retrieve a role
The system SHALL return one role on `GET /api/v1/roles/{roleId}` with status 200 and its current `ETag`, or 404 if it does not exist.

#### Scenario: Retrieve an existing role
- **WHEN** a client retrieves an existing role
- **THEN** the response is 200 with its `id`, `name`, `description`, `grants`, `effectiveGrants`, timestamps, and quoted version `ETag`

#### Scenario: Unknown role
- **WHEN** a client retrieves an identifier that matches no role
- **THEN** the response is 404 `application/problem+json`

### Requirement: Update a role
The system SHALL replace a role's `name` and `description` on `PUT /api/v1/roles/{roleId}`, returning 200 with the new body and an incremented `ETag`, keeping `createdAt` and setting `updatedAt`. An update SHALL NOT change the role's grants and SHALL NOT accept `grants` or `effectiveGrants` as properties. A missing role SHALL return 404. Seeded roles other than `Admin` SHALL be updatable like any other role.

#### Scenario: Update replaces name and description
- **WHEN** a role `Auditor` with `ETag` `"1"` is updated with name `Reviewer` and description `Reviews flags`
- **THEN** the response is 200 with those values, `ETag` `"2"`, `createdAt` unchanged, and `updatedAt` not earlier than before

#### Scenario: Update leaves grants unchanged
- **WHEN** a role holding 16 grants is updated with a new name and description
- **THEN** the response is 200 and `grants` still holds the same 16 elements

#### Scenario: A seeded role other than Admin can be renamed
- **WHEN** a client updates `Tester` with name `QA-Engineer` and a valid description
- **THEN** the response is 200 with `name` `QA-Engineer` and the `grants` it had before

#### Scenario: A rejected update changes nothing
- **WHEN** an update carries a 2-character name
- **THEN** the response is 400 and the role keeps its previous name, description, grants, and `ETag`

#### Scenario: Update of an unknown role
- **WHEN** a client sends a valid update for an identifier that matches no role
- **THEN** the response is 404 `application/problem+json`

### Requirement: Delete a role
The system SHALL delete a role on `DELETE /api/v1/roles/{roleId}` with a 204 empty response, removing the role together with its grants, or return 404 if it does not exist. Seeded roles other than `Admin` SHALL be deletable like any other role.

#### Scenario: Delete an existing role
- **WHEN** a client deletes the role `Auditor`
- **THEN** the response is 204 with an empty body and retrieving it returns 404

#### Scenario: A seeded role other than Admin can be deleted
- **WHEN** a client deletes `Business-Owner`
- **THEN** the response is 204 and a later list holds five roles

#### Scenario: Delete of an unknown role
- **WHEN** a client deletes an identifier that matches no role
- **THEN** the response is 404 `application/problem+json`

### Requirement: Admin cannot be renamed or deleted
The system SHALL NOT delete the `Admin` role. A delete of `Admin` SHALL return 409 `application/problem+json` whose `detail` states that Admin cannot be deleted, and change nothing. An update of `Admin` whose `name` is not exactly `Admin` (including a change of letter case only) SHALL return 409 whose `detail` states that the name of Admin cannot be changed, and change nothing; an update that keeps the name `Admin` and changes the description SHALL be accepted.

#### Scenario: Delete Admin
- **WHEN** a client deletes the `Admin` role
- **THEN** the response is 409 `application/problem+json` and `Admin` still exists with the same grants and `ETag`

#### Scenario: Rename Admin
- **WHEN** a client updates `Admin` with name `Administrator`
- **THEN** the response is 409 and `Admin` keeps its name, description, grants, and `ETag`

#### Scenario: Changing only the case of Admin's name is refused
- **WHEN** a client updates `Admin` with name `ADMIN`
- **THEN** the response is 409 and the name is still `Admin`

#### Scenario: Admin's description can change
- **WHEN** a client updates `Admin` with name `Admin` and description `Full access`
- **THEN** the response is 200 with `description` `Full access`, `ETag` `"2"`, and the 32 grants it had before

### Requirement: Admin cannot lose grants
The system SHALL refuse every request to remove a grant from the `Admin` role with 409 `application/problem+json` whose `detail` states that Admin cannot lose grants, whether or not the grant is held, and change nothing.

#### Scenario: Remove a grant from Admin
- **WHEN** a client removes `Manage-Flag` on `Dev` from `Admin`
- **THEN** the response is 409 and `Admin` still holds its 32 grants with the same `ETag`

#### Scenario: Remove a grant Admin does not hold
- **WHEN** a client removes a grant from `Admin` for an environment created after initialization on which `Admin` holds nothing
- **THEN** the response is 409, not 200

### Requirement: Add a grant to a role
The system SHALL add one grant on `PUT /api/v1/roles/{roleId}/grants/{responsibility}/environments/{environmentId}` (no request body; `{responsibility}` matched exactly, case-sensitive) and respond 200 with the role body, incrementing `ETag` and setting `updatedAt` when a new grant is added. An unknown role, responsibility, or environment SHALL return 404 `application/problem+json`; a malformed UUID in the path SHALL return 400.

#### Scenario: Add a grant
- **WHEN** `Tester` has `ETag` `"1"` and a client adds `Edit-Flag` on `Dev` to it
- **THEN** the response is 200 and `grants` contains `Edit-Flag` on `Dev` in addition to its previous 18 elements, and `ETag` is `"2"`

#### Scenario: Add to an unknown role
- **WHEN** a client adds a grant to an identifier that matches no role
- **THEN** the response is 404 `application/problem+json`

#### Scenario: Add an unknown responsibility
- **WHEN** a client sends `PUT /api/v1/roles/{roleId}/grants/Delete-Flag/environments/{environmentId}` for an existing role and environment
- **THEN** the response is 404 `application/problem+json` and the role's `grants` and `ETag` are unchanged

#### Scenario: Responsibility names are case-sensitive
- **WHEN** a client sends `PUT /api/v1/roles/{roleId}/grants/manage-flag/environments/{environmentId}`
- **THEN** the response is 404 and the role's `grants` are unchanged

#### Scenario: Add on an unknown environment
- **WHEN** a client adds `Edit-Flag` on a well-formed UUID that matches no environment
- **THEN** the response is 404 `application/problem+json` and the role's `grants` and `ETag` are unchanged

#### Scenario: Malformed identifier in the path
- **WHEN** a client sends `PUT /api/v1/roles/not-a-uuid/grants/Edit-Flag/environments/{environmentId}`
- **THEN** the response is 400 `application/problem+json`

### Requirement: Adding an existing grant is idempotent
Adding a grant the role already holds explicitly SHALL succeed with 200, change nothing, and leave `ETag` and `updatedAt` unchanged. Adding a responsibility that is already implied SHALL record it as an explicit grant.

#### Scenario: Adding the same grant twice is idempotent
- **WHEN** a client adds `Edit-Flag` on `Dev` to `Tester` and then repeats the same request
- **THEN** both responses are 200, `grants` contains `Edit-Flag` on `Dev` exactly once, and the `ETag` after the second request equals the `ETag` after the first

#### Scenario: Adding an implied grant records it explicitly
- **WHEN** `Developer` holds `Manage-Flag` on `Dev` and a client adds `Edit-Flag` on `Dev` to it
- **THEN** the response is 200, `grants` contains `Edit-Flag` on `Dev`, and `effectiveGrants` is unchanged

#### Scenario: Add a grant to Admin is accepted
- **WHEN** a client adds `Manage-Flag` on `Dev` to `Admin`, which already holds it
- **THEN** the response is 200 and `Admin` is unchanged

### Requirement: Remove a grant from a role
The system SHALL remove one grant on `DELETE /api/v1/roles/{roleId}/grants/{responsibility}/environments/{environmentId}`, with the same path rules as adding a grant, and respond 200 with the role body. Removing a held grant SHALL increment `ETag` and set `updatedAt`. Removal from `Admin` is governed by "Admin cannot lose grants". An unknown role, responsibility, or environment SHALL return 404.

#### Scenario: Remove a grant
- **WHEN** `Developer` has `ETag` `"1"` and a client removes `Manage-Flag` on `Dev` from it
- **THEN** the response is 200, `grants` holds the 16 default views only, `effectiveGrants` holds the same 16, and `ETag` is `"2"`

#### Scenario: Removing a default view is allowed
- **WHEN** a client removes `View-Workflow` on `Production` from `Tester`
- **THEN** the response is 200 and `grants` no longer contains `View-Workflow` on `Production`

#### Scenario: Remove from an unknown role
- **WHEN** a client removes a grant from an identifier that matches no role
- **THEN** the response is 404 `application/problem+json`

#### Scenario: Remove an unknown responsibility
- **WHEN** a client sends `DELETE /api/v1/roles/{roleId}/grants/Delete-Flag/environments/{environmentId}`
- **THEN** the response is 404 and the role's `grants` and `ETag` are unchanged

#### Scenario: Remove on an unknown environment
- **WHEN** a client removes `Edit-Flag` on a well-formed UUID that matches no environment
- **THEN** the response is 404

### Requirement: Removing a grant is idempotent and isolated
Removing a grant the role does not hold explicitly SHALL succeed with 200, change nothing, and leave `ETag` and `updatedAt` unchanged. Removing a responsibility SHALL NOT remove other explicit grants, including ones it implies.

#### Scenario: Removing the same grant twice is idempotent
- **WHEN** a client removes `Manage-Flag` on `Dev` from `Developer` and then repeats the request
- **THEN** both responses are 200 and the `ETag` after the second equals the `ETag` after the first

#### Scenario: Removing a manage grant keeps explicit implied grants
- **WHEN** a role holds explicit `Manage-Flag` and `Edit-Flag` on `Dev` and a client removes `Manage-Flag` on `Dev`
- **THEN** the response is 200 and `grants` still contains `Edit-Flag` on `Dev`

### Requirement: Grants are bound to the environment identifier
A grant SHALL refer to its environment by identifier, not by name. Renaming an environment SHALL NOT change, add, or remove any grant, and every grant that refers to it SHALL show the new name. The seeded grants on `Dev` SHALL stay attached to the seeded `Dev` environment after it is renamed. Neither a rename nor the removal of grants by deleting an environment SHALL change a role's `ETag` or `updatedAt`.

#### Scenario: Renaming an environment keeps grants
- **WHEN** the seeded environment `Dev` is renamed `Development` and a client retrieves `Developer`
- **THEN** `grants` holds the same 17 elements, `Manage-Flag` is on the environment whose `id` is unchanged and whose `name` is `Development`, and no grant refers to a name `Dev`

#### Scenario: A rename does not change the role's version
- **WHEN** an environment used by grants of a role with `ETag` `"1"` is renamed and the role is retrieved
- **THEN** its `ETag` is still `"1"` and `updatedAt` is unchanged

#### Scenario: A new environment named Dev gets no seeded grants
- **WHEN** the seeded `Dev` is renamed `Development` and a client creates a new environment named `Dev`
- **THEN** `Developer`'s `Manage-Flag` is still on `Development` and no role holds any grant on the new `Dev`

### Requirement: Role changes are safe against concurrent environment deletion
A grant addition colliding with the deletion of the environment it names SHALL never produce a 5xx or leave a grant referring to a missing environment. Each collision SHALL end with the deletion succeeding and the grant either removed with it or never added (404 for the add).

#### Scenario: Grant addition collides with environment deletion
- **WHEN** a client deletes an environment used by no workflow while another concurrently adds a grant on it to a role
- **THEN** the delete returns 204 and the add returns either 200 or 404, and afterwards no role holds a grant on that environment

#### Scenario: No grant is left pointing at a missing environment
- **WHEN** the collision above has finished and a client lists roles
- **THEN** every `environment.id` in every `grants` and `effectiveGrants` array can be retrieved from `/api/v1/environments`

### Requirement: Role optimistic concurrency
The system SHALL keep a numeric version per role, exposed as a quoted-decimal `ETag` and omitted from the body, incremented by every update and by every grant addition or removal that changes the grants. Update, delete, grant addition, and grant removal SHALL accept an optional `If-Match`, proceed when it is omitted or matches, and otherwise return 412 `application/problem+json` without changing state.

#### Scenario: Matching If-Match
- **WHEN** a role with `ETag` `"1"` is updated with `If-Match: "1"`
- **THEN** the response is 200 with `ETag` `"2"`

#### Scenario: Stale If-Match on update
- **WHEN** a role with `ETag` `"2"` is updated with `If-Match: "1"`
- **THEN** the response is 412 and the name, description, grants, and `ETag` are unchanged

#### Scenario: Stale If-Match on delete
- **WHEN** a role with `ETag` `"2"` is deleted with `If-Match: "1"`
- **THEN** the response is 412 and the role still exists

#### Scenario: Stale If-Match on grant addition
- **WHEN** a role with `ETag` `"2"` has a grant added with `If-Match: "1"`
- **THEN** the response is 412 and the role's `grants` and `ETag` are unchanged

#### Scenario: Stale If-Match on grant removal
- **WHEN** a role with `ETag` `"2"` has a grant removed with `If-Match: "1"`
- **THEN** the response is 412 and the role's `grants` and `ETag` are unchanged

#### Scenario: Stale If-Match on Admin
- **WHEN** `Admin` has `ETag` `"2"` and is deleted with `If-Match: "1"`
- **THEN** the response is 412 and `Admin` still exists

### Requirement: Role update retries are bounded
An update without `If-Match` that still conflicts after 10 retries SHALL return 409 with `title` `Concurrent update conflict` without applying the change.

#### Scenario: Retries are exhausted
- **WHEN** concurrent changes defeat an update without `If-Match` on the initial attempt and all 10 retries
- **THEN** the response is 409 with `title` `Concurrent update conflict` and the change is not applied

### Requirement: Role error precedence
When an update has several faults, only the first in this order SHALL be reported: invalid body (400), unknown role (404), stale `If-Match` (412), changed name of Admin (409), name taken by another role (409). When a delete has several faults, only the first in this order SHALL be reported: unknown role (404), stale `If-Match` (412), Admin (409).

#### Scenario: Invalid body is reported before an unknown role
- **WHEN** an update with a 2-character `name` targets an identifier that matches no role
- **THEN** the response is 400 with an `errors` entry for `name`

#### Scenario: Stale tag is reported before a locked Admin name
- **WHEN** `Admin` with `ETag` `"2"` is updated with name `Administrator` and `If-Match: "1"`
- **THEN** the response is 412

#### Scenario: Locked Admin name is reported before a duplicate name
- **WHEN** Admin is updated with the name `Developer`
- **THEN** the response is 409 whose `detail` states that the name of Admin cannot be changed

#### Scenario: Unknown role is reported before a stale tag on delete
- **WHEN** a client deletes an identifier that matches no role with `If-Match: "1"`
- **THEN** the response is 404

### Requirement: Role grant removal error precedence
When a grant removal has several faults, only the first in this order SHALL be reported: malformed path identifier (400), unknown role (404), unknown responsibility (404), unknown environment (404), stale `If-Match` (412), Admin (409).

#### Scenario: Stale tag is reported before Admin protection on grant removal
- **WHEN** `Admin` with `ETag` `"1"` has a grant removed with `If-Match: "2"`
- **THEN** the response is 412

### Requirement: Role request size limit
A role request body SHALL be limited to 256 KB. A larger body SHALL get a 4xx, never a 5xx, and change nothing.

#### Scenario: Oversized request body is rejected
- **WHEN** a client sends a role create request whose body is larger than 256 KB
- **THEN** the response is a 4xx `application/problem+json`, not a 5xx, and nothing is stored

### Requirement: Role error and malformed request handling
Every role API error SHALL be `application/problem+json` containing `title`, `status`, `detail`, and `instance`, with no stack trace or exception class name. Malformed JSON, unknown properties, unsupported content type, and an invalid UUID in the path SHALL return 400. Field errors SHALL appear in an `errors` array of `field`, `code`, and `message`.

#### Scenario: Unknown property is rejected
- **WHEN** a create body is otherwise valid but also contains `color`
- **THEN** the response is 400 with an `errors` entry for `color` and nothing is stored

#### Scenario: Unreadable request is rejected
- **WHEN** a client sends malformed JSON, a `text/plain` body, or `GET /api/v1/roles/not-a-uuid`
- **THEN** the response is 400 `application/problem+json` with `status` `400` and no stack trace

#### Scenario: Not-found error has no internals
- **WHEN** a client retrieves an unknown role
- **THEN** the response has `status` `404`, `instance` equal to the request path, no `stackTrace` or `trace` properties, and a `detail` free of exception class names

### Requirement: Role API requires a valid token, role writes require an administrator, and stored roles decide other writes
The Role API SHALL require a valid JWT bearer token on every request, as defined by the `api-authentication` capability. GET on roles and responsibilities SHALL need only a valid token. POST, PUT, and DELETE under `/api/v1/roles/**`, including grants, SHALL require an administrator as defined by `api-authentication`, else 403. Stored roles decide feature flag, environment, workflow, and workspace writes through user assignments, and feature flag writes also through team assignments, as defined by `api-authentication` and `workspace-teams`: `Manage-Workspace` held directly decides workspace writes and team writes (held through a team it grants nothing), and no role restricts a read other than of users and teams.

#### Scenario: Read with a valid token succeeds
- **WHEN** a client lists roles with a valid token that has no roles
- **THEN** the response is 200

#### Scenario: Admin write succeeds
- **WHEN** a client creates a valid role with a valid token whose `roles` claim contains `featurix-admin` (the bootstrap role value)
- **THEN** the response is 201

#### Scenario: Stored administrator write succeeds
- **WHEN** a client whose valid token matches a user assigned `Admin` on `Dev` creates a valid role
- **THEN** the response is 201

#### Scenario: Non-admin write is forbidden
- **WHEN** a client creates a valid role with a valid token that is not the bootstrap token and matches no user assigned `Admin`
- **THEN** the response is 403 `application/problem+json` and no role is created

#### Scenario: Read without a token is rejected
- **WHEN** a client lists roles without an `Authorization` header
- **THEN** the response is 401 `application/problem+json`

#### Scenario: Write without a token is rejected
- **WHEN** a client creates a valid role without an `Authorization` header
- **THEN** the response is 401 `application/problem+json` and no role is created

#### Scenario: Roles restrict workspace writes but not reads
- **GIVEN** a valid token that is not the bootstrap token and matches a user assigned only `Developer` on `Dev`
- **WHEN** the client lists feature flags and creates a valid workspace
- **THEN** the responses are 200 and 403, and no workspace is created; the same user's environment delete also gets 403

#### Scenario: Manage-Workspace in a stored role allows workspace writes
- **GIVEN** a valid token that matches a user assigned `Manager` on `Dev`, which holds `Manage-Workspace`
- **WHEN** the client creates a valid workspace
- **THEN** the response is 201

#### Scenario: Removing Manage-Workspace from a role removes the workspace write
- **GIVEN** a user is assigned `Manager` on `Dev` and an administrator removes `Manage-Workspace` on `Dev` from `Manager`
- **WHEN** the user's client creates a valid workspace
- **THEN** the response is 403 and no workspace is created

#### Scenario: Deleting an environment without a token is rejected
- **WHEN** a client deletes an unused environment without an `Authorization` header
- **THEN** the response is 401 and the environment still exists
