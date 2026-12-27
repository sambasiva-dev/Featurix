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

### Changed

- README technology badges updated to Java 25+ and Spring Boot 4.2+.
- OpenAPI 3.0 specification: removed root `security`, `components.securitySchemes.bearerAuth` (and empty `securitySchemes`), the `info.description` JWT bearer sentence, and all `401`/`403` response entries on environment operations (`/api/v1/environments` and `/api/v1/environments/{environmentId}`), leaving paths, schemas, parameters, headers, and other statuses unchanged.
