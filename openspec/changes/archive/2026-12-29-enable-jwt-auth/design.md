# Design

## Context

Motivation, scope and the accepted decisions are in `proposal.md` and `interview.md`; this file says how.

Current state, read from the code:

- `featurix-api` is Spring Boot 4.2.1 WebFlux on Java 25. `pom.xml` has no Spring Security and no actuator. Controllers sit under `/api/v1/environments`, `/workflows`, `/workspaces`, `/features`, `/responsibilities` and `/roles` (grants are `PUT`/`DELETE /api/v1/roles/{roleId}/grants/{responsibility}/environments/{environmentId}`).
- Errors come from one `@RestControllerAdvice`, `io.featurix.exception.ApiExceptionHandler`, which only dispatches to `ProblemFactory` (type `https://featurix.io/problems/<slug>`, `title`, `detail`, `instance` = request path). A `@RestControllerAdvice` runs inside the handler, so it never sees a failure raised by a `WebFilter`. Security failures therefore need their own writers.
- `application.yml` has no `featurix.*` properties. There are no profiles today (a single `application.yml`).
- Every `@SpringBootTest` is an integration test built on `AbstractApiIT` (`WebTestClient.bindToServer()` on a random port, one static Postgres container via `PostgresSupport`). `FreshSeedIT`, `GlobalUpdateIT`, `SeededRolesIT`, `SeededMutationIT` and `SeededSystemIT` build their own `bindToServer()` clients. All controller contract and slice tests use `WebTestClient.bindToController(...)` with mocked services, so no security filter runs in them.
- `docker-compose.yml` has only `db`. The repository has no Dockerfile, although the compose header says `docker compose up --build`.
- Playwright (`tests/e2e`) uses the built-in `request` fixture with `baseURL` from `BASE_URL`, and no `extraHTTPHeaders`. Helpers in `tests/e2e/support/*.ts` all go through that fixture. `docs/api/featurix.openapi.yaml` is hand-maintained (OpenAPI 3.0.3, `security: []`). There is no springdoc dependency, so no `/v3/api-docs` route exists.

Standards that bind this design (`openspec/standards.md`): feature packages under `io.featurix`; constructor injection; Javadoc on public APIs; no blocking on request paths; typed exceptions to RFC 7807; no tokens or secrets in logs; request id in request-scoped log lines; integration tests use Testcontainers with real Postgres and fake external collaborators.

## Goals / Non-Goals

**Goals:**

- Every `/api/v1/**` route needs a JWT valid in signature, issuer, `exp`/`nbf` (60 s leeway), audience and tenant. Role writes also need `featurix-admin`.
- 401 and 403 are `application/problem+json` in the project's existing problem shape, produced before any body validation or lookup.
- Nothing, in any profile or by any header, turns authentication off.
- `/actuator/health` is open and shows no details. Nothing else is exposed.
- Claim names, issuer, audience and tenant are configuration; a missing issuer, audience or tenant stops startup.
- A local and test setup that exercises the real validation path (signature, JWKS, issuer) with a mock IdP, in compose, Testcontainers and Playwright.

**Non-Goals:**

- User-to-role assignment, initial-Admin bootstrap, per-environment grant enforcement, CORS, caller-identity audit, token revocation, multi-tenant or multi-audience support, and any change to `featurix-core` or `featurix-persistence`.
- Calling the IdP's userinfo or introspection endpoints. Validation is local, from the JWKS.
- Publishing an OpenAPI document route. No springdoc exists, so `/v3/api-docs` is not served; with the last filter rule a request to it gets 401 without a token and 404 with one. This differs from the spec scenario "OpenAPI document requires a token" (401, then 200) and is raised with the user, not resolved here.

## Decisions

### Decision: Resource server on Spring Security WebFlux with a hand-built decoder
- **Choice:** Add `spring-boot-starter-security-oauth2-resource-server` and `spring-boot-starter-actuator` to `featurix-api` (exact Boot 4 starter names to be confirmed against the Boot 4.2.1 BOM when the POM is edited). Define one `SecurityWebFilterChain` and one `ReactiveJwtDecoder` bean ourselves, instead of relying on `spring.security.oauth2.resourceserver.jwt.*` auto-configuration. The decoder is `NimbusReactiveJwtDecoder` with a JWKS source and a `DelegatingOAuth2TokenValidator` of: `JwtTimestampValidator(60 s)`, `JwtIssuerValidator(issuer)`, an audience validator, and a tenant validator.
- **Rationale:** Boot's auto-configuration cannot express audience and tenant checks or a separate expected-issuer string. A hand-built decoder keeps all five checks in one auditable place. The Nimbus reactive decoder fetches and caches the JWKS non-blockingly (WebClient), so nothing blocks a request thread. `alg: none` and unsigned tokens are rejected by Nimbus before our validators run.
- **Alternatives considered:**
  - Boot property auto-configuration plus one extra validator bean: it still ties the expected `iss` to the discovery URL, which breaks the compose setup (next decision), and spreads the checks across YAML and code.
  - Servlet-style `JwtDecoders.fromIssuerLocation`: blocking discovery call, and the wrong stack.
  - Opaque-token introspection: needs a call to the IdP per request and the IdP is unknown.
  - Spring Authorization Server or any local issuer inside the API: out of scope, and it would make the API its own IdP.

