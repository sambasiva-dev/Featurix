# Platform — shared inventory and cross-cutting decisions

## Build and runtime

| Item | Current state |
| :-- | :-- |
| Build | Maven wrapper and parent POM `io.featurix:featurix-parent` at the root; modules under `server/` |
| Stack | Spring Boot 4.2.1, Java release 25, Jackson 3, PostgreSQL 16 |
| Run | `docker compose up -d db`, then `./mvnw -pl server/featurix-api -am spring-boot:run` |
| Database config | `FEATURIX_DB_HOST`, `_PORT`, `_NAME`, `_USER`, `_PASSWORD`; local defaults `localhost:5433`, `featurix` |
| Messaging | None |

## Cross-cutting decisions

| Decision | Choice | Decided by |
| :-- | :-- | :-- |
| Interface style | REST, base `/api/v1`, UUID identifiers | Project convention; first built by environment-api |
| Identifiers | UUIDv7 generated in the application (`java-uuid-generator` 5.2.1), no database default. Rejected: PostgreSQL 18 `uuidv7()`, `pg_uuidv7`, SQL function, Java 26 `UUID.ofEpochMillis` | environment-api |
| Record mapping | MapStruct 1.7.0 (`componentModel=spring`, `unmappedTargetPolicy=ERROR`), annotation processor in `featurix-api`. Rejected: hand-written mapper | environment-api |
| Serialization | JSON, ISO-8601 UTC; unknown properties and coercion into text fields rejected | environment-api |
| Errors | RFC 7807 `application/problem+json` from shared `io.featurix.exception`; no stack traces | environment-api |
| Concurrency | Numeric version as quoted `ETag`; optional `If-Match`; Spring Data `@Version` for updates, version-matched delete | environment-api |
| Data access | R2DBC on request paths; JDBC only for Liquibase at startup, via Boot auto-configuration | environment-api |
| Auth | None: environment and workflow endpoints are unauthenticated. Spring Security with JWT is PLANNED | environment-api (deferral); workflow-api (no permission check) |
| Transport security | Plain HTTP; no TLS configured in the application | Not yet decided |
| Unit tests | JUnit 5 + Mockito, surefire, excludes tag `integration` | environment-api |
| Integration tests | `*IT` tagged `integration`, failsafe, Testcontainers `postgres:16-alpine` | environment-api |
| End-to-end tests | Playwright in `tests/e2e`, against a running API given by `BASE_URL` | environment-api |
| Transactions | Reactive `TransactionalOperator` wraps each workflow create and update; each update attempt is its own transaction and the retry sits outside it. Delete is one statement; steps cascade | workflow-api (design.md, Explicit reactive transaction) |
| Save order and locking | Workflow save locks referenced environments (`FOR KEY SHARE`, `lockAllByIdIn`, ordered by id) until commit, then saves the workflow row (always, so the version advances), then deletes the old steps and inserts the new ones in one batch statement. Rejected: `SERIALIZABLE`, application lock, `@Transactional` | workflow-api (design.md, Lock referenced environments; The workflow row is always written) |
| Deadlock freedom | No wait cycle: environment rename and delete hold no other lock while waiting; a save never waits on an environment it removes. Guarded by a repeated concurrent integration test | workflow-api (design.md, Deadlock reasoning) |
| Workflow integrity | Database enforces `PRIMARY KEY (workflow_id, position)`, `UNIQUE (workflow_id, environment_id)`, FK to environments with `NO ACTION`, name uniqueness on `lower(name COLLATE "C")`, and CHECKs `ck_workflows_name` and `ck_workflows_description` (the `WorkflowRules` name and description rules). The sequence count (2 to 10), gap-free positions and minimum steps are written by the service, not checked by the database | workflow-api (design.md, Database constraints) |
| Environment delete in use | Single delete; a foreign-key violation that `WorkflowStepForeignKey` recognises (SQLSTATE 23503, `fk_workflow_steps_environment`) becomes 409 `Environment in use` naming the workflows from `WorkflowService.namesUsingEnvironment`, repeated at most 10 times if none is found. Other integrity failures reach the 500 handler | workflow-api (design.md, Refuse environment deletion) |
| Workflow reads | One statement reads a workflow's body, its steps and their environment names, so body, names and `ETag` share one snapshot. Names are not versioned, so a rename changes no workflow version or `updatedAt` (BR-15) | workflow-api (design.md, One joined query for workflow reads) |
| If-Match parsing | Shared `io.featurix.http.IfMatchHeader`; the caller supplies its exception. A malformed value gives 412 before any lookup, even for an unknown id. The 412 text names only its resource (`PreconditionFailedException(resource)`) | workflow-api (design.md, Errors, exceptions and If-Match parsing) |
| Error precedence (update) | Body 400, then unknown workflow 404, stale tag 412, unknown or repeated environment 400, duplicate name 409 | workflow-api (design.md, Validation split: Precedence on update) |
| Sequence and name limits | One source, `io.featurix.core.workflow.WorkflowRules` (core): name 5 to 35 characters with the pattern, description up to 255, sequence two to ten. Request annotations, the `Workflow` record and the database checks use it | workflow-api (design.md, Validation split: single source) |
| API error mapping | `ApiExceptionHandler` only dispatches; `FieldErrors` and `InputErrors` hold field rules; `ProblemFactory` takes the resource label. Request type, not binding name, selects workflow or environment messages | workflow-api (design.md, API error mapping is split) |
| Shared helpers | `io.featurix.http.ETag`, `io.featurix.common.Identifiers` (UUIDv7), `io.featurix.common.Timestamps.nowMicros(clock)`, used by both services and both controllers. Core exceptions are in `io.featurix.core.exception`; the helpers stay in `io.featurix.common` in featurix-api | workflow-api (design.md, Shared helpers) |
| Environment update re-read | Each optimistic-concurrency retry re-reads the environment row (`Mono.defer`); kept after review, required by a read-counting test | workflow-api (design.md, Environment update re-reads on every retry) |
