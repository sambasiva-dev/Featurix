# Interview: enable-jwt-auth

## From the repo

- `featurix-api` (Spring Boot WebFlux) has no Spring Security dependency; every `/api/v1/**` route is open. Controllers: Environment, Workflow, Workspace, FeatureFlag, Role (incl. grants PUT/DELETE under `/api/v1/roles/{id}/grants/...`), Responsibility (GET only).
- `openspec/config.yaml` already commits to "Spring Security with JWT" and RFC 7807 `application/problem+json` errors.
- `docs/spec/dashboard-access.md` states "nothing checks roles yet"; `roles` spec (32 requirements) describes an open API.
- No actuator dependency in `featurix-api/pom.xml`, so no health endpoint exists yet.
- Integration tests: Testcontainers + Postgres only (`AbstractFeatureFlagIT`). Contract tests per controller (`*ControllerContractTest`). Playwright e2e (`tests/e2e`) calls `BASE_URL` with no auth.
- `docker-compose.yml` has only Postgres; the API is not a compose service.
- Risk triggers hit: auth/RBAC/security, public REST contract (every route now needs a token => BREAKING for existing callers), production configuration/secrets.

### Q1: What claim shape does the identity provider issue?
**A:** I don't know yet on IDP. (Default adopted: Entra-style `tid`, `aud`, `roles`; all claim names configurable. OPEN QUESTION, owner: Sambasiva Reddy -- confirm real IdP before production.)

### Q2: Required token validation
**A:** Each API is authenticated with a JWT. The API validates audience, tenant id and expiry date. APIs can be called from the UI or from another system.

### Q3: Who may call what
**A:** All APIs are allowed if the token is valid. Role and responsibilities POST, PUT and DELETE APIs require the `featurix-admin` role.

### Q4: Local/test infrastructure
**A:** Update docker compose with mock-oauth2-server for local development, integration tests and e2e tests.

### Q5: Health endpoint
**A:** Exclude the health check API from security.

### Q6: Change split
**A:** Keep this as one change.

### Q7: Proposed defaults (offered, user said "yes capture this as new openspec change" with no edits)
Issuer validated via `issuer-uri` with JWKS discovery; `roles` claim matched to `featurix-admin` without `ROLE_` prefix; admin-only = POST/PUT/DELETE under `/api/v1/roles/**` (includes grants); 401 missing/invalid token, 403 missing role, both problem+json; OpenAPI docs stay behind auth; compose adds mock-oauth2-server and a featurix-api service; integration tests use Testcontainers mock-oauth2-server; Playwright gets admin and non-admin tokens from the mock's token endpoint; contract tests get tokens or a test security setup; Review Depth escalated.

## Round 2 (user answered "accepted" to all recommended answers and to the playback)

### Q8: How do other systems get a token?
**A:** Accepted: OAuth2 client-credentials flow; `featurix-admin` granted as an app role on the token.

### Q9: Tenant and audience values
**A:** Accepted: single tenant id and single audience via env vars; mock defaults audience `featurix-api` and a fixed dev tenant GUID.

### Q10: Clock skew
**A:** Accepted: 60 seconds leeway on `exp` and `nbf`.

### Q11: CORS
**A:** Accepted: out of scope; dashboard not built.

### Q12: Existing callers / BREAKING
**A:** Accepted: BREAKING, no transition flag, no auth-off toggle in any profile.

### Q13: Audit and logging
**A:** Accepted: log only the failure reason, never the token; no caller-identity audit trail in this change.

### Q14: Compose
**A:** Accepted: add `featurix-api` and `mock-oauth2-server` services; mock token endpoint on fixed host port (e.g. 8081).

### Q15: Acceptance
**A:** Accepted: valid token 200; missing/expired/wrong-audience/wrong-tenant 401; valid non-admin 403 on role writes and 200 on reads and all other APIs; admin succeeds on role writes; `/actuator/health` open without token.

## Playback
Every `/api/v1/**` route requires a JWT whose signature, issuer, expiry, audience and tenant (`tid`) are valid. Callers are the UI or other systems. Any valid token can call any API, except POST, PUT and DELETE under `/api/v1/roles/**`, which need `featurix-admin` in the `roles` claim. Failures return 401 or 403 as problem+json. `/actuator/health` is open and is a new endpoint. Claim names and values are configurable because the IdP is unknown (open question, owner Sambasiva Reddy). Compose gains mock-oauth2-server and the API; integration tests, Playwright e2e and local development use it. One change, BREAKING for unauthenticated callers, Review Depth escalated.

**User confirmed the playback: yes ("accepted").**

## Amendment round (2026-12-29, after apply): stricter token validation

**WITHDRAWN by the user ("ignore these changes", then confirmed "Drop and revert"). Q16-Q20 below were NOT built and are NOT part of this change; the spec, design and test plan were reverted. Kept only as a record of what was considered. If wanted later, raise it as a new change.**

User request: "I want JWS algorithms validation, nbf and iat, exp and type validation as well". Scope decision: amend this same (unarchived) change, not a new one.

### Q16: Allowed JWS algorithms
**A:** Accepted: allow-list of asymmetric algorithms, configurable as `featurix.security.algorithms`, default `RS256` only. Any other algorithm (including HS256, `none`, or an ES/PS algorithm not on the list) is rejected with 401. HS256 must never be accepted.

### Q17: Required time claims
**A:** Accepted: `exp`, `nbf` and `iat` are all mandatory; a token missing any of them is rejected with 401.

### Q18: `iat` rules
**A:** Accepted: reject an `iat` more than 60 s in the future (same leeway as `exp`/`nbf`); reject `iat` after `exp`. No cap on token age or lifetime.

### Q19: `typ` header
**A:** Accepted: configurable allow-list `featurix.security.token-types`, default `JWT` and `at+jwt`, compared case-insensitively. **A missing `typ` header is rejected (401)** (user: "Reject").

### Q20: Failure reasons and logs
**A:** Accepted: add closed-set reasons `unsupported algorithm`, `unsupported type`, `missing claim`, `issued in the future`. Tokens are never logged. The 401 body stays identical across causes.