### Decision: Typed `featurix.security.*` properties with fail-fast validation, no defaults for the three required values
- **Choice:** One `@ConfigurationProperties("featurix.security")` record, `@Validated`, in `io.featurix.security`: `issuer`, `audience`, `tenantId` (`@NotBlank`, no default in `application.yml`); optional `jwkSetUri`; `tenantClaim` (default `tid`), `audienceClaim` (default `aud`), `rolesClaim` (default `roles`). Relaxed binding gives the environment variables `FEATURIX_SECURITY_ISSUER`, `_AUDIENCE`, `_TENANT_ID`, `_JWK_SET_URI`, `_TENANT_CLAIM`, `_AUDIENCE_CLAIM`, `_ROLES_CLAIM`. A missing required value fails context start-up with a binding error, so no request is served. The admin role value `featurix-admin` is a constant, not a property, because the spec fixes it. There is no `enabled` property and no profile-conditional security bean.
- **Rationale:** Meeting "refuse to start" is a one-line consequence of bean validation, and it is tested by starting a context without the value. Leaving the three values out of `application.yml` means a forgotten production variable cannot fall back to a dev value.
- **Reading of the spec to confirm:** the audience spec says the default for "local and test use" is `featurix-api`, while another scenario requires start-up to fail with no audience. These are reconciled by putting `featurix-api` in `application-local.yml`, in the compose environment and in the test configuration, never in `application.yml`. `application-local.yml` also carries the dev issuer and tenant, so `spring-boot:run -Dspring-boot.run.profiles=local` works against the compose mock. Under `default` nothing is set and start-up fails.
- **Alternatives considered:**
  - Defaults in `application.yml`: contradicts fail-fast, and a production deploy would silently accept dev tokens.
  - A configurable admin role name: speculative; the spec names one value and a second caller does not exist.
  - Raw `@Value` fields: no grouped validation and no single place that names the settings.

### Decision: Issuer string and JWKS location are separate settings
- **Choice:** `issuer` is the exact value compared with the `iss` claim. `jwkSetUri` is optional and, when set, is where keys are fetched. When it is absent, the decoder is built lazily (a supplier-backed `ReactiveJwtDecoder`) from OIDC discovery at `issuer`, so start-up does not need the IdP to be reachable and the discovery fetch is non-blocking on first use.
- **Rationale:** The mock IdP builds `iss` from the Host the caller used. In compose, Playwright on the host gets tokens from `http://localhost:8081/featurix`, so `iss` is `http://localhost:8081/featurix`. The API container cannot reach that address (inside the container `localhost` is itself) but can reach `http://mock-oauth2-server:8080/featurix/jwks`. Setting `FEATURIX_SECURITY_ISSUER=http://localhost:8081/featurix` (what tokens say) and `FEATURIX_SECURITY_JWK_SET_URI=http://mock-oauth2-server:8080/featurix/jwks` (where keys really are) solves it without a hosts-file edit or Host-header tricks. A real IdP sets only `issuer`; discovery supplies the keys.
- **Alternatives considered:**
  - Give the mock a network alias and have the host use that name: needs an `/etc/hosts` edit on every machine.
  - Override the `Host` header in Playwright token requests: works, but is a hidden trick that every future client must copy.
  - Accept any issuer in dev: breaks the "wrong issuer is rejected" scenario in the one environment used to prove it.
  - A mock setting that forces the `iss` value: not relied on, because I could not verify it from the repository; to be checked during implementation, and if it exists it is a simpler alternative to the split.

### Decision: Authorization is expressed in the filter chain, not in method annotations
- **Choice:** One ordered rule list in the `SecurityWebFilterChain` (first match wins):
  1. `GET /actuator/health` permit all.
  2. `POST`, `PUT`, `DELETE` on `/api/v1/roles/**` need authority `featurix-admin`. This covers the grant routes, which sit under `/api/v1/roles/{roleId}/grants/...`.
  3. Any other `/api/v1/**` needs authentication.
  4. Any other exchange needs authentication (so `/actuator/info` and unknown paths give 401 without a token and 404 with one; nothing is `permitAll` except the health `GET`).
  
  CSRF, form login, HTTP Basic and the session-backed security context repository are off (stateless bearer API). The chain has no CORS configuration (out of scope).
