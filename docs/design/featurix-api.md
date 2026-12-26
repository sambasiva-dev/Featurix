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
| `/api/v1/environments/{environmentId}` | DELETE | Optional `If-Match`; 204; 400, 404, 412 | live |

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

## Shared web plumbing (`io.featurix.exception`, `io.featurix.config`)

- `ApiExceptionHandler`, `ProblemFactory`, `FieldError`: problem+json with field codes `REQUIRED`,
  `INVALID_LENGTH`, `MAX_LENGTH`, `UNKNOWN_PROPERTY`, `INVALID_FORMAT`, `INVALID_UUID` (`INVALID` fallback).
  Unsupported media type returns 400; other `ResponseStatusException`s keep their status.
- `WebJsonConfiguration`: strict Jackson 3 codecs.
- The handler imports environment exceptions, so a new feature adds its mappings here.
- Unhandled errors are logged with `requestId` (`exchange.getRequest().getId()`), method and path.

## Decisions

- Concrete `EnvironmentService`. Rejected: an interface with one implementation, or logic in the controller.
