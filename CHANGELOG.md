# Changelog

All notable changes to Featurix are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Added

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

### Changed

- README technology badges updated to Java 25+ and Spring Boot 4.2+.
- OpenAPI 3.0 specification: documents the workflow endpoints, the `409` on environment removal, and the workflow schemas. Adds `security: []` at the root to state that the API needs no authentication, so the linter reports no errors.
- OpenAPI 3.0 specification: removed root `security`, `components.securitySchemes.bearerAuth` (and empty `securitySchemes`), the `info.description` JWT bearer sentence, and all `401`/`403` response entries on environment operations (`/api/v1/environments` and `/api/v1/environments/{environmentId}`), leaving paths, schemas, parameters, headers, and other statuses unchanged.
- Workspace removal is refused with `409 Conflict` (`workspace-in-use`) while a feature flag is owned by the workspace or shared with it; the response names those flags.
- OpenAPI 3.0 specification: documents the feature flag endpoints and the `409` on workspace removal.