- **Rationale:** Filter-chain rules run before argument resolution, so `@Valid` body binding and path-variable conversion cannot produce a 400, and a service lookup cannot produce a 404, ahead of a 401 or 403. That is exactly the order the spec requires ("Checks run in a fixed order"). All rules sit in one file, so "accidental permitAll" is reviewable in one place and testable with a route-by-route matrix. `PATCH` on roles and `POST` on responsibilities are not in the admin rule (the spec lists POST/PUT/DELETE under roles only); they have no handler and answer 405 to any valid token.
- **Alternatives considered:**
  - `@PreAuthorize("hasAuthority('featurix-admin')")` on `RoleController`: in WebFlux, method security wraps the handler method, which runs after the body has been decoded and validated, so an invalid body from a non-admin would give 400, not 403. It would also need `@EnableReactiveMethodSecurity` and would put security text in the controllers.
  - A custom `WebFilter` doing its own path matching: re-implements what the chain already does.
  - `anyExchange().denyAll()` as the last rule: a valid token on an unknown path would get 403 rather than 404, and the spec expects 401 without a token for `/actuator/info`.

### Decision: Roles claim to authorities, exact match
- **Choice:** A `ReactiveJwtAuthenticationConverter` whose `JwtGrantedAuthoritiesConverter` reads the configured roles claim, uses an empty authority prefix, and therefore yields authority `featurix-admin` for the claim value `featurix-admin`. The scope converter is not used (no `SCOPE_*` authorities). The match is `hasAuthority`, case-sensitive.
- **Rationale:** The spec needs `["ROLE_featurix-admin"]`, `["Featurix-Admin"]` and `["Admin"]` all to give 403, which a prefix-adding or case-folding converter would break. A claim that is absent, or a string instead of an array, must give "no authorities", not an error; the converter accepts both a list and a space-delimited string and returns an empty set for a missing claim, which gives 403 on role writes and 200 elsewhere, as specified.
- **Alternatives considered:** `hasRole("featurix-admin")` (adds the `ROLE_` prefix, which the interview rejected in Q7); looking up the stored `Admin` role (explicitly out of scope: tokens never consult stored roles).

### Decision: 401 and 403 are written by security handlers that reuse `ProblemFactory`
- **Choice:** Add two `ProblemFactory` methods, `unauthorized(exchange)` and `forbidden(exchange)` (types `https://featurix.io/problems/unauthorized` and `/forbidden`, fixed `title` and `detail` text that never includes any request or exception text). In `io.featurix.security`, a `ServerAuthenticationEntryPoint` and a `ServerAccessDeniedHandler` call them and write the result as `application/problem+json` through the same Jackson codecs that serve `ApiExceptionHandler` responses, so the body has the same shape. The entry point adds `WWW-Authenticate: Bearer` (with `error="invalid_token"` only when a token was presented and rejected). The access-denied handler sets no `WWW-Authenticate`. The chain registers both explicitly, for the resource server and for the authorization rules (one entry point covers "no token", "malformed token", "wrong scheme", "expired", and the rest).
- **Rationale:** The advice cannot reach filter-chain failures, and Spring's default bearer entry point returns an empty body with only a header. Reusing `ProblemFactory` keeps one problem format (`type`, `title`, `status`, `detail`, `instance`) for every error the API emits and follows the standard that domain errors are mapped to RFC 7807.
- **Alternatives considered:** Throwing `ResponseStatusException` from a filter (wrong place: the advice is not in that path); a second advice class (never invoked for filter failures); hand-built JSON strings in the handlers (a second, drifting problem format).

### Decision: Failure logging records a mapped reason, never the token or the exception text
- **Choice:** The entry point and the access-denied handler each log one line at WARN with the request id (`exchange.getRequest().getId()`), method, path and a reason from a closed set: `missing token`, `invalid signature`, `expired`, `not yet valid`, `issuer mismatch`, `audience mismatch`, `tenant mismatch`, `invalid token` (fallback), `missing role featurix-admin`. Our validators return an `OAuth2Error` with a code that names the reason; Spring's timestamp and issuer validators and Nimbus signature failures are mapped by error code or type to the same set. The raw exception message and the `Authorization` header are never logged. The `Authorization` header and the token are never put in the problem body either.
- **Rationale:** Standards forbid tokens in logs. Nimbus and Spring messages can quote claim values (for example expiry instants or issuer strings); a closed reason list is the only way to be sure nothing token-derived is logged. Tests send `Bearer abc.def.ghi` and assert it appears in no log event.
- **Alternatives considered:** Logging `exception.getMessage()` (may echo claims); DEBUG-level request logging with headers (rejected by the standard); no logging (the spec requires the reason).

