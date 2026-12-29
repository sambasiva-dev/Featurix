## Why

Every `/api/v1/**` route of `featurix-api` is open: it has no Spring Security dependency, and five specs record "unauthenticated access" as accepted. `openspec/config.yaml` already commits to Spring Security with JWT, and the UI and other systems are to call the API, so callers must now be authenticated.

## What Changes

- **BREAKING:** every `/api/v1/**` route (Environment, Workflow, Workspace, Feature Flag, Role and Responsibility) requires a JWT bearer token. There is no transition flag and no auth-off toggle in any profile (interview Q12).
- A token is accepted only if its signature, issuer, expiry (60 seconds leeway on `exp` and `nbf`), audience and tenant id (`tid`) are valid. Tenant and audience are each a single value set by environment variable (Q2, Q9, Q10).
- Any valid token may call any API, except POST, PUT and DELETE under `/api/v1/roles/**` (including grants), which also need `featurix-admin` in the `roles` claim. GET on roles and responsibilities needs only a valid token (Q3, Q7).
- A missing, invalid, expired, wrong-audience or wrong-tenant token returns 401. A valid token without `featurix-admin` on a role write returns 403. Both are RFC 7807 `application/problem+json` (Q7, Q15).
- Other systems obtain a token through the OAuth2 client-credentials flow, with `featurix-admin` granted as an app role (Q8). The UI also calls the API (Q2); CORS is out of scope because the dashboard is not built (Q11).
- **New endpoint:** `/actuator/health`, added with the actuator dependency (none exists today) and open without a token (Q5, Q15). OpenAPI docs stay behind authentication (Q7).
- Logging records only the failure reason, never the token. No caller-identity audit trail is added (Q13).
- Local and test infrastructure: `docker-compose.yml` (Postgres only today) gains `mock-oauth2-server` on a fixed host port (e.g. 8081) and a `featurix-api` service. Integration tests (Testcontainers, today Postgres only), contract tests and Playwright e2e (today unauthenticated) use mock tokens (Q4, Q14, Q7).
- **Open question (owner Sambasiva Reddy):** the real identity provider and its claim shape are unknown (Q1). Claim names (`tid`, `aud`, `roles`), issuer, tenant and audience are configurable, with Entra-style defaults, and must be confirmed before production.
- Out of scope: assigning users to roles, the initial-Admin bootstrap, enforcing per-environment grants on other APIs, CORS, caller-identity audit (Q11, Q13; role-api proposal deferrals). The seeded `Admin` role is unrelated to the token role `featurix-admin`; tokens do not consult stored roles or grants.

## Capabilities

### New Capabilities
- `api-authentication`: JWT validation (signature, issuer, expiry with leeway, audience, tenant), the admin-only rule for role writes, 401/403 problem+json responses, the open health endpoint, configurable claims, and token-free failure logging.

### Modified Capabilities
- `environments`: replace "Unauthenticated access to the Environment API"; requests without a valid token now get 401.
- `workflows`: replace "Unauthenticated access to the Workflow API" likewise.
- `workspaces`: replace "Unauthenticated access to the Workspace API" likewise.
- `feature-flags`: replace "Unauthenticated access to the Feature Flag API" (the accepted risk ends).
- `roles`: replace "Unauthenticated access to the Role API"; role writes need `featurix-admin`, reads need a valid token. Its scenario "deletes an unused environment without an `Authorization` header" is also superseded.

## Impact

- **Code:** `featurix-api` (security configuration, problem+json handlers for 401/403, actuator, configuration properties, `pom.xml` dependencies on Spring Security resource server and actuator). No change to `featurix-core` or `featurix-persistence` is expected.
- **Contract:** `docs/api/featurix.openapi.yaml` needs a bearer scheme, 401/403 responses and the health endpoint.
- **Tests:** existing integration tests (`AbstractFeatureFlagIT` and others, including `FeatureFlagAnonymousAccessIT` FIT-ANON-01/02, which are expected to change), per-controller `*ControllerContractTest` classes and every `tests/e2e/*.spec.ts` currently send no token and must be updated. New tests cover each acceptance case in Q15.
- **Infrastructure and config:** a new `Dockerfile` (none exists today; needed by the compose `featurix-api` service), `docker-compose.yml`, a mock-oauth2-server config file, plus environment variables for issuer, tenant and audience. These are production configuration and security settings.
- **Product ledger:** `docs/spec/dashboard-access.md` lists role-based access as "planned — nothing checks roles yet". `docs/design.md` and `docs/design/platform.md` (Auth row) and `docs/design/featurix-api.md` (accepted-risk notes) describe an unauthenticated API.
- **Risk triggers hit:** auth/RBAC/security, public REST contract (breaking), production configuration/secrets. Not hit: persistence schema, evaluation or rollout math.
- **Review:** `final-code-review` is disabled in `AGENT.md`; the self-review loop applies instead.

## Artifact Plan

| Artifact | Decision | Reason |
| :-- | :-- | :-- |
| e2e-test | Include | Auth/RBAC and breaking public REST contract: 200, 401, 403 and the open health endpoint must be checked against the running API with mock tokens. |
| performance-test | Exclude | No latency SLO exists and none was requested; the triggers hit concern correctness and security, not load. |
| business-specification | Include | Role-based access moves from planned to delivered in the product ledger, and the unauthenticated-access statements change. |
| system-architecture | Include | New security layer, actuator endpoint, mock IdP and API service in compose, and production configuration to document. |

**Review Depth:** escalated
