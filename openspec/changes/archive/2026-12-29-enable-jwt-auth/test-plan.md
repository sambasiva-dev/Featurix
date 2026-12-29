# Test Plan

One test case per spec scenario, in dependency order.

Scope and split: this plan covers JUnit 5 + Mockito unit tests and `@Tag("integration")` Spring Boot Test + Testcontainers tests (real Postgres and a real `ghcr.io/navikt/mock-oauth2-server` container). Playwright e2e and k6 are covered by separate artifacts (`e2e-test` is included in the proposal's artifact plan; `performance-test` is excluded) and are not planned here. No test needs a real external IdP.

Conventions used by the cases below:

- Case ids: `FX-<n>` are fixture guards, `U-<n>` are unit tests, `I-<n>` are integration tests. Every spec scenario (78 in total: 51 in `api-authentication` and 27 across the five modified specs) is mapped by exactly one test case whose `Spec scenario:` line carries the exact scenario name. Mapping cases are the `I-` cases, plus `X-01`, which is a parameterised case covering two startup scenarios (issuer, tenant id). `U-` cases are supporting tests for the pure logic inside the chain; each names the scenario it backs and is not a second mapping. `X-` cases other than `X-01` come from `design.md` Risks, not from a scenario, and are labelled as such.
- Token helpers: `ADMIN` adds `roles: ["featurix-admin"]`, `NOROLES` has no `roles` claim, `READER` has `roles: ["reader"]`.
- Integration cases run against `AbstractApiIT`'s random-port server with Postgres, on the real filter chain. `client` below means the `WebTestClient` with a per-request `Authorization` header override. The shared default admin token (see "Existing tests to update") is not used when a case states its own token.
- "No X is stored/created/changed" is asserted by a follow-up `GET` (or SQL count through `AbstractApiIT.execute`) with an admin token, compared with the count taken before the call.
- 401 shape, used wherever a case says "401 problem": status 401, `Content-Type: application/problem+json`, `type` = `https://featurix.io/problems/unauthorized`, `status` = 401, `title` and `detail` non-blank, `instance` = the request path, header `WWW-Authenticate` starts with `Bearer`, and the body has no `stackTrace` or `trace` property. 403 shape: the same with `.../forbidden`, `status` 403 and no `WWW-Authenticate` header.

## Test fixtures and helpers (build first)

Java files go under `server/featurix-api/src/test/java/io/featurix/` next to `PostgresSupport` and `AbstractApiIT`; the unit tests go in the new feature package `io.featurix.security` (and `io.featurix.exception`), as `standards.md` requires packages by feature under `io.featurix`.

### Test: FX-01 — mock IdP container starts and publishes the test signing key
- **Spec scenario:** none (fixture guard for `api-authentication / Token signed by the configured issuer is accepted`; without it every negative case could pass vacuously)
- **Type:** integration (`@Tag("integration")`), `MockOAuth2SupportIT`
- **Arrange:** `MockOAuth2Support` starts one pinned `mock-oauth2-server` container per JVM, writes the JSON config with the runtime-generated RSA key (nothing committed), and registers `featurix.security.issuer/audience/tenant-id` through `@DynamicPropertySource`.
- **Act:** `GET <issuer>/.well-known/openid-configuration` and `GET <jwks_uri>` from the test JVM.
- **Assert:** 200; JWKS has a key whose `kid` and public modulus equal the generated test key; discovery `issuer` equals `featurix.security.issuer` exactly.
- **Mocked / real:** all real (container). Note from `design.md`: whether the mock accepts initial keys in `tokenProvider.keyProvider` is unverified; if not, this case is replaced by the fallback (a local JWKS stub plus `jwkSetUri`) and the plan is re-checked.
- **Teardown:** container lives for the JVM (same lifecycle as `PostgresSupport`).

### Test: FX-02 — TestTokens builds exactly the variants the negative cases claim to be
- **Spec scenario:** none (fixture guard)
- **Type:** unit, `TestTokensTest` in `io.featurix`
- **Arrange:** generate a key pair; build `valid`, `expired(120)`, `notBefore(120)`, `tampered(valid)`, `unsigned()`, `signedByOtherKey()`, `withoutAudience()`, `withoutTenant()`.
- **Act:** decode each with Nimbus (`SignedJWT.parse`, `PlainJWT.parse`).
- **Assert:** `valid` verifies with the public key; `expired(120).exp` is 120 ± 2 s before now; `notBefore(120).nbf` is 120 ± 2 s ahead; `tampered` payload differs from `valid` while its signature segment is identical and verification fails; `unsigned` header `alg` is `none` and the signature segment is empty; `signedByOtherKey` fails verification with the test key; `withoutAudience` has no `aud`, `withoutTenant` has no `tid`.
- **Mocked / real:** no collaborators, nothing to mock. A mock here would be a smell.
- **Teardown:** none.

### Test: FX-03 — fresh client-credentials tokens from the mock's token endpoint carry the configured claims
- **Spec scenario:** none (fixture guard for the two client-credentials scenarios)
- **Type:** integration, `MockOAuth2SupportIT`
- **Arrange:** the mock config maps `client_id` `featurix-admin-client` and `featurix-noroles-client` to claim sets (admin: `aud`, `tid`, `roles: ["featurix-admin"]`; no-roles: `aud`, `tid`, no `roles`). The `requestMappings` syntax is unverified in `design.md` and is confirmed here.
- **Act:** `POST <issuer>/token` with `grant_type=client_credentials` for each client; decode the `access_token`.
- **Assert:** admin token: `iss` equals configured issuer, `aud` contains `featurix-api`, `tid` equals the test tenant, `roles` equals `["featurix-admin"]`; no-roles token has no `roles` claim.
- **Mocked / real:** real mock IdP.
- **Teardown:** none.

## ProblemFactory 401/403 bodies (unit)

### Test: U-01 — `unauthorized` and `forbidden` build the project problem shape
- **Spec scenario:** none as a mapping; backs `api-authentication / 401 response shape for a missing token` and `403 response shape`
- **Type:** unit, `ProblemFactoryTest` in `io.featurix.exception`
- **Arrange:** `MockServerWebExchange` for `GET /api/v1/workspaces` and `DELETE /api/v1/roles/{uuid}` (a Spring test object, not a mock of a collaborator).
- **Act:** `ProblemFactory.unauthorized(exchange)` and `forbidden(exchange)`.
- **Assert:** `type` `https://featurix.io/problems/unauthorized` / `.../forbidden`; `status` 401 / 403; `title` and `detail` non-blank and identical across two calls with different request headers (fixed text); `instance` equals the request path exactly; the serialised JSON contains none of `stackTrace`, `trace`, `Exception`, nor the `Authorization` header value placed on the exchange (`Bearer abc.def.ghi`).
- **Mocked / real:** real `ProblemFactory`; no collaborators.
- **Teardown:** none.

### Test: U-02 — entry point writes problem+json with the right challenge header
- **Spec scenario:** none as a mapping; backs `api-authentication / Every rejection cause returns the same status` and `Response does not echo the token`
- **Type:** unit, `SecurityProblemHandlersTest` in `io.featurix.security`
- **Arrange:** entry point and access-denied handler built with a real `ProblemFactory` and the project's Jackson codecs; `MockServerWebExchange`; the `Authorization` header set to `Bearer abc.def.ghi` in one variant and absent in another; the authentication exception is a Mockito mock of `AuthenticationException` whose `getMessage()` returns `"secret-claim-value"`.
- **Act:** `commence(exchange, ex)`, then `handle(exchange, new AccessDeniedException("x"))` on a fresh exchange.
- **Assert:** entry point: status 401, content type `application/problem+json`; header `WWW-Authenticate` is `Bearer` when no token was presented and starts with `Bearer` and contains `error="invalid_token"` when one was; body contains neither `abc.def.ghi` nor `secret-claim-value`. Access-denied handler: status 403, `application/problem+json`, `WWW-Authenticate` absent.
- **Mocked / real:** mock only the exception (Mockito); handlers, factory and codecs are real.
- **Teardown:** none.

## Configuration properties (unit)

### Test: U-03 — required settings are validated, optional ones default
- **Spec scenario:** none as a mapping; backs `api-authentication / Missing audience setting stops startup` and the claim-name scenarios
- **Type:** unit, `SecurityPropertiesTest` (Bean Validation `Validator` over the record; no Spring context)
- **Arrange:** records built with issuer/audience/tenant each null, empty and blank, and one fully valid record without claim names.
- **Act:** `validator.validate(record)`.
- **Assert:** exactly one violation on `audience` for null/empty/blank audience (likewise `issuer`, `tenantId`); a valid record has zero violations and defaults `tenantClaim` = `tid`, `audienceClaim` = `aud`, `rolesClaim` = `roles`, `jwkSetUri` = null.
- **Mocked / real:** nothing to substitute; real validator.
- **Teardown:** none.

## Token validators and claim mapping (unit)

### Test: U-04 — audience validator accepts string or array containing the value, rejects the rest
- **Spec scenario:** none as a mapping; backs `api-authentication / Matching audience is accepted`, `Wrong audience is rejected`, `Missing audience is rejected`
- **Type:** unit, `AudienceValidatorTest`
- **Arrange:** `Jwt` objects built with `Jwt.withTokenValue(..)` for `aud` = `"featurix-api"`, `["featurix-api"]`, `["other-api","featurix-api"]`, `"other-api"`, `[]`, no `aud`; configured audience `featurix-api`; also a custom `audienceClaim` = `azp-aud`.
- **Act:** `validate(jwt)`.
- **Assert:** first three are `success()`; the rest are failures with a non-empty error list whose `OAuth2Error` code maps to reason `audience mismatch`; with the custom claim name, a token with only `aud` fails and one with `azp-aud` succeeds.
- **Mocked / real:** no collaborators; `Jwt` is a value object.
- **Teardown:** none.

### Test: U-05 — tenant validator compares the configured claim as text
- **Spec scenario:** none as a mapping; backs `api-authentication / Matching tenant is accepted`, `Wrong tenant is rejected`, `Missing tenant claim is rejected`
- **Type:** unit, `TenantValidatorTest`
- **Arrange:** `Jwt`s with `tid` equal, different GUID, upper/lower case variant of the configured GUID, numeric value, blank, absent; custom `tenantClaim` = `tenant`.
- **Act:** `validate(jwt)`.
- **Assert:** equal value succeeds; different, blank, absent and numeric-type fail with reason `tenant mismatch`; a case-only difference fails (exact text match, no case folding); with `tenantClaim` = `tenant`, only the `tenant` claim counts.
- **Mocked / real:** value objects only.
- **Teardown:** none.

### Test: U-06 — roles claim converter yields authority `featurix-admin` only for the exact string
- **Spec scenario:** none as a mapping; backs `api-authentication / Role name must match exactly`, `Token role named Admin is not enough`, `Custom roles claim name is honored`, `Default roles claim is ignored when another is configured`
- **Type:** unit, `RolesAuthorityConverterTest`
- **Arrange:** `Jwt`s with `roles` = `["featurix-admin"]`, `"featurix-admin"` (string), `"a featurix-admin"` (space-delimited), `["ROLE_featurix-admin"]`, `["Featurix-Admin"]`, `["Admin"]`, `["reader"]`, `[]`, absent, `123` (wrong type), `null`; a second converter configured with `groups`.
- **Act:** convert each to authorities.
- **Assert:** authorities equal `{featurix-admin}` for the first three; empty set (never an exception) for the rest; no `SCOPE_*` authority is ever produced even when a `scope` claim is present; the `groups` converter returns `{featurix-admin}` for a `groups` claim and an empty set for a token with `roles: ["featurix-admin"]` and no `groups`.
- **Mocked / real:** no collaborators.
- **Teardown:** none.

### Test: U-07 — failure reason mapper uses the closed reason set
- **Spec scenario:** none as a mapping; backs `api-authentication / Expiry failure is logged with its reason`, `Forbidden role write is logged with its reason`
- **Type:** unit, `FailureReasonMapperTest`
- **Arrange:** `OAuth2AuthenticationException`/`InvalidBearerTokenException` instances for: no token, Nimbus signature failure (`BadJwtException` wrapping `JOSEException`-style message), timestamp validator expiry, `nbf` in the future, issuer validator failure, audience and tenant validator failures, a malformed token, an unrecognised exception whose message is `"iss=https://secret.example exp=2026-01-01T00:00:00Z"`, and an `AccessDeniedException`.
- **Act:** `reasonFor(exception)`.
- **Assert:** `missing token`, `invalid signature`, `expired`, `not yet valid`, `issuer mismatch`, `audience mismatch`, `tenant mismatch`, `invalid token` (malformed), `invalid token` (fallback; returned text does not contain `secret.example`), `missing role featurix-admin`. Every returned value is a member of the closed set.
- **Mocked / real:** exceptions are real value objects; no collaborators.
- **Teardown:** none.

### Test: U-08 — handlers log only the mapped reason, never the token or exception text
- **Spec scenario:** none as a mapping; backs `api-authentication / Token never appears in logs` and the two logging-reason scenarios
- **Type:** unit, `SecurityFailureLoggingTest`
- **Arrange:** Logback `ListAppender` attached to the entry point and access-denied handler loggers; exchange with request id, `Authorization: Bearer abc.def.ghi`, path `/api/v1/roles`; authentication exception with message `"claim=leak-me"`.
- **Act:** `commence(...)` and `handle(...)`.
- **Assert:** exactly one WARN event per call; message contains the request id, method `POST`, path, and reason `invalid token` / `missing role featurix-admin`; no event message, formatted message, argument, MDC value or throwable text contains `abc.def.ghi`, `abc`, `def.ghi` or `leak-me`.
- **Mocked / real:** real handlers and appender; only the exception is hand-built.
- **Teardown:** detach and stop the appender.

## Startup configuration (integration)

### Test: I-01 — missing audience stops startup
- **Spec scenario:** api-authentication / Missing audience setting stops startup
- **Type:** integration, `SecurityStartupIT`
- **Arrange:** `SpringApplicationBuilder(Application.class)` on a random port (`server.port=0`) with Postgres properties from `PostgresSupport`, `featurix.security.issuer` and `tenant-id` set, `featurix.security.audience` not set (and not set by any default file under the `default` profile).
- **Act:** `run(...)`.
- **Assert:** throws a context start-up failure (`ConfigurationPropertiesBindException`/`BeanCreationException`) whose root-cause message names `featurix.security.audience`; no web server is started (the port is never bound, checked by a failed connect to the reserved port, so "no request is served" is asserted rather than assumed).
- **Mocked / real:** real Spring Boot start-up and Postgres; no mocks.
- **Teardown:** close any context that unexpectedly started (so a failed assertion cannot leak a server).

### Test: X-01 — missing issuer or tenant id stops startup
- **Spec scenario:** api-authentication / Missing issuer setting stops startup; api-authentication / Missing tenant id setting stops startup (one parameterised test covers both scenarios)
- **Type:** integration, `SecurityStartupIT`, parameterised over `issuer` and `tenant-id`
- **Arrange / Act:** as I-01, omitting one setting per run.
- **Assert:** start-up fails and the failure names the omitted property.
- **Mocked / real:** real start-up.
- **Teardown:** as I-01.

## Filter chain: 401 authentication (integration)

All in `AuthenticationIT` (`@Tag("integration")`, extends `AbstractApiIT`) unless stated. Token source is `TestTokens` signed with the key the mock publishes (FX-01).

### Test: I-02 — valid token is accepted
- **Spec scenario:** api-authentication / Valid token is accepted
- **Arrange:** `ADMIN`-less valid token (`NOROLES`).
- **Act:** `GET /api/v1/environments`.
- **Assert:** 200; JSON array body contains the four seeded environments (proves the request reached the controller).
- **Mocked / real:** real chain, real mock IdP JWKS, real Postgres.
- **Teardown:** none.

### Test: I-03 — missing token is rejected
- **Spec scenario:** api-authentication / Missing token is rejected
- **Arrange:** no `Authorization` header.
- **Act:** `GET /api/v1/environments`.
- **Assert:** 401 problem; `WWW-Authenticate` is exactly `Bearer` (no `error=` because no token was presented).
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-04 — malformed token is rejected
- **Spec scenario:** api-authentication / Malformed token is rejected
- **Arrange:** `Authorization: Bearer not-a-jwt`.
- **Act:** `GET /api/v1/environments`.
- **Assert:** 401 problem; `WWW-Authenticate` starts with `Bearer` and contains `error="invalid_token"`.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-05 — non-bearer scheme is rejected
- **Spec scenario:** api-authentication / Non-bearer scheme is rejected
- **Arrange:** `Authorization: Basic dXNlcjpwYXNz`.
- **Act:** `GET /api/v1/environments`.
- **Assert:** 401 problem; the body does not contain `dXNlcjpwYXNz` or `user:pass`.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-06 — no profile disables authentication
- **Spec scenario:** api-authentication / No profile disables authentication
- **Type:** integration, `ProfileAuthenticationIT`, parameterised over profiles `default`, `local`, `test`
- **Arrange:** start the full application three times (`SpringApplicationBuilder`, random port, real Postgres, `spring.profiles.active` = the profile) with the three required `featurix.security.*` values supplied explicitly, because under `default` nothing is configured and start-up fails by design. Send one extra request carrying headers `X-Auth-Disabled: true` and `X-Featurix-Auth: off`.
- **Act:** `GET /api/v1/workflows` without a token, then with the extra headers and no token.
- **Assert:** 401 problem in all three profiles, both requests. A fourth guard assertion: `SecurityConfiguration` has no property named `featurix.security.enabled` (a context started with `featurix.security.enabled=false` still answers 401).
- **Mocked / real:** real start-ups. Caveat: this reads the scenario as "with the required settings present"; it cannot assert 401 under bare `default` since that profile refuses to start (covered by I-01).
- **Teardown:** close all three contexts.

### Test: I-07 — token signed by the configured issuer is accepted
- **Spec scenario:** api-authentication / Token signed by the configured issuer is accepted
- **Arrange:** token signed with the key the mock publishes, `iss` = configured issuer.
- **Act:** `GET /api/v1/environments`.
- **Assert:** 200. Control: the same token with one payload byte changed returns 401 (shows the 200 is not an accident of permissive config).
- **Mocked / real:** real JWKS fetch from the mock container (first request is the lazy fetch).
- **Teardown:** none.

### Test: I-08 — bad signature is rejected
- **Spec scenario:** api-authentication / Bad signature is rejected
- **Arrange:** (a) `tampered(valid)` (payload altered after signing); (b) `signedByOtherKey()` with the same `kid`; (c) the same with an unknown `kid`.
- **Act:** `GET /api/v1/environments` for each.
- **Assert:** 401 problem for all three, `WWW-Authenticate` contains `error="invalid_token"`.
- **Mocked / real:** real JWKS; the unknown-`kid` variant triggers a real refetch against the mock.
- **Teardown:** none.

### Test: I-09 — wrong issuer is rejected
- **Spec scenario:** api-authentication / Wrong issuer is rejected
- **Arrange:** a correctly signed token (same key) with `iss` = `https://other-issuer.example`; second variant `iss` = configured issuer plus a trailing `/`.
- **Act:** `GET /api/v1/environments`.
- **Assert:** 401 problem for both (exact string comparison).
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-10 — unsigned token is rejected
- **Spec scenario:** api-authentication / Unsigned token is rejected
- **Arrange:** `unsigned()` (`alg: none`, valid claims, empty signature); variant with the three-part form `header.payload.` and one signed token whose header `alg` is edited to `none`.
- **Act:** `GET /api/v1/environments`.
- **Assert:** 401 problem for each.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-11 — token expired 30 seconds ago is accepted
- **Spec scenario:** api-authentication / Token expired 30 seconds ago is accepted
- **Arrange:** valid token with `exp` = now − 30 s.
- **Act:** `GET /api/v1/environments`.
- **Assert:** 200.
- **Mocked / real:** real; no sleeping (token is minted already-expired).
- **Teardown:** none.

### Test: I-12 — token expired 120 seconds ago is rejected
- **Spec scenario:** api-authentication / Token expired 120 seconds ago is rejected
- **Arrange:** `exp` = now − 120 s.
- **Act:** `GET /api/v1/environments`.
- **Assert:** 401 problem.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-13 — token valid from 30 seconds in the future is accepted
- **Spec scenario:** api-authentication / Token valid from 30 seconds in the future is accepted
- **Arrange:** `nbf` = now + 30 s.
- **Act:** `GET /api/v1/environments`.
- **Assert:** 200.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-14 — token not valid for another 120 seconds is rejected
- **Spec scenario:** api-authentication / Token not valid for another 120 seconds is rejected
- **Arrange:** `nbf` = now + 120 s.
- **Act:** `GET /api/v1/environments`.
- **Assert:** 401 problem.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-15 — matching audience is accepted
- **Spec scenario:** api-authentication / Matching audience is accepted
- **Arrange:** `aud` = `featurix-api` (string), and a second token with `aud` = `["other-api","featurix-api"]`.
- **Act:** `GET /api/v1/environments`.
- **Assert:** 200 for both.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-16 — wrong audience is rejected
- **Spec scenario:** api-authentication / Wrong audience is rejected
- **Arrange:** `aud` = `other-api`.
- **Act:** `GET /api/v1/environments`.
- **Assert:** 401 problem.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-17 — missing audience is rejected
- **Spec scenario:** api-authentication / Missing audience is rejected
- **Arrange:** token with no `aud` claim.
- **Act:** `GET /api/v1/environments`.
- **Assert:** 401 problem.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-18 — matching tenant is accepted
- **Spec scenario:** api-authentication / Matching tenant is accepted
- **Arrange:** `tid` = configured test tenant.
- **Act:** `GET /api/v1/environments`.
- **Assert:** 200.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-19 — wrong tenant is rejected
- **Spec scenario:** api-authentication / Wrong tenant is rejected
- **Arrange:** `tid` = a different random GUID.
- **Act:** `GET /api/v1/environments`.
- **Assert:** 401 problem.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-20 — missing tenant claim is rejected
- **Spec scenario:** api-authentication / Missing tenant claim is rejected
- **Arrange:** token with no `tid`.
- **Act:** `GET /api/v1/environments`.
- **Assert:** 401 problem.
- **Mocked / real:** real.
- **Teardown:** none.

## Authorization: who may call what (integration)

`AuthorizationIT`. Each case that checks "no X is stored" reads the counts before and after.

### Test: I-21 — token without roles reads and writes other resources
- **Spec scenario:** api-authentication / Token without roles reads and writes other resources
- **Arrange:** `NOROLES` token; valid environment body with a unique name.
- **Act:** `POST /api/v1/environments`, then `GET /api/v1/feature-flags`.
- **Assert:** 201 with a `Location`/body id and then 200.
- **Mocked / real:** real.
- **Teardown:** `AbstractApiIT.cleanUp()` resets data.

### Test: I-22 — token without roles deletes an unused environment
- **Spec scenario:** api-authentication / Token without roles deletes an unused environment
- **Arrange:** create an unused environment with the admin token; then use `NOROLES`.
- **Act:** `DELETE /api/v1/environments/{id}`.
- **Assert:** 204; a following `GET` of that id returns 404.
- **Mocked / real:** real.
- **Teardown:** as above.

### Test: I-23 — stored roles do not affect access
- **Spec scenario:** api-authentication / Stored roles do not affect access
- **Arrange:** confirm via `GET /api/v1/roles` (admin) that the seeded role `Admin` exists; use a valid token with no `featurix-admin` (`NOROLES`).
- **Act:** `POST /api/v1/roles` with a valid body.
- **Assert:** 403 problem; the role count is unchanged.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-24 — admin creates a role
- **Spec scenario:** api-authentication / Admin creates a role
- **Arrange:** `ADMIN` token; valid role body.
- **Act:** `POST /api/v1/roles`.
- **Assert:** 201; `GET /api/v1/roles` includes the new role name.
- **Mocked / real:** real.
- **Teardown:** `cleanUp()`.

### Test: I-25 — non-admin role write is forbidden
- **Spec scenario:** api-authentication / Non-admin role write is forbidden
- **Arrange:** `READER` token (`roles: ["reader"]`); valid role body.
- **Act:** `POST /api/v1/roles`.
- **Assert:** 403 problem; role count unchanged; the named role is absent from `GET /api/v1/roles`.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-26 — non-admin grant change is forbidden
- **Spec scenario:** api-authentication / Non-admin grant change is forbidden
- **Arrange:** an admin-created role; take its grants snapshot; `READER` token; `{grantId}` is the path `grants/{responsibility}/environments/{environmentId}` of an existing grant and of a non-existing one.
- **Act:** `PUT` and `DELETE /api/v1/roles/{roleId}/grants/{responsibility}/environments/{environmentId}`.
- **Assert:** all four responses are 403 problem; the role's grants and `etag` are identical to the snapshot.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-27 — non-admin role update and delete are forbidden
- **Spec scenario:** api-authentication / Non-admin role update and delete are forbidden
- **Arrange:** admin-created role; `READER` token; `If-Match` header set to the current etag for `PUT`.
- **Act:** `PUT` then `DELETE /api/v1/roles/{roleId}`.
- **Assert:** both 403 problem; the role still exists with the original name and etag.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-28 — non-admin reads roles and responsibilities
- **Spec scenario:** api-authentication / Non-admin reads roles and responsibilities
- **Arrange:** `READER` token.
- **Act:** `GET /api/v1/roles` and `GET /api/v1/responsibilities`.
- **Assert:** both 200; roles list includes `Admin`; responsibilities list is non-empty (eight seeded).
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-29 — role name must match exactly
- **Spec scenario:** api-authentication / Role name must match exactly
- **Arrange:** two tokens: `roles: ["ROLE_featurix-admin"]` and `roles: ["Featurix-Admin"]`; control token `roles: ["featurix-admin"]`.
- **Act:** `POST /api/v1/roles` with a valid body for each.
- **Assert:** 403, 403, and 201 for the control (so the 403s are not caused by the body); role count increases by exactly one.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-30 — client-credentials token with app role writes roles
- **Spec scenario:** api-authentication / Client-credentials token with app role writes roles
- **Arrange:** fetch a real token from the mock's `/token` endpoint for `featurix-admin-client` (FX-03).
- **Act:** `POST /api/v1/roles` with a valid body using that token, unmodified.
- **Assert:** 201. Also assert the same access token's `iss`, `aud`, `tid` equal those in the locally signed `ADMIN` token (the same validation rules apply).
- **Mocked / real:** real mock IdP end to end (token endpoint, JWKS).
- **Teardown:** `cleanUp()`.

### Test: I-31 — client-credentials token without app role is limited
- **Spec scenario:** api-authentication / Client-credentials token without app role is limited
- **Arrange:** real token for `featurix-noroles-client`.
- **Act:** `POST /api/v1/roles` with a valid body, then `GET /api/v1/roles`.
- **Assert:** 403 and 200; role count unchanged.
- **Mocked / real:** real mock IdP.
- **Teardown:** none.

### Test: I-32 — token role named Admin is not enough
- **Spec scenario:** api-authentication / Token role named Admin is not enough
- **Arrange:** token `roles: ["Admin"]`.
- **Act:** `POST /api/v1/roles` with a valid body.
- **Assert:** 403 problem; role count unchanged.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-33 — seeded Admin role is listed for a token without roles
- **Spec scenario:** api-authentication / Admin token role is not needed for the seeded role to exist
- **Arrange:** freshly initialised system (class using the `SeedReset` helper or the fresh container state); `NOROLES` token.
- **Act:** `GET /api/v1/roles`.
- **Assert:** 200; list contains an element with `name` `Admin`.
- **Mocked / real:** real.
- **Teardown:** none.

## Problem details and fixed check order (integration)

`ProblemResponseIT` and `CheckOrderIT`.

### Test: I-34 — 401 response shape for a missing token
- **Spec scenario:** api-authentication / 401 response shape for a missing token
- **Arrange:** no token.
- **Act:** `GET /api/v1/workspaces`.
- **Assert:** 401; `Content-Type` `application/problem+json`; `status` 401; `instance` `/api/v1/workspaces`; `WWW-Authenticate` starts with `Bearer`; JSON has no `stackTrace` and no `trace` property; `title` and `detail` non-blank.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-35 — every rejection cause returns the same status
- **Spec scenario:** api-authentication / Every rejection cause returns the same status
- **Type:** integration, parameterised: six arguments
- **Arrange:** `expired(120)`, `notBefore(120)`, `aud=other-api`, a different `tid`, a different `iss`, `tampered`.
- **Act:** `GET /api/v1/environments` for each.
- **Assert:** each is 401, `application/problem+json`, `WWW-Authenticate` starts with `Bearer`; the six `type` values are identical and the six `detail` values are identical (so the cause is not distinguishable by a caller).
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-36 — response does not echo the token
- **Spec scenario:** api-authentication / Response does not echo the token
- **Arrange:** `Authorization: Bearer abc.def.ghi`.
- **Act:** `GET /api/v1/environments`.
- **Assert:** 401; response body and all response header values do not contain `abc.def.ghi`.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-37 — 403 response shape
- **Spec scenario:** api-authentication / 403 response shape
- **Arrange:** admin-created role id; `READER` token.
- **Act:** `DELETE /api/v1/roles/{roleId}`.
- **Assert:** 403; `application/problem+json`; `status` 403; `instance` equals `/api/v1/roles/{roleId}` with the actual id; no `stackTrace` or `trace`; `type` ends with `/forbidden`.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-38 — 403 carries no bearer challenge
- **Spec scenario:** api-authentication / 403 carries no bearer challenge
- **Arrange:** `READER` token.
- **Act:** `POST /api/v1/roles` with a valid body.
- **Assert:** 403; response headers contain no `WWW-Authenticate`.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-39 — missing token beats validation and not-found
- **Spec scenario:** api-authentication / Missing token beats validation and not-found
- **Arrange:** no token; body `{}` (invalid); a random unknown UUID.
- **Act:** `POST /api/v1/roles` with the invalid body, then `GET /api/v1/environments/{unknownId}`.
- **Assert:** both 401 problem (not 400, not 404); the 401 bodies contain no `errors`/field-error array.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-40 — missing admin role beats validation and not-found
- **Spec scenario:** api-authentication / Missing admin role beats validation and not-found
- **Arrange:** `READER` token; invalid body; unknown UUID.
- **Act:** `POST /api/v1/roles` (invalid body), `DELETE /api/v1/roles/{unknownId}`.
- **Assert:** both 403 problem; no field-error content in the bodies.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-41 — admin reaches validation and not-found
- **Spec scenario:** api-authentication / Admin reaches validation and not-found
- **Arrange:** `ADMIN` token; same invalid body and unknown UUID.
- **Act:** `POST /api/v1/roles`, `DELETE /api/v1/roles/{unknownId}`.
- **Assert:** 400 (problem with field errors, as in the `roles` spec) and 404 (problem, `instance` equals the path).
- **Mocked / real:** real.
- **Teardown:** none.

## Health and unserved routes (integration)

`HealthAndUnknownRoutesIT`.

### Test: I-42 — health without token
- **Spec scenario:** api-authentication / Health without token
- **Arrange:** no token.
- **Act:** `GET /actuator/health`.
- **Assert:** 200; JSON body is exactly `{"status":"UP"}` (no `components`, no `details`); also a request with an invalid token (`Bearer not-a-jwt`) returns 200 (the open rule does not authenticate).
- **Mocked / real:** real Postgres, real actuator.
- **Teardown:** none.

### Test: I-43 — other actuator route without token
- **Spec scenario:** api-authentication / Other actuator route without token
- **Arrange:** no token.
- **Act:** `GET /actuator/info`, `GET /actuator/env`, `POST /actuator/health`.
- **Assert:** 401 problem for all three; nothing else is exposed: with a valid token `GET /actuator/info` and `/actuator/env` return 404, `POST /actuator/health` returns 405 or 404, never 200.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-44 — unserved OpenAPI route requires a token
- **Spec scenario:** api-authentication / Unserved OpenAPI route requires a token
- **Arrange:** none, then a valid `NOROLES` token.
- **Act:** `GET /v3/api-docs` twice.
- **Assert:** 401 problem, then 404.
- **Mocked / real:** real. Note: this matches the resolved spec (design Open Questions), not the earlier "401 then 200" wording.
- **Teardown:** none.

## Configurable claim names (integration)

`CustomRolesClaimIT` starts its own context with `featurix.security.roles-claim=groups` (its own `@SpringBootTest` with `properties = ...`, sharing the same containers).

### Test: I-45 — custom roles claim name is honored
- **Spec scenario:** api-authentication / Custom roles claim name is honored
- **Arrange:** token with `groups: ["featurix-admin"]`.
- **Act:** `POST /api/v1/roles` with a valid body.
- **Assert:** 201.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-46 — default roles claim is ignored when another is configured
- **Spec scenario:** api-authentication / Default roles claim is ignored when another is configured
- **Arrange:** token with `roles: ["featurix-admin"]` and no `groups`.
- **Act:** `POST /api/v1/roles` with a valid body.
- **Assert:** 403 problem; role count unchanged.
- **Mocked / real:** real.
- **Teardown:** none.

## Failure logging (integration)

`SecurityLoggingIT`. A Logback `ListAppender` is attached to the root logger (the server runs in the test JVM) so every log line is captured, not only security loggers.

### Test: I-47 — expiry failure is logged with its reason
- **Spec scenario:** api-authentication / Expiry failure is logged with its reason
- **Arrange:** `expired(120)` token; appender attached.
- **Act:** `GET /api/v1/environments`.
- **Assert:** at least one event of level WARN or higher whose formatted message contains `expired`, the method `GET` and the path `/api/v1/environments`; the response is 401.
- **Mocked / real:** real.
- **Teardown:** detach the appender.

### Test: I-48 — token never appears in logs
- **Spec scenario:** api-authentication / Token never appears in logs
- **Arrange:** `Bearer abc.def.ghi`, and in a second run a real signed token; appender on root.
- **Act:** `GET /api/v1/environments` for each.
- **Assert:** 401 each; no captured event (message, arguments, MDC, throwable chain) contains `abc.def.ghi`, any of its three dot-separated segments `abc`/`def`/`ghi` as a standalone token, or any segment of the signed token (header, payload, signature). The log contains at least one WARN for each request (so an empty log cannot pass).
- **Mocked / real:** real.
- **Teardown:** detach the appender.

### Test: I-49 — forbidden role write is logged with its reason
- **Spec scenario:** api-authentication / Forbidden role write is logged with its reason
- **Arrange:** `READER` token; appender on root.
- **Act:** `POST /api/v1/roles` with a valid body.
- **Assert:** 403; an event contains `missing role featurix-admin`; no event contains any segment of the token.
- **Mocked / real:** real.
- **Teardown:** detach the appender.

## Environment API (integration, modified `environments` spec)

`EnvironmentAnonymousAccessIT` is rewritten (see "Existing tests to update") and holds the 401 and token cases below.

### Test: I-50 — environments: read with a valid token succeeds
- **Spec scenario:** environments / Read with a valid token succeeds
- **Arrange:** `NOROLES` token.
- **Act:** `GET /api/v1/environments`.
- **Assert:** 200; body lists the four seeded environments.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-51 — environments: write with a valid token succeeds
- **Spec scenario:** environments / Write with a valid token succeeds
- **Arrange:** `NOROLES` token; valid unique body.
- **Act:** `POST /api/v1/environments`.
- **Assert:** 201; the body `name` equals the request; follow-up `GET` returns it.
- **Mocked / real:** real.
- **Teardown:** `cleanUp()`.

### Test: I-52 — environments: read without a token is rejected (replaces FIT-ANON equivalent)
- **Spec scenario:** environments / Read without a token is rejected
- **Arrange:** no token.
- **Act:** `GET /api/v1/environments`.
- **Assert:** 401 `application/problem+json`, `instance` `/api/v1/environments`.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-53 — environments: write without a token is rejected and stores nothing
- **Spec scenario:** environments / Write without a token is rejected and stores nothing
- **Arrange:** no token; valid body; environment count recorded.
- **Act:** `POST /api/v1/environments`.
- **Assert:** 401 `application/problem+json`; the count and the name list are unchanged.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-54 — environments: expired token is rejected
- **Spec scenario:** environments / Expired token is rejected
- **Arrange:** `expired(120)`.
- **Act:** `GET /api/v1/environments`.
- **Assert:** 401.
- **Mocked / real:** real.
- **Teardown:** none.

## Workspace API (integration, modified `workspaces` spec)

### Test: I-55 — workspaces: read with a valid token succeeds
- **Spec scenario:** workspaces / Read with a valid token succeeds
- **Arrange:** `NOROLES`.
- **Act:** `GET /api/v1/workspaces`.
- **Assert:** 200; list includes `Global`.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-56 — workspaces: write with a valid token succeeds
- **Spec scenario:** workspaces / Write with a valid token succeeds
- **Arrange:** `NOROLES`; valid workspace body referencing an existing workflow.
- **Act:** `POST /api/v1/workspaces`.
- **Assert:** 201.
- **Mocked / real:** real.
- **Teardown:** `cleanUp()`.

### Test: I-57 — workspaces: read without a token is rejected
- **Spec scenario:** workspaces / Read without a token is rejected
- **Arrange:** no token.
- **Act:** `GET /api/v1/workspaces`.
- **Assert:** 401 `application/problem+json`.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-58 — workspaces: write without a token is rejected and stores nothing
- **Spec scenario:** workspaces / Write without a token is rejected and stores nothing
- **Arrange:** no token; valid body; workspace count recorded.
- **Act:** `POST /api/v1/workspaces`.
- **Assert:** 401 `application/problem+json`; count unchanged.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-59 — workspaces: wrong-tenant token is rejected
- **Spec scenario:** workspaces / Wrong-tenant token is rejected
- **Arrange:** `tid` ≠ configured tenant.
- **Act:** `GET /api/v1/workspaces`.
- **Assert:** 401.
- **Mocked / real:** real.
- **Teardown:** none.

## Workflow API (integration, modified `workflows` spec)

### Test: I-60 — workflows: read with a valid token succeeds
- **Spec scenario:** workflows / Read with a valid token succeeds
- **Arrange:** `NOROLES`.
- **Act:** `GET /api/v1/workflows`.
- **Assert:** 200; list includes `Standard Release`.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-61 — workflows: write with a valid token succeeds
- **Spec scenario:** workflows / Write with a valid token succeeds
- **Arrange:** `NOROLES`; valid workflow body (existing environment ids).
- **Act:** `POST /api/v1/workflows`.
- **Assert:** 201.
- **Mocked / real:** real.
- **Teardown:** `cleanUp()`.

### Test: I-62 — workflows: read without a token is rejected
- **Spec scenario:** workflows / Read without a token is rejected
- **Arrange:** no token.
- **Act:** `GET /api/v1/workflows`.
- **Assert:** 401 `application/problem+json`.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-63 — workflows: write without a token is rejected and stores nothing
- **Spec scenario:** workflows / Write without a token is rejected and stores nothing
- **Arrange:** no token; valid body; workflow count recorded.
- **Act:** `POST /api/v1/workflows`.
- **Assert:** 401 `application/problem+json`; count unchanged.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-64 — workflows: wrong-audience token is rejected
- **Spec scenario:** workflows / Wrong-audience token is rejected
- **Arrange:** `aud` = `other-api`.
- **Act:** `GET /api/v1/workflows`.
- **Assert:** 401.
- **Mocked / real:** real.
- **Teardown:** none.

## Feature Flag API (integration, modified `feature-flags` spec)

### Test: I-65 — feature flags: read with a valid token succeeds
- **Spec scenario:** feature-flags / Read with a valid token succeeds
- **Arrange:** `NOROLES`.
- **Act:** `GET /api/v1/feature-flags`.
- **Assert:** 200; JSON array.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-66 — feature flags: write with a valid token succeeds
- **Spec scenario:** feature-flags / Write with a valid token succeeds
- **Arrange:** `NOROLES`; valid flag body.
- **Act:** `POST /api/v1/feature-flags`.
- **Assert:** 201.
- **Mocked / real:** real.
- **Teardown:** `cleanUp()`.

### Test: I-67 — feature flags: read without a token is rejected (FIT-ANON-01 replacement)
- **Spec scenario:** feature-flags / Read without a token is rejected
- **Arrange:** no token.
- **Act:** `GET /api/v1/feature-flags`.
- **Assert:** 401 `application/problem+json`, `instance` `/api/v1/feature-flags`.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-68 — feature flags: write without a token is rejected and stores nothing (FIT-ANON-02 replacement)
- **Spec scenario:** feature-flags / Write without a token is rejected and stores nothing
- **Arrange:** no token; valid body; flag count recorded.
- **Act:** `POST /api/v1/feature-flags`.
- **Assert:** 401 `application/problem+json`; count unchanged.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-69 — feature flags: token with a bad signature is rejected
- **Spec scenario:** feature-flags / Token with a bad signature is rejected
- **Arrange:** `tampered(valid)`.
- **Act:** `GET /api/v1/feature-flags`.
- **Assert:** 401.
- **Mocked / real:** real.
- **Teardown:** none.

## Role API (integration, modified `roles` spec)

`RoleAnonymousAccessIT` is rewritten for the 401 cases; the token cases live in `RoleTokenAccessIT`.

### Test: I-70 — roles: read with a valid token succeeds
- **Spec scenario:** roles / Read with a valid token succeeds
- **Arrange:** `NOROLES`.
- **Act:** `GET /api/v1/roles`.
- **Assert:** 200; list includes `Admin`.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-71 — roles: admin write succeeds
- **Spec scenario:** roles / Admin write succeeds
- **Arrange:** `ADMIN`; valid body.
- **Act:** `POST /api/v1/roles`.
- **Assert:** 201; body `name` equals the request.
- **Mocked / real:** real.
- **Teardown:** `cleanUp()`.

### Test: I-72 — roles: non-admin write is forbidden
- **Spec scenario:** roles / Non-admin write is forbidden
- **Arrange:** `NOROLES`; valid body; role count recorded.
- **Act:** `POST /api/v1/roles`.
- **Assert:** 403 `application/problem+json`; count unchanged.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-73 — roles: read without a token is rejected
- **Spec scenario:** roles / Read without a token is rejected
- **Arrange:** no token.
- **Act:** `GET /api/v1/roles`.
- **Assert:** 401 `application/problem+json`.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-74 — roles: write without a token is rejected
- **Spec scenario:** roles / Write without a token is rejected
- **Arrange:** no token; valid body; role count recorded.
- **Act:** `POST /api/v1/roles`.
- **Assert:** 401 `application/problem+json`; count unchanged.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-75 — roles: roles do not restrict other APIs
- **Spec scenario:** roles / Roles do not restrict other APIs
- **Arrange:** admin creates a stored role without `Manage-Flag` and an unused environment; the caller token has no `featurix-admin` (`READER`).
- **Act:** `DELETE /api/v1/environments/{id}`.
- **Assert:** 204 (explicitly not 401 and not 403); follow-up `GET` of the id returns 404.
- **Mocked / real:** real.
- **Teardown:** none.

### Test: I-76 — roles: deleting an environment without a token is rejected
- **Spec scenario:** roles / Deleting an environment without a token is rejected
- **Arrange:** an unused environment created with the admin token; no token on the call.
- **Act:** `DELETE /api/v1/environments/{id}`.
- **Assert:** 401; `GET /api/v1/environments/{id}` (admin) returns 200.
- **Mocked / real:** real.
- **Teardown:** `cleanUp()`.

## Removed requirements (replacement mapping)

The five REMOVED requirements ("Unauthenticated access to the Environment / Workflow / Workspace / Feature Flag / Role API") have no scenarios of their own to test; their replacement is the "requires a valid token" requirement of each capability, covered by I-50 to I-76. The check that each removed behaviour is really gone is that the former assertions (200/201 without credentials) are replaced by 401 in the rewritten `*AnonymousAccessIT` classes, see below. The scenario "deletes an unused environment without an `Authorization` header" from `roles` is superseded by I-76.

## Whole-surface and risk cases (integration; not spec scenarios)

### Test: X-02 — route matrix over every OpenAPI route
- **Spec scenario:** none (design Risk "Accidental permitAll or a missing rule"; supports `api-authentication / Missing token is rejected` across every route)
- **Type:** integration, `RouteMatrixIT`
- **Arrange:** parse `docs/api/featurix.openapi.yaml` in the test (every method and path; path parameters replaced by random UUIDs; minimal valid or empty bodies, since the body must not matter); add `GET /actuator/info`, `GET /v3/api-docs`, an unknown path, and `HEAD`/`OPTIONS` on three routes. Tokens: none, `READER`, `ADMIN`.
- **Act:** call every row three times.
- **Assert:** with no token every row except `GET /actuator/health` returns 401; `GET /actuator/health` returns 200. With `READER`: the five role writes (`POST /roles`, `PUT` and `DELETE /roles/{id}`, grant `PUT` and `DELETE`) return 403; every other `/api/v1/**` row returns a status that is neither 401 nor 403. With `ADMIN`: no `/api/v1/**` row returns 401 or 403. Guard against vacuity: the test asserts the matrix has at least the number of operations in the OpenAPI file (counted independently) and includes all five role writes, and fails if parsing yields fewer.
- **Mocked / real:** real.
- **Teardown:** `cleanUp()`.

### Test: X-03 — unlisted methods answer 405 to a valid token
- **Spec scenario:** none (design Decision on `PATCH /roles` and `POST /responsibilities`)
- **Type:** integration, `RouteMatrixIT`
- **Arrange:** `ADMIN` and no token.
- **Act:** `PATCH /api/v1/roles/{uuid}`, `POST /api/v1/responsibilities`.
- **Assert:** no token: 401; admin: 405 (never 200 or 403).
- **Mocked / real:** real.
- **Teardown:** none.

### Test: X-04 — JWKS outage after warm-up and key rotation
- **Spec scenario:** none (design Risk "JWKS outage or key rotation", marked unverified there)
- **Type:** integration, `JwksResilienceIT` (own context and own mock container instance, so stopping it does not break other classes)
- **Arrange:** send one valid request (warms the key cache), then stop the mock container.
- **Act:** send the same valid token again; send a token signed with a key unknown to the cache.
- **Assert:** the cached-key token still returns 200; the unknown-`kid` token returns 401 (not 500) and the WARN log contains `invalid token`. A second run restarts the mock with a new key and asserts a token with the new `kid` returns 200 after the refetch. If real behaviour differs from the design's assumption, this case records the observed behaviour rather than being weakened.
- **Mocked / real:** real container stop/start.
- **Teardown:** stop the dedicated container.

### Test: X-05 — cold start with the IdP down answers 401, not a startup failure
- **Spec scenario:** none (design Decision: lazy decoder)
- **Type:** integration, `JwksResilienceIT`
- **Arrange:** start the application with `issuer` pointing at a stopped/unmapped port and no `jwkSetUri`.
- **Act:** `GET /api/v1/environments` with a locally signed token, and `GET /actuator/health`.
- **Assert:** context starts; the API call returns 401; health is 200.
- **Mocked / real:** real start-up, no IdP.
- **Teardown:** close context.

## Existing tests to update

These are edits to tests that already exist; they must pass again before archive. Controller contract and slice tests (`*ControllerContractTest`, `*ServiceSliceTest`, `*MapperTest`) use `WebTestClient.bindToController(...)` with mocked services, run no security filter and need no change; they must still pass unmodified and that is checked by running the module's unit suite.

| Test | Change | Assertion change |
| :-- | :-- | :-- |
| `server/featurix-api/src/test/java/io/featurix/AbstractApiIT.java` | `prepare()` mints an `ADMIN` token with `TestTokens` and sets it as the default `Authorization` header on `client`; `databaseProperties` also registers the mock IdP properties (`MockOAuth2Support`) | All existing ITs keep their original expected statuses (200/201/204/400/404/409/412). `assertProblem` unchanged. |
| `FreshSeedIT.java` (line 46), `GlobalUpdateIT.java` (line 45), `SeededRolesIT.java` (line 63), `SeededMutationIT.java` (line 44), `SeededSystemIT.java` (line 57) | These build their own `WebTestClient.bindToServer()`; add `.defaultHeader("Authorization", "Bearer " + adminToken)` and register the mock IdP properties in their own `@DynamicPropertySource` | Same expected statuses as today; a 401 anywhere means the line was missed. |
| `FeatureFlagAnonymousAccessIT.java` (FIT-ANON-01 `listWithoutAuthorizationReturnsOk`, FIT-ANON-02 `createWithoutAuthorizationReturnsCreated`) | Rewritten and renamed to `listWithoutAuthorizationReturns401` and `createWithoutAuthorizationReturns401` | FIT-ANON-01: 200 → 401 `application/problem+json`. FIT-ANON-02: 201 → 401 `application/problem+json` and flag count unchanged. They are the same cases as I-67 and I-68 (not duplicated). |
| `EnvironmentAnonymousAccessIT.java` (`listWithoutAuthorizationHeaderReturns200Not401Or403`, `createWithoutAuthorizationHeaderReturns201Not401Or403`) | Rewritten | 200 → 401 and 201 → 401, both `application/problem+json`; the "Not401Or403" names and assertions are inverted. Same cases as I-52 and I-53. |
| `WorkspaceAnonymousAccessIT.java` (`listWithoutCredentialsReturns200`, `createWithoutCredentialsReturns201`) | Rewritten | 200 → 401, 201 → 401 plus count unchanged. Same as I-57 and I-58. |
| `WorkflowAnonymousAccessIT.java` (`listWithoutCredentialsReturns200`, `createWithoutCredentialsReturns201`) | Rewritten | 200 → 401, 201 → 401 plus count unchanged. Same as I-62 and I-63. |
| `RoleAnonymousAccessIT.java` (`listWithoutCredentialsReturns200`, `createWithoutCredentialsReturns201`, `roleWithoutManageFlagCanDeleteAnUnusedEnvironmentAnonymously`) | Rewritten | list: 200 → 401 (I-73); create: 201 → 401 and no role stored (I-74); the third test becomes two: no token → 401 and environment still exists (I-76), and a non-admin token with a stored role lacking `Manage-Flag` → 204 (I-75). |
| Any existing IT that asserts "no `Authorization` header needed" in a comment, `@DisplayName`, or Javadoc | Edit text | Text only. |

## Run order and gates

1. Unit suite (`FX-02`, `U-01` to `U-08`, plus all existing unit tests) with no Docker.
2. Integration suite tagged `integration` (Postgres and mock IdP containers): `FX-01`, `FX-03`, then `I-01` onward, then the updated existing ITs, then `X-` cases.
3. The module is not ready to archive until both suites pass with the updated existing tests; any skipped or `@Disabled` case in this plan must be reported, not silently dropped.
