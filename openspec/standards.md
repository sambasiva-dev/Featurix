# Featurix Engineering Standards

Binding MUST rules for this repository. A MUST violation is an automatic CRITICAL at final code review.
Project decisions and open items are recorded in `openspec/config.yaml` (`context.conventions`).

## Domain safety

- Rollout percentages MUST use the range 0–100 with a two-decimal fixed scale (0.00–100.00); values outside that range MUST be rejected.
- Percentage-rollout membership MUST use deterministic consistent hashing so the same user keeps the same assignment while the rollout configuration is unchanged.
- User-context attributes and PII MUST NEVER be logged.
  - GOOD: `log.debug("flag {} evaluated outcome={}", flagKey, outcome);`
  - BAD: `log.debug("evaluation context={}", evaluationContext);` when the context carries user attributes or PII.

## Logging

- Application logging MUST use SLF4J; `System.out` and `System.err` print statements MUST NOT be used.
  - GOOD: `private static final Logger log = LoggerFactory.getLogger(MyClass.class);`
  - BAD: `System.out.println("evaluated " + flagKey);`
- Request-scoped log entries MUST include the request/correlation identifier.
- Tokens, secrets, passwords, and user-context/PII attributes MUST NEVER appear in logs.

## Code

- Java code MUST use the package root `io.featurix`; Vue component files MUST be PascalCase; composables MUST be named `useX`.
- Dependencies MUST be injected through constructors; field injection MUST NOT be used.
- Public APIs MUST have Javadoc.
- Java code MUST use 4-space indentation and a maximum line length of 120 characters.
- Code MUST use records, sealed classes, and pattern matching where they fit; Lombok is allowed.
- Reactive code MUST stay non-blocking: `.block()` and blocking I/O MUST NOT be used on request-handling paths.
- Catch blocks MUST NOT be empty; every failure MUST be handled explicitly.
  - GOOD: `catch (IOException e) { throw new DomainException("read failed", e); }`
  - BAD: `catch (IOException e) {}`
- Null handling MUST use guard clauses, `@Nullable`, and `Optional` at boundaries; collections MUST NOT be returned as `null`.
- Domain errors MUST be typed exceptions mapped to RFC 7807 `application/problem+json` responses; stack traces MUST NOT be leaked to clients.
- Secrets MUST come from environment variables or Docker secrets; secrets MUST NEVER be committed to the repository.
- The dashboard MUST use the Vue 3 Composition API (`<script setup>`) and TypeScript for new components.

## Structure and layering

Folder shape: Maven modules `featurix-core`, `featurix-persistence`, `featurix-api`, `featurix-spring-boot-starter`, plus `featurix-dashboard`. Java modules live under `server/`. Packages inside each module MUST be organised by business feature under the package root `io.featurix`.

Allowed call direction:

- `featurix-api` MAY call `featurix-core` and `featurix-persistence` (repositories directly); `featurix-persistence` MAY call `featurix-core`; `featurix-spring-boot-starter` MAY call `featurix-core`; `featurix-dashboard` MUST call only the REST API.
- `featurix-core` MUST NOT depend on Spring WebFlux, Spring Boot, or `featurix-persistence`.
- `featurix-persistence` MUST NOT contain business rules and MUST NOT import `featurix-api` or `featurix-spring-boot-starter`.
- `featurix-api` MUST NOT import `featurix-spring-boot-starter`; controllers MUST NOT contain evaluation or targeting logic; request-handling paths MUST NOT issue blocking or JDBC calls.
- `featurix-spring-boot-starter` MUST NOT import `featurix-api` or `featurix-persistence`.
- `featurix-dashboard` MUST NOT read persistence or call internal components directly.
- Maven module dependencies MUST be acyclic.

Layering defects (each is an automatic CRITICAL):

- `featurix-core` importing Spring WebFlux, Spring Boot web/persistence, or `featurix-persistence`.
- `featurix-api` importing `featurix-spring-boot-starter` or containing evaluation/targeting business logic in controllers.
- `featurix-persistence` importing `featurix-api` or `featurix-spring-boot-starter`, or containing business rules.
- `featurix-spring-boot-starter` importing `featurix-api` or `featurix-persistence`.
- `featurix-dashboard` calling anything other than the REST API or reading persistence directly.
- Blocking, JDBC, or `.block()` calls on a request-handling reactive path.
- Circular Maven module dependencies.

## Testing

- Unit tests MUST live in `server/featurix-*/src/test/java` (JUnit 5 + Mockito, JUnit Jupiter assertions) and `featurix-dashboard/src/__tests__` (Vitest + Vue Test Utils).
- Unit tests MUST mock collaborators and MUST NOT touch a real database, network, or other infrastructure.
- Integration tests MUST use Testcontainers + Spring Boot Test with real PostgreSQL, MUST fake external collaborators, and MUST be tagged `@Tag("integration")` in `server/featurix-*/src/test/java`.
- API contract tests MUST use `WebTestClient`.
- End-to-end tests MUST be written with Playwright and live in `tests/e2e/`.
- Performance tests MUST be written with k6 and live in `tests/performance/`; smoke and sustained scenarios run locally or in a dev session, and no dedicated performance environment exists, so spike and soak scenarios are not run for now.
- Every test MUST assert a concrete expected value, state, or error; a test that cannot fail is not coverage.
