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
| Auth | None: endpoints are unauthenticated. Spring Security with JWT is PLANNED | environment-api (deferral) |
| Transport security | Plain HTTP; no TLS configured in the application | Not yet decided |
| Unit tests | JUnit 5 + Mockito, surefire, excludes tag `integration` | environment-api |
| Integration tests | `*IT` tagged `integration`, failsafe, Testcontainers `postgres:16-alpine` | environment-api |
| End-to-end tests | Playwright in `tests/e2e`, against a running API given by `BASE_URL` | environment-api |
