# Spec Delta

## MODIFIED Requirements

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
