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
| Auth | None: environment, workflow, workspace and feature flag endpoints are unauthenticated. Spring Security with JWT is PLANNED | environment-api (deferral); workflow-api (no permission check); feature-flag-api (accepted risk, proposal.md) |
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
| API error mapping | `ApiExceptionHandler` only dispatches; `FieldErrors` and `InputErrors` hold field rules; `ProblemFactory` takes the resource label. Request type, not binding name, selects workflow, environment or workspace messages | workflow-api (design.md, API error mapping is split) |
| Shared helpers | `io.featurix.http.ETag`, `io.featurix.common.Identifiers` (UUIDv7), `io.featurix.common.Timestamps.nowMicros(clock)`, used by both services and both controllers. Core exceptions are in `io.featurix.core.exception`; the helpers stay in `io.featurix.common` in featurix-api | workflow-api (design.md, Shared helpers) |
| Environment update re-read | Each optimistic-concurrency retry re-reads the environment row (`Mono.defer`); kept after review, required by a read-counting test | workflow-api (design.md, Environment update re-reads on every retry) |
| Workspace default-workflow lock | Workspace create and update lock the default workflow row (`FOR KEY SHARE`, `lockById`) in the same transaction, before writing the workspace row. A workflow delete waits for that lock, or is refused by the foreign key once a workspace has committed, so no workspace points at a missing workflow. Rejected: a usage check before delete, `SERIALIZABLE`, table or advisory locks | workspace-api (design.md, Workspace save locks its default workflow; workflow delete reacts to the foreign key) |
| Lock order | A path that holds two locks takes the workflow row before the workspace row. Workspace delete and the Global guard take only the workspace row. Deadlock freedom is reasoned from the lock modes; it is not measured, and the concurrency integration tests named in `tasks.md` (5.6, 6.3) are not run by this artifact | workspace-api (design.md, Deadlock reasoning) |
| Global workspace | Protected in `WorkspaceRules` (core) and by the database for every writer: CHECK `ck_workspaces_global_name` and trigger `trg_workspaces_guard_global` (SQLSTATE 23001). The API decides first; a database refusal is not mapped and reaches the 500 handler | workspace-api (design.md, Global is a fixed UUID, guarded in the database) |
| Test harness reset | Fixtures reset with `TRUNCATE workspaces, workflows, environments CASCADE`, because `deleteAll()` is refused by the foreign key and the Global trigger. Only test support uses it | workspace-api (design.md, Test fixtures) |
| Seeded data | Migration seeds the `Standard Release` workflow and the `Global` workspace with fixed ids and timestamp `2026-12-28T00:00:00Z`. The four seeded environments are referenced by that workflow and so cannot be deleted through the existing environment guard | workspace-api (design.md, Seeds; Knock-ons) |
| Core dependencies | `featurix-core` compile dependencies are JSpecify and Jackson 3 (`jackson-databind`), the second added for the feature flag value model. No Spring | feature-flag-api (design.md, D2 Value model and JSONB mapping) |
| Feature flag name uniqueness | Within one workspace's view, each stored name appears once. Owned duplicates are refused by `UNIQUE (workspace_id, name)`; a shared-in clash is refused by a service check under the workspace row locks. Rejected: a visibility table; a check with no locks | feature-flag-api (design.md, D3 Name uniqueness: visible-name rule; F1) |
| Feature flag lock order | Workspace rows `FOR NO KEY UPDATE`, ascending id, taken before any check; then the flag row, guarded by its version; then share rows. No path takes a flag row first. Rejected: `FOR UPDATE` on the flag row first; advisory locks | feature-flag-api (design.md, D4 Concurrency: lock sets, version guard, and the races) |
| Feature flag value storage | Core validates the value and returns compact JSON; persistence stores `jsonb` through the driver's `Json` type with no custom converter; values are not re-validated on read. Gated by PIT-JSON-01 (passed). Rejected: a `String` field with `CAST`; a global `Converter`; a `text` column | feature-flag-api (design.md, D2 Value model and JSONB mapping) |
| Feature flag share write | `DELETE` then one multi-row `INSERT`, in the caller's transaction, after the flag `save`. Two statements, not one, because PostgreSQL checks the keys of inserted rows against the table as it stood before the statement | feature-flag-api (design.md, D5 Schema; D7 step 10) |
| Workspace delete refused by flags | The database refuses the delete (NO ACTION foreign keys from the flag tables); the service maps SQLSTATE 23503 to 409 `workspace-in-use` naming the flags; if none is named, the delete repeats up to 10 times, then a generic 409. Rejected: a usage check before delete | feature-flag-api (design.md, D6 Workspace delete refusal path; F4) |
