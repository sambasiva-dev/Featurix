# Changelog

All notable changes to Featurix are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Added

- Workspace teams: every workspace has one team of (user, role, environment) assignments, read with `GET /api/v1/workspaces/{id}/team` and changed with `PUT`/`DELETE /api/v1/workspaces/{id}/team/assignments/{userId}/{roleId}/environments/{environmentId}`. A team assignment grants flag rights (`Manage-Flag` to create, `Edit-Flag` to update) on that workspace's flags only (a team exists only to manage feature flags on specific environments; writing a team needs an administrator or a direct `Manage-Workspace`); the `Admin` role cannot be assigned through a team (`409`). Migration 008 adds `workspace_team_assignments`.
- Project documentation: README, Apache-2.0 license, contributing guide, code of conduct, and security policy.
- GitHub issue and pull request templates.
- OpenAPI 3.0 specification for the Environments API (`docs/api/featurix.openapi.yaml`).
- OpenSpec SDLC workflow setup with project configuration, engineering standards, agent roles, and living specification/design ledgers.
- Environment CRUD REST API under `/api/v1/environments` to create, list, read, update, and delete environments, with validation, unique case-sensitive names, and RFC 7807 error responses.
- Optimistic concurrency for environments: responses carry an `ETag`, and updates and deletes accept an optional `If-Match` header (`412` when stale).
- PostgreSQL persistence with a Liquibase migration that seeds the `Dev`, `Test`, `Stage`, and `Production` environments.
- Maven multi-module build (`featurix-core`, `featurix-persistence`, `featurix-api`) with a Maven wrapper and unit and integration tests.
- Workflow REST API under `/api/v1/workflows` to define, list, read, change, and remove named, ordered sequences of existing environments (two to ten, no repeats), with unique case-insensitive names, `ETag`/`If-Match` concurrency, and RFC 7807 error responses.
- Environment removal is refused with `409 Conflict` while a workflow still includes the environment; the response names those workflows.
- PostgreSQL migration `002-create-workflows` adding the `workflows` and `workflow_steps` tables, with database checks for the workflow name and description rules.
- Feature flag REST API under `/api/v1/features` to create, list, read, and update feature flags, with `ETag`/`If-Match` concurrency and RFC 7807 error responses. Flags have a name, description, owning workspace, optional shared workspaces (up to 50), a type (`BOOLEAN`, `ROLE-BASED`, `USER-BASED`, `JWT-CLAIM`, `HTTP-HEADER`, `REQUEST-BODY`, `SCHEDULED`), a typed JSON value, and a status that defaults to `false`.
- Feature flag names are stored in uppercase and are unique within each workspace, counting both owned and shared flags.
- Workspace list filter on feature flags: the `workspaceName` query parameter defaults to `Global`.
- PostgreSQL migrations `008-create-feature-flags` and `009-create-feature-flag-shares` adding the `feature_flags` table (JSONB `value`) and the `feature_flag_shares` join table.
- Role REST API under `/api/v1/roles` to create, list, read, update, and delete roles, with unique case-insensitive names (3 to 35 letters, digits, or hyphens), a required description (up to 255 characters), `ETag`/`If-Match` concurrency, and RFC 7807 error responses.
- Fixed list of eight responsibilities (View-Flag, Edit-Flag, Manage-Flag, View-Environment, View-Workflow, View-Workspace, Manage-Workspace, Approve-Propagation), read from `GET /api/v1/responsibilities`.
- Per-environment grants: `PUT` and `DELETE /api/v1/roles/{roleId}/grants/{responsibility}/environments/{environmentId}` add or remove one responsibility on one environment, idempotently. Role responses report both the stored `grants` and the `effectiveGrants`, where Manage-Flag also covers Edit-Flag and View-Flag, and Manage-Workspace also covers View-Workspace.
- Six seeded roles: Admin, Developer, Tester, Team-Lead, Manager, and Business-Owner, each with the four view responsibilities on every environment plus their own grants. The Admin role cannot be renamed or deleted and cannot lose grants.
- PostgreSQL migration `005-create-roles` adding the `roles` and `role_grants` tables, seeded roles and grants, and an Admin guard on the `roles` table.
- Role definitions are not enforced yet: the role endpoints and all other endpoints remain unauthenticated.
- JWT authentication on the API: every `/api/v1` route needs a bearer token whose signature, issuer, expiry (60 seconds leeway), audience and tenant id are valid. Callers can be the UI or other systems (client-credentials tokens work the same way). Failures return `401` (missing or invalid token) or `403` (valid token without the required role) as RFC 7807 problem responses.
- Role writes (`POST`, `PUT` and `DELETE` under `/api/v1/roles`, including grants) require the `featurix-admin` role in the token's `roles` claim; every other call needs only a valid token.
- `GET /actuator/health` returns `{"status":"UP"}` without a token; no other actuator endpoint is exposed.
- Security settings `featurix.security.*` (issuer, audience, tenant id, optional JWKS URI, claim names). The API refuses to start without an issuer, audience and tenant id, and there is no setting that turns authentication off.
- `docker compose up --build` now also starts the API and a mock OAuth2 server (`mock-oauth2-server`) for local development, integration tests and end-to-end tests, with a new `Dockerfile`.
- User registry and per-environment role assignments under `/api/v1/users`: administrators register users, assign roles on an environment, and read users with their effective grants. `GET /api/v1/users/**` needs an administrator or `Manage-Workspace`.
- Stored roles now decide who may write. Flag create needs `Manage-Flag` and update needs `Edit-Flag` or `Manage-Flag` on the flag's environment; role, user, assignment, environment and workflow writes are administrator-only; workspace writes stay open. A token carrying the configurable bootstrap role (default `featurix-admin`) always acts as an administrator.
- Required setting `featurix.security.identity-claim` (`FEATURIX_SECURITY_IDENTITY_CLAIM`) names the claim that identifies a user.
- Feature flags live in one environment: `environmentId` is required, immutable, and shown as `environment {id, name}`. Flag names are unique per workspace and environment. Deleting an environment that flags use returns `409` naming them.
- Migrations `006` and `007` add the `users` and assignment tables and `feature_flags.environment_id` (existing flags are placed in `Dev`).

