# Spec Delta

## RENAMED Requirements

- FROM: `### Requirement: Environment API requires a valid token`
- TO: `### Requirement: Environment API requires a valid token and writes need an administrator`

## MODIFIED Requirements

### Requirement: Environment API requires a valid token and writes need an administrator
The Environment API SHALL require a valid JWT bearer token on every request, as defined by the `api-authentication` capability. Any valid token SHALL be allowed to read environments. POST, PUT, and DELETE SHALL need an administrator as defined by "Environment writes need an administrator" in `api-authentication`, else 403 `application/problem+json` with nothing changed.

#### Scenario: Read with a valid token succeeds
- **WHEN** a client sends `GET /api/v1/environments` with a valid token that has no roles
- **THEN** the response is 200

#### Scenario: Write with a valid token succeeds
- **WHEN** a client sends `POST /api/v1/environments` with a valid body and a valid token that has no roles claim but matches a user assigned `Admin` on `Dev`
- **THEN** the response is 201

#### Scenario: Write with a valid token and no stored grant is forbidden
- **WHEN** a client sends `POST /api/v1/environments` with a valid body and a valid token that has no roles and matches no user
- **THEN** the response is 403 `application/problem+json` and no environment is created

#### Scenario: Read without a token is rejected
- **WHEN** a client sends `GET /api/v1/environments` without an `Authorization` header
- **THEN** the response is 401 `application/problem+json`

#### Scenario: Write without a token is rejected and stores nothing
- **WHEN** a client sends `POST /api/v1/environments` with a valid body and without an `Authorization` header
- **THEN** the response is 401 `application/problem+json` and no environment is created

#### Scenario: Expired token is rejected
- **WHEN** a client sends `GET /api/v1/environments` with a token that expired 120 seconds ago
- **THEN** the response is 401

## ADDED Requirements

### Requirement: An environment used by a feature flag is not deleted
If an environment is used by any feature flag, the system SHALL NOT delete it and SHALL return 409 `application/problem+json` whose `detail` names every feature flag using it as `NAME (Workspace)`, its stored name and its owning workspace's current name, and every workflow using it if there are any. A stale `If-Match` SHALL still return 412. Nothing SHALL change on a refusal.

#### Scenario: Delete of an environment used by flags is refused
- **WHEN** feature flags `PAYMENTS-API` owned by `Payments team` and `PAYMENTS-API` owned by `Search team` are in `Sandbox`, no workflow uses it, and an administrator deletes `Sandbox`
- **THEN** the response is 409 `application/problem+json` whose `detail` contains `PAYMENTS-API (Payments team)` and `PAYMENTS-API (Search team)`, and `Sandbox` and both flags are unchanged

#### Scenario: Delete refusal keeps role grants and user assignments
- **WHEN** a feature flag is in `Sandbox`, `Tester` holds `View-Flag` on it, a user is assigned `Tester` on it, and an administrator deletes `Sandbox`
- **THEN** the response is 409 and the grant and the assignment still exist

#### Scenario: Stale If-Match on an environment used by a flag
- **WHEN** an environment used by a feature flag has `ETag` `"2"` and is deleted with `If-Match: "1"`
- **THEN** the response is 412 and the environment still exists

#### Scenario: An environment with no flags can be deleted
- **WHEN** `Sandbox` holds no feature flag, no workflow uses it, and an administrator deletes it
- **THEN** the response is 204
