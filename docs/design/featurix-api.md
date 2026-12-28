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
| `/api/v1/workflows/{workflowId}` | DELETE | Optional `If-Match`; 204; 400, 404, 409 (`workflow-in-use` while a workspace uses it as default; concurrent update conflict), 412 | live |
| `/api/v1/workspaces` | GET | 200 array ordered by name ignoring case, no paging | live |
| `/api/v1/workspaces` | POST | 201 with `Location`, `ETag`; 400 (incl. `UNKNOWN_WORKFLOW`), 409 (reserved name, duplicate) | live |
| `/api/v1/workspaces/{workspaceId}` | GET | 200 with `ETag`; 400, 404 | live |
| `/api/v1/workspaces/{workspaceId}` | PUT | Optional `If-Match`; 200 with `ETag`; 400, 404, 409 (Global name locked, reserved, duplicate, concurrent update), 412 | live |
| `/api/v1/workspaces/{workspaceId}` | DELETE | Optional `If-Match`; 204; 400, 404, 409 (Global), 412 | live |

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
- `WorkspaceController` (HTTP, `ETag`) → `WorkspaceService` (precedence, transaction, retry, Global rule) →
  `WorkspaceRepository` and `WorkflowRepository.lockById`. Create and update run in one transaction and lock the default
  workflow (`FOR KEY SHARE`) before writing the workspace row. An unknown default workflow is 400 `UNKNOWN_WORKFLOW`; the
  reserved name `Global` in any ASCII case is 409, checked after the lock.
- Workspace update order: malformed `If-Match` (412), find (404), `If-Match` mismatch (412), lock workflow (400), Global
  name locked (409), reserved name for another workspace (409), save (duplicate 409). Without `If-Match`, a lost race
  repeats the attempt, each in its own transaction, up to 10 retries after the first attempt (11 transactions), then 409
  `Concurrent update conflict` naming no workspace.
- Workspace reads (list and get) join `workflows` in one statement for the current default name, so a workflow rename
  changes no workspace row, `ETag` or `updatedAt`.
- Workspace delete: a Global delete is refused after the find and `If-Match` checks, and no `DELETE` is issued for it.
  Any other delete is one statement; zero rows give 404 or 412 through `missingOrStale`. A workspace delete never touches
  its workflow.
- Workflow delete: one `DELETE`. A foreign-key violation that `WorkspaceDefaultWorkflowForeignKey` recognises
  (`fk_workspaces_default_workflow`) is translated through `WorkspaceService.namesUsingWorkflow` into
  `WorkflowInUseException` (409, naming every workspace). If no workspace is found any more, the delete repeats up to 10
  retries (11 attempts), then 409 `Concurrent update conflict`. Other integrity failures reach the 500 handler. The
  workflow feature reads no workspace table.
- A database refusal of the Global rules by a writer that is not the API is not mapped and reaches the 500 handler with
  the request id. The service decides every case the API can reach first.
- `If-Match` parsing is shared in `io.featurix.http.IfMatchHeader`; the caller supplies its exception, and `PreconditionFailedException(resource)` names the resource in the 412 text.

## Shared web plumbing (`io.featurix.exception`, `io.featurix.config`)

- `ApiExceptionHandler` (dispatcher only), `FieldErrors` and `InputErrors` (field rules), `ProblemFactory` (resource label), `FieldError`: problem+json with field codes `REQUIRED`,
  `INVALID_LENGTH`, `MAX_LENGTH`, `UNKNOWN_PROPERTY`, `INVALID_FORMAT`, `INVALID_UUID`, `UNKNOWN_WORKFLOW` (`INVALID` fallback).
  Unsupported media type returns 400; other `ResponseStatusException`s keep their status.
- `WebJsonConfiguration`: strict Jackson 3 codecs.
- `ApiExceptionHandler` imports environment, workflow and workspace exceptions, so a new feature adds its mappings there. Validation messages are chosen by request type (the bound target, not the binding name), because workflow limits differ from environment limits. Limits come from `WorkflowRules` for workflows and `WorkspaceRules` for workspaces. A workspace request uses the workflow message set, because the five limits are equal today; the choice follows the request type, not the constants.
- Shared helpers: `io.featurix.http.ETag` (quoted `ETag`), `io.featurix.common.Identifiers` (UUIDv7), `io.featurix.common.Timestamps.nowMicros(clock)`. Both services and both controllers use them.
- Unhandled errors are logged with `requestId` (`exchange.getRequest().getId()`), method and path.

## Decisions

- Concrete `EnvironmentService`. Rejected: an interface with one implementation, or logic in the controller.
- Concrete `WorkflowService` with an injected `TransactionalOperator`, not `@Transactional`: the class is `final` and cannot be proxied, and the retry order would be hidden. Rejected: one data-modifying CTE (cannot lock then validate), `uuid[]` steps (no foreign key).
- Environment update re-reads on every retry (`Mono.defer`), kept after review: a test counts the reads. Rejected: removing the defer.
- Workspace save locks its default workflow (`lockById`, `FOR KEY SHARE`) before writing the workspace row, and workflow delete reacts to the foreign key instead of checking usage first. Rejected: a usage check before delete (a save can commit in between), `SERIALIZABLE`, a table or advisory lock, and `WorkflowService` reading `WorkspaceRepository` directly. Dependencies: `WorkflowService` → `WorkspaceService` and `WorkspaceService` → `WorkflowRepository`; there is no cycle.
- The Global workspace is guarded in the service and in the database. The database is the backstop for other writers; the service decides first, so the database refusal is never mapped. Rejected: an `is_global` column (one more invariant to protect) and application-only protection (a SQL client could rename or delete Global).