### Changed

- **Breaking:** workspace writes now need a grant: creating, editing and deleting a workspace, and every write to a workspace team, need an administrator or a direct `Manage-Workspace`; a `Manage-Workspace` held through a workspace team grants nothing. Callers that wrote workspaces with an unprivileged token now get `403`. Moving a flag to another workspace also needs a write right in the target workspace, and a team-only caller with an unusable update body now gets `403` instead of `400`.
- **Breaking:** creating or updating a feature flag now requires `environmentId`, flag responses carry `environment`, and writes return `403` for a valid token without the grant (flags, roles, environments, workflows). The API refuses to start without the identity claim setting.
- README technology badges updated to Java 25+ and Spring Boot 4.2+.
- OpenAPI 3.0 specification: documents the workflow endpoints, the `409` on environment removal, and the workflow schemas. Adds `security: []` at the root to state that the API needs no authentication, so the linter reports no errors.
- OpenAPI 3.0 specification: removed root `security`, `components.securitySchemes.bearerAuth` (and empty `securitySchemes`), the `info.description` JWT bearer sentence, and all `401`/`403` response entries on environment operations (`/api/v1/environments` and `/api/v1/environments/{environmentId}`), leaving paths, schemas, parameters, headers, and other statuses unchanged.
- Workspace removal is refused with `409 Conflict` (`workspace-in-use`) while a feature flag is owned by the workspace or shared with it; the response names those flags.
- OpenAPI 3.0 specification: documents the feature flag endpoints and the `409` on workspace removal.
- Environment removal now also removes the role grants that refer to the environment. Removal is still refused with `409 Conflict` while a workflow includes the environment.
- OpenAPI 3.0 specification: documents the role, responsibility, and grant endpoints, and corrects the oversize-body response to `413`.
- **Breaking:** requests to `/api/v1` without a valid bearer token now return `401`; this replaces the earlier unauthenticated access to the environment, workflow, workspace, feature flag and role endpoints. Stored roles and grants are still not consulted: access depends only on the token.
- OpenAPI 3.0 specification: adds the bearer security scheme, `401` and `403` responses and the health endpoint.