### Decision: Actuator exposes `health` only, without details
- **Choice:** `management.endpoints.web.exposure.include=health`, `management.endpoint.health.show-details=never`, no health groups or probes, no other endpoints exposed. The response is `{"status":"UP"}` (or `DOWN` with 503 when a dependency check fails). The health rule is the only `permitAll`, limited to `GET /actuator/health`.
- **Rationale:** The proposal accepts an open health endpoint and nothing more. Hiding details stops the open endpoint from leaking database or host information. The compose healthcheck needs only the status.
- **Alternatives considered:** Liveness/readiness groups (no consumer yet); `show-details=when-authorized` (the open route would need a token to show anything, so it adds nothing); a custom `/health` controller (duplicates actuator and is not a standard probe).

### Decision: Security code lives in a new `io.featurix.security` package in `featurix-api`
- **Choice:** Classes in `featurix-api` only: `SecurityProperties`, `SecurityConfiguration` (filter chain, decoder, converter), the audience and tenant validators, the entry point, the access-denied handler and the reason mapper. `ProblemFactory` gains the two methods in `io.featurix.exception`. `featurix-core` and `featurix-persistence` are untouched, and so is every controller and service.
- **Rationale:** Standards organise packages by business feature, and the existing cross-cutting code sits in `io.featurix.exception`, `io.featurix.config`, `io.featurix.http` and `io.featurix.common`. Authentication is one more feature of the API edge. `featurix-core` must not depend on Spring, so it cannot hold this.
- **Alternatives considered:** A new Maven module for security (a second consumer does not exist; adds a module to keep acyclic); placing the beans in `io.featurix.config` (it is a growing feature with its own properties and tests, and `config` today holds only JSON codecs).

### Decision: Token strategy for tests: real Testcontainers mock IdP, plus locally signed tokens for edge cases
- **Choice:**
  - Integration tests start one `ghcr.io/navikt/mock-oauth2-server` container per JVM next to the Postgres container (a `MockOAuth2Support`, parallel to `PostgresSupport`) and register `featurix.security.*` through `@DynamicPropertySource`: `issuer` is the container's mapped URL plus the issuer id, audience `featurix-api`, and a fixed test tenant. Because the test JVM and the API use the same mapped address, issuer and JWKS agree and no `jwkSetUri` split is needed.
  - Test code generates an RSA key pair at runtime (nothing committed) and writes a JSON config into the container that sets it as the mock's signing key, so the mock publishes the matching public JWKS. A `TestTokens` helper then signs tokens locally with that key: valid admin and non-admin tokens, expired by 30 s and by 120 s, `nbf` 30 s and 120 s ahead, wrong audience, missing audience, wrong or missing `tid`, wrong issuer, `groups` instead of `roles`, `ROLE_featurix-admin`, and so on. Tampered signature and `alg: none` tokens are built by editing a signed token. The mock's token endpoint is exercised for real in a small number of tests (client-credentials with `featurix-admin` and without), which prove the same token passes through the API.
  - `AbstractApiIT` mints an admin token in `prepare()` and puts it in the default `Authorization` header of `client`, so the existing integration tests keep their meaning and only the per-class clients in `FreshSeedIT`, `GlobalUpdateIT`, `SeededRolesIT`, `SeededMutationIT` and `SeededSystemIT` need the same line. The five `*AnonymousAccessIT` classes (`FeatureFlagAnonymousAccessIT` FIT-ANON-01/02 and the environment, workspace, workflow and role equivalents) are rewritten to assert 401.
  - Controller contract and slice tests stay on `bindToController` and are not changed: no security filter runs there, so they cannot carry or need a token. Security behaviour is asserted at the integration level, where the real chain runs. The validators, reason mapper and `ProblemFactory` additions also get plain unit tests (JUnit and Mockito, no network).
- **Rationale:** Signature, issuer and JWKS wiring are the parts most likely to be wrong, and only a real JWKS endpoint exercises them. A mock cannot mint expired or wrong-claim tokens through its public endpoint, so local signing with a key the mock publishes covers every negative scenario deterministically, without sleeping to age a token. Generating the key at runtime avoids a committed private key. Defaulting the shared client to an admin token keeps existing tests meaningful.
- **Alternatives considered:**
  - A test-only `ReactiveJwtDecoder` (an `@Primary` bean under a test profile) that still checks audience, tenant and expiry: it never tests signature, issuer or JWKS, and a profile-conditional security bean is one flag away from being an auth-off toggle, which the spec forbids.
  - Spring Security's `mockJwt()` / `SecurityMockServerConfigurers` on `bindToServer`: not applicable to a real server, and it bypasses validators.
  - The in-process `MockOAuth2Server` library in the test JVM: simpler minting, but the interview and standards chose Testcontainers, and it would not match the container used in compose.
  - Mock-only tokens (no local signing): cannot produce expired, `nbf`-future, `alg: none` or tampered tokens through its endpoint.
