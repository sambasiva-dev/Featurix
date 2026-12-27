# featurix-api — Spring WebFlux REST API

Path: `server/featurix-api`. Depends on `featurix-core` and `featurix-persistence`. Entry point
`io.featurix.FeaturixApiApplication`; the only runnable module.

## Interfaces

Contract: `docs/api/featurix.openapi.yaml`.

| Endpoint | Method | Contract | Status |
| :-- | :-- | :-- | :-- |
| `/api/v1/environments` | GET | 200 array ordered by name | live |
| `/api/v1/environments` | POST | 201 with `Location`, `ETag`; 400, 409 | live |
| `/api/v1/environments/{environmentId}` | GET | 200 with `ETag`; 400, 404 | live |
| `/api/v1/environments/{environmentId}` | PUT | Optional `If-Match`; 200 with `ETag`; 400, 404, 409, 412 | live |
| `/api/v1/environments/{environmentId}` | DELETE | Optional `If-Match`; 204; 400, 404, 409 (in use by a workflow), 412 | live |
| `/api/v1/workflows` | GET | 200 array ordered by name, no paging | live |
| `/api/v1/workflows` | POST | 201 with `Location`, `ETag`; 400, 409 | live |
| `/api/v1/workflows/{workflowId}` | GET | 200 with `ETag`; 400, 404 | live |
| `/api/v1/workflows/{workflowId}` | PUT | Optional `If-Match`; 200 with `ETag`; 400, 404, 409, 412 | live |
| `/api/v1/workflows/{workflowId}` | DELETE | Optional `If-Match`; 204; 400, 404, 412 | live |

## Flow

- `EnvironmentController` (HTTP, `ETag`) → `EnvironmentService` (ids, timestamps, `If-Match`) →
  `EnvironmentRepository`. `EnvironmentMapper` converts entity, domain and response records; it is a MapStruct 1.7.0
  interface (Spring component, unmapped target fails the build), injected into the controller and service.
- New ids are UUIDv7 from `Generators.timeBasedEpochGenerator()` (`java-uuid-generator` 5.2.1).
- `If-Match` must be one quoted decimal, otherwise 412 before any lookup.
- Update: read, check `If-Match`, `save`. A lost race gives 412 (404 if gone) with `If-Match`; without it, the
  service re-reads and retries up to 10 times, then raises `ConcurrentEnvironmentUpdateException` (409).
- Delete: `removeById` or `deleteByIdAndVersion`; zero rows leads to an existence check (absent 404, present 412).
- `DuplicateKeyException` becomes `DuplicateEnvironmentNameException` (409) in the service.
- Timestamps are truncated to microseconds.
- `WorkflowController` → `WorkflowService` (sequence, timestamps, `If-Match`, `TransactionalOperator`) → `WorkflowRepository` and `EnvironmentRepository` (`lockAllByIdIn`). `WorkflowMapper` is MapStruct, as for environments.
- Workflow reads (list and get): one statement joins each workflow with its steps and the current names of their environments. The join is inner, which is safe because the foreign key forbids a step without an environment.
- Workflow create and update run in one transaction, so a failed step insert rolls back the workflow row. Update without `If-Match` retries up to 10 times outside the transaction, then 409 `Concurrent update conflict`. Steps are written by `WorkflowStepWriter` in one multi-row insert.
- Environment delete: a foreign-key violation that `WorkflowStepForeignKey` recognises (SQLSTATE 23503, constraint `fk_workflow_steps_environment`) is translated in `EnvironmentService` into `EnvironmentInUseException` (409). The detail names the workflows from `WorkflowService.namesUsingEnvironment`, so the environment feature reads no workflow storage. Other integrity failures reach the 500 handler.
- `If-Match` parsing is shared in `io.featurix.http.IfMatchHeader`; the caller supplies its exception, and `PreconditionFailedException(resource)` names the resource in the 412 text.

## Shared web plumbing (`io.featurix.exception`, `io.featurix.config`)

- `ApiExceptionHandler` (dispatcher only), `FieldErrors` and `InputErrors` (field rules), `ProblemFactory` (resource label), `FieldError`: problem+json with field codes `REQUIRED`,
  `INVALID_LENGTH`, `MAX_LENGTH`, `UNKNOWN_PROPERTY`, `INVALID_FORMAT`, `INVALID_UUID` (`INVALID` fallback).
  Unsupported media type returns 400; other `ResponseStatusException`s keep their status.
- `WebJsonConfiguration`: strict Jackson 3 codecs.
- `ApiExceptionHandler` imports environment and workflow exceptions, so a new feature adds its mappings there. Validation messages are chosen by request type (the bound target, not the binding name), because workflow limits differ from environment limits. Limits come from `WorkflowRules`.
- Shared helpers: `io.featurix.http.ETag` (quoted `ETag`), `io.featurix.common.Identifiers` (UUIDv7), `io.featurix.common.Timestamps.nowMicros(clock)`. Both services and both controllers use them.
- Unhandled errors are logged with `requestId` (`exchange.getRequest().getId()`), method and path.

## Decisions

- Concrete `EnvironmentService`. Rejected: an interface with one implementation, or logic in the controller.
- Concrete `WorkflowService` with an injected `TransactionalOperator`, not `@Transactional`: the class is `final` and cannot be proxied, and the retry order would be hidden. Rejected: one data-modifying CTE (cannot lock then validate), `uuid[]` steps (no foreign key).
- Environment update re-reads on every retry (`Mono.defer`), kept after review: a test counts the reads. Rejected: removing the defer.