- **To verify at implementation:** that the mock accepts a JSON `tokenProvider.keyProvider` with initial keys (I have not confirmed the option name or format from the repository). If it does not, fallback: a second, in-test JWKS stub served by a small local HTTP server that the API is pointed at through `jwkSetUri`, with the mock still used for the client-credentials tests.

### Decision: Compose adds `mock-oauth2-server` and `featurix-api`, with a new Dockerfile
- **Choice:**
  - `mock-oauth2-server`: pinned image tag (never `latest`), host port `8081` mapped to the container's 8080, JSON config mounted from `docker/mock-oauth2-server/config.json` and selected by `JSON_CONFIG_PATH`. The config sets issuer id `featurix`, no interactive login, and request mappings keyed on `client_id`: `featurix-admin-client` (`aud` `featurix-api`, `tid` the fixed dev GUID, `roles` `["featurix-admin"]`), `featurix-reader-client` (same, `roles` `["reader"]`), plus `featurix-wrong-audience-client` and `featurix-wrong-tenant-client` for e2e negatives. Tokens come from `POST http://localhost:8081/featurix/token` with `grant_type=client_credentials`.
  - `featurix-api`: built from a new multi-stage `Dockerfile` (Maven build with the wrapper, then a Java 25 JRE image running as a non-root user), port 8080, environment `FEATURIX_DB_HOST=db`, `FEATURIX_DB_PORT=5432`, `FEATURIX_SECURITY_ISSUER=http://localhost:8081/featurix`, `FEATURIX_SECURITY_JWK_SET_URI=http://mock-oauth2-server:8080/featurix/jwks`, `FEATURIX_SECURITY_AUDIENCE=featurix-api`, `FEATURIX_SECURITY_TENANT_ID` the dev GUID. `depends_on` `db` and `mock-oauth2-server` with `condition: service_healthy`. Healthcheck calls `GET /actuator/health` (needs a client in the image; use what the JRE image offers or add `wget`/`curl`, decided when writing the Dockerfile).
  - The mock's healthcheck command depends on tools inside its image; to confirm at implementation. If none is usable, fall back to `service_started`, which is safe because the API builds its decoder lazily and does not need the mock at boot.
- **Rationale:** One `docker compose up --build` then gives a runnable, authenticated stack for Playwright and for manual work. The dev GUID and audience are not secrets. A Dockerfile is required because none exists today, although the proposal's compose service needs `build`.
- **Alternatives considered:** Running the API outside compose only (the proposal and Q14 chose a compose service); an unpinned mock image (non-reproducible); interactive login for the mock (not needed for client-credentials, and it would need a browser).

### Decision: Playwright gets tokens from the mock token endpoint through one shared fixture
- **Choice:** `tests/e2e/support/auth.ts` fetches tokens with `request.post` to `AUTH_URL` (env, default `http://localhost:8081/featurix/token`) for the admin and reader clients, caches each for the run, and refreshes it shortly before expiry. `featurix.ts` and `roles.ts` helpers keep using the `request` fixture, which becomes an authenticated context: the default `test` fixtures create it with `extraHTTPHeaders: { Authorization: 'Bearer <admin token>' }`. A second fixture exposes a reader-context (non-admin) and an anonymous context. `playwright.config.ts` gets no global header, so the anonymous journeys stay explicit.
- **Rationale:** All helpers already receive an `APIRequestContext`, so swapping the context adds the token with no change to call sites. Existing "anonymous client" specs (`workflows`, `global-workspace`, `environments`, `roles`, `feature-flags`, `feature-flags-fresh`) are rewritten to say which token they use, and new specs assert 401 with no or bad token, 403 for the reader on role writes, 200 for the reader elsewhere, and `GET /actuator/health` without a token.
- **Alternatives considered:** A global `extraHTTPHeaders` in the config (cannot vary per context, so there would be no anonymous or reader case); Playwright `globalSetup` writing a token to a file (stale token risk, no per-role choice).

### Decision: OpenAPI contract documents the bearer scheme and the new responses
- **Choice:** In `docs/api/featurix.openapi.yaml`: add `components.securitySchemes.bearerAuth` (`http`, `bearer`, `JWT`); replace `security: []` with a top-level `security: [{bearerAuth: []}]`; add reusable `Unauthorized` (401, `application/problem+json`, `WWW-Authenticate` header documented) and `Forbidden` (403) responses; reference `401` on every operation and `403` on the five role write operations (`POST /roles`, `PUT` and `DELETE /roles/{roleId}`, grant `PUT` and `DELETE`); add `GET /actuator/health` with `security: []` and a `{status}` schema; rewrite the description lines "Roles and grants are recorded only" and the unauthenticated wording; add a `Health` tag. Operations that are not under `/roles` do not list 403.
- **Rationale:** The contract is the public interface and this change is breaking for it.
- **Alternatives considered:** Generating the document from code (no springdoc; a new dependency for a hand-maintained file that is the contract of record).

## Structure

Request path after the change (the numbers are the order checks run):

```mermaid
flowchart LR
    Client([API client]) -->|"HTTP, Authorization: Bearer"| Chain
    subgraph Jvm ["featurix-api process"]
        Chain["Security WebFilter chain<br/>io.featurix.security"]
        Chain -->|"1 token valid? else 401"| Dec["ReactiveJwtDecoder<br/>signature, iss, exp/nbf, aud, tenant"]
        Chain -->|"2 role writes need featurix-admin, else 403"| Ctl["Controllers<br/>400 validation, 404, 409"]
        Chain -->|"GET /actuator/health open"| Act["Actuator health"]
        Ctl --> Svc["Services, repositories, core"]
    end
    Dec -->|"JWKS, non-blocking, cached"| Idp["Identity provider<br/>mock-oauth2-server in dev and test; real IdP unknown"]
    Svc --> Db[("PostgreSQL 16")]
```

Components touched:

| Component | Change |
| :-- | :-- |
| `featurix-api` `pom.xml` | Add resource-server and actuator starters; test scope: nothing beyond the existing Testcontainers (`GenericContainer` is in `testcontainers-junit-jupiter`) and Nimbus, which comes with the resource server |
| `io.featurix.security` (new) | `SecurityProperties`, `SecurityConfiguration`, audience and tenant validators, entry point, access-denied handler, failure-reason mapper |
| `io.featurix.exception.ProblemFactory` | `unauthorized`, `forbidden` |
| `application.yml`, `application-local.yml` (new) | Actuator exposure, `show-details: never`; dev security values only in the `local` profile |
| `Dockerfile` (new), `docker-compose.yml`, `docker/mock-oauth2-server/config.json` (new) | Local stack |
| Tests | `MockOAuth2Support`, `TestTokens`, `AbstractApiIT` and the five own-client ITs, five anonymous ITs rewritten, new security ITs and unit tests; `tests/e2e/support/auth.ts` and all specs |
| Docs | `docs/api/featurix.openapi.yaml`; ledgers listed in the proposal |
| Untouched | `featurix-core`, `featurix-persistence`, all controllers, services and mappers, `ApiExceptionHandler` |

Layering check against `standards.md`: `featurix-api` adds only framework dependencies; no new Maven module and no cycle; no `featurix-core` or `featurix-persistence` edit; no `.block()` on a request path. The two places that read the network are the JWKS fetch (WebClient, non-blocking, cached) and the lazy discovery call. Test code may block, as `AbstractApiIT` already does.

Known precondition on the real-IdP side: `tid` and `roles` are Entra-style names. Both are configurable; the actual IdP's claim shape is the recorded open question.

## Data & Contracts

No database or schema change.

Configuration contract (`featurix.security.*`; environment variable in brackets):

| Property | Required | Default | Meaning |
| :-- | :-- | :-- | :-- |
| `issuer` (`FEATURIX_SECURITY_ISSUER`) | yes | none | Exact expected `iss`; also the discovery base when `jwk-set-uri` is unset |
| `audience` (`FEATURIX_SECURITY_AUDIENCE`) | yes | none | Single value that the audience claim must contain |
| `tenant-id` (`FEATURIX_SECURITY_TENANT_ID`) | yes | none | Single value the tenant claim must equal |
| `jwk-set-uri` (`FEATURIX_SECURITY_JWK_SET_URI`) | no | discovery from `issuer` | JWKS location |
| `tenant-claim` / `audience-claim` / `roles-claim` | no | `tid` / `aud` / `roles` | Claim names |

HTTP contract:

| Case | Status | Headers | Body |
| :-- | :-- | :-- | :-- |
| No token, wrong scheme, malformed, bad signature, wrong issuer, expired, not yet valid, wrong or missing audience, wrong or missing tenant | 401 | `Content-Type: application/problem+json`, `WWW-Authenticate: Bearer` (with `error="invalid_token"` when a token was presented) | `type` `https://featurix.io/problems/unauthorized`, `title`, `status` 401, fixed `detail`, `instance` = path; no stack trace, class name or token |
| Valid token, no `featurix-admin`, role write | 403 | `Content-Type: application/problem+json`, no `WWW-Authenticate` | `type` `.../forbidden`, `status` 403, `instance` = path |
| `GET /actuator/health` | 200 `{"status":"UP"}` (503 `DOWN` if a check fails) | none required | no details |
| Any other actuator or unknown route, no token | 401 | as above | as above |

A `PUT` or `POST` role write by an admin reaches validation and lookup unchanged (400, 404, 409, 412 as in the `roles` spec).

The audience check accepts the audience claim as a string or an array and requires the configured value to be present; a missing claim fails. The tenant check requires the claim to equal the configured value as text; a missing claim fails.

## Risks / Trade-offs

- [Unknown IdP claim shape (open question, owner Sambasiva Reddy)] -> Names, issuer, audience and tenant are all configuration. Production use needs the real token's `iss`, `aud`, `tid` and roles claim confirmed first, and a staging check with a real token. Entra v1 and v2 tokens differ in `iss` and `aud`, and a groups-only IdP would need `roles-claim` pointed at it. Until confirmed, production deployment is blocked.
- [JWKS outage or key rotation] -> The decoder caches the key set and refetches on an unknown `kid`; a refetch failure answers 401 for the unverifiable token and logs the reason `invalid token`. An outage after warm-up should not affect tokens signed with cached keys, and a cold start with the IdP down answers 401 until it recovers (lazy decoder, so start-up does not fail). The exact cache lifetime and refetch behaviour of the Nimbus reactive source is not verified here; an integration test that stops the mock after one valid request, and another that rotates the key, should confirm it.
- [Clock skew] -> 60 s leeway on `exp` and `nbf` by design. Tests use 30 s (accepted) and 120 s (rejected) so they do not sit on the boundary. Containers sharing the host clock avoid skew in compose and tests.
- [Issuer mismatch in compose] -> Split `issuer` from `jwk-set-uri` (decision above); the e2e suite uses the host-facing token URL, so a drift between the compose issuer and the mock's host-derived `iss` shows up as every e2e call returning 401. A dedicated smoke check in the e2e suite (admin token gets 200 on `GET /api/v1/environments`) makes the cause obvious.
- [Accidental `permitAll` or a missing rule] -> One rule list, last rule `authenticated`, only one `permitAll` (`GET /actuator/health`). A route matrix integration test walks every method and path of the OpenAPI document plus `/actuator/info`, an unknown path and `HEAD`/`OPTIONS` on a few routes, and asserts 401 without a token. A startup test confirms the context does not start without an issuer, audience or tenant.
- [Existing tests breaking] -> Controller contract and slice tests are unaffected (`bindToController`). The existing integration tests get a default admin token in `AbstractApiIT`; the five own-client classes and five anonymous classes are edited explicitly. All of Playwright is edited. The work is mechanical but wide, so the task list should carry it as its own section and run the full integration and e2e suites before archive.
- [Token leaks into logs or error bodies] -> Closed reason list, no raw exception text, a test that greps captured log output and response bodies for the sent token.
- [Open health endpoint] -> No details, nothing else exposed; the endpoint reveals only up or down. It also means unauthenticated callers can probe liveness, which the proposal accepts.
- [Plain HTTP] -> Bearer tokens travel in clear text over HTTP. `platform.md` records "Transport security: not yet decided"; this change does not decide it, but making the API authenticated raises the stakes, so TLS termination in front of the API is a production precondition.
- [Token lifetime in compose and tests] -> Mock tokens expire (default lifetime); the Playwright fixture refreshes before expiry and ITs mint in `prepare()`, so long suites do not fail late.
- [Trade-off: a Dockerfile and mock config enter the repo] -> They are dev and test infrastructure only, but the Dockerfile will also be the first deployable image definition; it must not be mistaken for a hardened production image.

## Migration Plan

This is a breaking change for any caller that sends no token, with no transition flag (Q12).

Rollout:

1. Before deploying, confirm the real IdP's `iss`, `aud`, `tid` and roles-claim shape (open question), register the API as an audience and grant `featurix-admin` as an app role to the callers that write roles.
2. Set `FEATURIX_SECURITY_ISSUER`, `_AUDIENCE` and `_TENANT_ID` (and the claim names if they differ) in the deployment. Without them the instance will not start, which is intended.
3. Give each existing caller (UI, scripts, other systems) a client-credentials token flow and update it to send `Authorization: Bearer`. Do this before the new version takes traffic, since the first request without a token is a 401.
4. Deploy. Check `GET /actuator/health` (open), then one authenticated read and one role write with an admin token.
5. A rolling deploy briefly mixes old (open) and new (authenticated) instances behind one address, so callers may see both behaviours. Prefer a short stop-and-start or drain the old instances first.

Rollback: redeploy the previous image. The change has no schema or data migration, so nothing needs reverting in the database. Rollback re-opens an unauthenticated API, so it is a security downgrade and should be time-boxed. There is deliberately no flag to disable authentication in the new version.

Local migration: developers set the three variables, or run with the `local` profile against `docker compose up` (the mock), and send a token (the compose token URL is documented in the README and the compose header).

## Open Questions

- **Real identity provider and claim shape** (carried from the interview, Q1; owner: Sambasiva Reddy). Needed before production: issuer URL, the audience value, tenant id, the name of the roles claim and whether app roles arrive as an array. Not needed to build or test this change.
- **Mock-oauth2-server configuration details** (owner: implementer, resolved in the first test task): the pinned image tag, whether `tokenProvider.keyProvider` initial keys are supported as assumed, the container's healthcheck tooling, and the `requestMappings` syntax. The fallbacks are written in the decisions above, so none of these changes the approach.
- **OpenAPI document route** -- RESOLVED (user accepted the recommendation): no springdoc is added. The `api-authentication` spec now expects `/v3/api-docs` to answer 401 without a token and 404 with one. The Dockerfile is accepted as part of this change, and the dev audience/tenant/issuer values live only in `application-local.yml`, compose and test configuration, not in `application.yml`.
- **TLS in front of the API** (owner: Sambasiva Reddy). Already "not yet decided" in `platform.md`; recorded here because bearer tokens over plain HTTP are exposed. Deferrable: it does not change this change's specs or tasks.

## Spike results (task 1.1)

- **Starter artifacts (Boot 4.2.1 BOM):** `spring-boot-starter-security-oauth2-resource-server` and `spring-boot-starter-actuator` exist in the BOM. No version override is needed.
- **Mock image:** `ghcr.io/navikt/mock-oauth2-server:2.1.10` pulled and ran. Pin this tag, never `latest`.
- **Initial signing key:** `tokenProvider.keyProvider.initialKeys` accepts ONE JWK as a JSON string (not a key set; `JWK.parse` is used). The mock re-ids the key with the issuer id, so the published `kid` is the issuer id (`featurix`), and only the public part is published. Verified by a throwaway container: the published `n` equals the supplied key's modulus and no private member leaks. Test tokens signed locally with that key therefore carry `kid` = issuer id. This corrects the design's "key set" wording; the approach is unchanged and no fallback is needed.
- **Token mapping:** `requestMappings` keyed on `requestParam: client_id` with a `claims` object works for the `client_credentials` grant: the token carries the mapped `aud`, `tid` and `roles`, and `iss` is `http://<host used by caller>/<issuerId>`. A single-element `aud` array is emitted as a string.
- **Healthcheck tooling:** the image has no shell, `curl`, `wget` or `nc`. There is no usable container healthcheck, so compose uses `depends_on: condition: service_started` for the mock (safe: the API builds its decoder lazily). The mock serves `GET /isalive`, which host-side scripts can poll.
- **Not verified by the spike:** JWKS cache and refetch behaviour of the Nimbus reactive source is checked by integration test `X-04` instead of by reading code; forcing the mock's `iss` is not pursued because the split `issuer` / `jwk-set-uri` design does not need it.

## JWKS observations (task 12.1)

Observed with `JwksResilienceIT` (own mock-oauth2-server container on a fixed port, real Nimbus reactive decoder):

- **Cache after warm-up:** the key set is held after the first token. With the mock stopped, a token whose `kid` is cached is still accepted (200). The cache has no observed expiry within a test run (about 10 seconds); a time-to-live was not measured and is not claimed.
- **Unknown `kid` with the IdP down:** the decoder tries to refetch, fails, and the caller gets 401 (never 500) with the WARN reason `invalid token`. The failed refetch does not damage the cache: the cached-key token is accepted again straight after.
- **New `kid` after the IdP is back:** the unknown `kid` triggers a refetch that succeeds, and the token is accepted (200). The refetched set replaces the old one, so a token with the retired `kid` is then 401. Retired keys are not kept alongside new ones.
- **Same `kid`, new key material (differs from the design's "refetches on an unknown `kid`" assumption only in scope):** there is no refetch when the `kid` is already cached, even if the signature does not verify. The token gets 401 with reason `invalid signature` and the cached key stays in use. This is not reachable with a real IdP that gives each key its own `kid`; it arises with the mock because it names its signing key after the issuer id, so a restarted mock always republishes `kid` = issuer id. No spec scenario covers it.
- **Test technique:** because of that naming, a rotation with a new `kid` at the same address cannot come from the mock directly. The test points `featurix.security.jwk-set-uri` at a small in-test relay that forwards to the mock under a changeable issuer id; changing it publishes the same key under another `kid`. Discovery (no `jwk-set-uri`) is covered by the cold-start case and every other integration test.
- **Cold start with the IdP down:** the context starts, `GET /api/v1/environments` with a locally signed token is 401 (reason `invalid token`), and `GET /actuator/health` is 200.
