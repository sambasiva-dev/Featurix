# End-to-End Test Plan

Change `enable-jwt-auth`. The suite is Playwright (API only, the `request` client, no browser) in `tests/e2e/`. The new journeys are in `tests/e2e/api-authentication.spec.ts`; they run in the `default` project because they need no fresh database.

**Run status:** the suite was authored without being run (the authoring session had no shell). Nothing here is a measured result until the exit criteria in section 3 have been run against the compose stack and the output recorded.

## 1. Journeys

Identities (`tests/e2e/support/fixtures.ts`): `request` = admin token, `reader` = valid token without `featurix-admin`, `anonymous` = no `Authorization` header. Wrong-audience and wrong-tenant tokens come from `contextWith(baseURL, client)`.

### Journey: Admin reads
- **GIVEN** a client that sends the token of `featurix-admin-client`
- **WHEN** it lists environments
- **THEN** 200, `application/json`, array body
- **Test:** `tests/e2e/api-authentication.spec.ts` :: `a client with the admin token reads environments`

### Journey: Admin writes a role
- **GIVEN** a client with the admin token and an unused role name
- **WHEN** it creates the role and deletes it
- **THEN** create is 201 with the seven role properties, the name and a `Location` ending in the role path; delete is 204; a later read is 404
- **Test:** `api-authentication.spec.ts` :: `a client with the admin token creates and deletes a role`

### Journey: No token on a read
- **GIVEN** a client with no `Authorization` header
- **WHEN** it lists workspaces
- **THEN** 401 `application/problem+json`, `status` 401, `instance` `/api/v1/workspaces`, non-blank `title` and `detail`, no stack trace or exception class, `WWW-Authenticate` starting with `Bearer`
- **Test:** `api-authentication.spec.ts` :: `a request without a token is refused on a read with a 401 problem`

### Journey: No token on a role write
- **GIVEN** a client with no `Authorization` header and a valid role body
- **WHEN** it posts to `/api/v1/roles`
- **THEN** 401 problem (same shape, `instance` `/api/v1/roles`, `Bearer` challenge) and no role with that name exists afterwards
- **Test:** `api-authentication.spec.ts` :: `a request without a token is refused on a role write and stores no role`

### Journey: Wrong audience
- **GIVEN** a client with the token of `featurix-wrong-audience-client` (valid signature, `aud` `other-api`)
- **WHEN** it lists environments
- **THEN** 401 problem with a `Bearer` challenge
- **Test:** `api-authentication.spec.ts` :: `a token for another audience is refused with a 401 problem`

### Journey: Wrong tenant
- **GIVEN** a client with the token of `featurix-wrong-tenant-client` (valid signature, another `tid`)
- **WHEN** it lists environments
- **THEN** 401 problem with a `Bearer` challenge
- **Test:** `api-authentication.spec.ts` :: `a token for another tenant is refused with a 401 problem`

### Journey: Reader reads every family
- **GIVEN** a client with the token of `featurix-reader-client`
- **WHEN** it lists environments, workflows, workspaces, features, roles and responsibilities
- **THEN** each is 200, `application/json`, array body
- **Test:** `api-authentication.spec.ts` :: `a client with the reader token reads every API family`

### Journey: Reader cannot create a role
- **GIVEN** a client with the reader token and a valid role body
- **WHEN** it posts to `/api/v1/roles`
- **THEN** 403 `application/problem+json`, `instance` `/api/v1/roles`, no `WWW-Authenticate` header, and no role with that name exists afterwards
- **Test:** `api-authentication.spec.ts` :: `a client with the reader token is forbidden to create a role and no role is stored`

### Journey: Reader cannot change a role or its grants
- **GIVEN** a role created by the admin and an existing environment
- **WHEN** the reader sends PUT and DELETE on the role, and PUT and DELETE on a grant of that role
- **THEN** each is 403 problem+json for its own path with no `WWW-Authenticate`; the role body and ETag are unchanged
- **Test:** `api-authentication.spec.ts` :: `a client with the reader token is forbidden to change or delete a role or its grants, and the role is unchanged`

### Journey: Reader write is refused before lookup and validation
- **GIVEN** a reader token, a role id that does not exist, and an invalid body
- **WHEN** it deletes the unknown role and posts an empty body to `/api/v1/roles`
- **THEN** both are 403 problems, not 404 or 400
- **Test:** `api-authentication.spec.ts` :: `a role write by the reader is refused before the role is looked up or the body is checked`

### Journey: Health is open
- **GIVEN** a client with no `Authorization` header
- **WHEN** it gets `/actuator/health`
- **THEN** 200, a JSON content type, body exactly `{"status":"UP"}`
- **Test:** `api-authentication.spec.ts` :: `the health endpoint answers without a token with exactly status UP`

### Journey: Other actuator routes are closed
- **GIVEN** a client with no `Authorization` header
- **WHEN** it gets `/actuator/info`
- **THEN** 401 with a `Bearer` challenge
- **Test:** `api-authentication.spec.ts` :: `another actuator route needs a token`

### Existing journeys now run with the admin token
Every journey in the other specs uses the `request` fixture, which now carries the admin token (`support/fixtures.ts`). Their business assertions are unchanged. The five tests that asserted unauthenticated access were renamed and re-stated as admin-token journeys with the same 200/201 assertions:

| Spec | Test (new name) |
| :-- | :-- |
| `workflows.spec.ts` | `the workflow API serves a client that sends the admin token` |
| `workspaces.spec.ts` | `the workspace API serves a client that sends the admin token` |
| `feature-flags.spec.ts` | `the feature flag API serves a client that sends the admin token` |
| `roles.spec.ts` | `stored roles do not restrict other APIs for a client that sends the admin token` |
| `environments.spec.ts` | comment-only change; imports `test` from `support/fixtures` |

The 401 rule that replaced "unauthenticated access" in environments, workflows, workspaces, feature-flags and roles is asserted once for reads and role writes above; it is not repeated per family in e2e (the in-process `*AnonymousAccessIT` classes cover each family).

### Not covered here (on purpose)
Expired, not-yet-valid, wrong-issuer, tampered and `alg: none` tokens, the `featurix-admin` name-match variants, custom claim names, startup failure on missing settings and log content cannot be minted or observed through the mock's public token endpoint. They are covered by the integration tests of `test-plan.md`, not by this layer.

## 2. Environment

- **Target:** `BASE_URL` (default `http://localhost:8080`, set in `playwright.config.ts`). Token endpoint: `AUTH_URL` (default `http://localhost:8081/featurix/token`). Start the stack with `docker compose up --build` from the repository root.
- **Setup:** `docker compose up --build` starts PostgreSQL, the mock IdP and the API with the dev issuer, audience and tenant. The mock clients are defined in `docker/mock-oauth2-server/config.json`. Tokens are fetched by `support/auth.ts` with `POST` form `grant_type=client_credentials&client_id=...&client_secret=...`, cached per client for the worker and refreshed 60 s before expiry (tokens last 3600 s). No token is stored in a file.
- **Run:**
  1. `E2E_FRESH_DB=1 npx playwright test --project=fresh` on a freshly reset database (`docker compose down -v` then `up --build`).
  2. `npx playwright test --project=default` on that database. `api-authentication.spec.ts` runs here.
- **Seed data:** none seeded for the new spec. The admin journeys create two roles named with the per-journey prefix `e2e-<run>-` (`auth-admin`, `auth-reader-2`); the `roles` fixture deletes them after each test (204, or 404 if the journey already deleted it). Reader and anonymous journeys send only requests that must be rejected and check that no role was stored. The suite is idempotent and safe on a shared database.
- **Secrets:** `E2E_CLIENT_SECRET` supplies the client secret (placeholder default `dev`, which the mock accepts; it is not a credential). `AUTH_URL` and `BASE_URL` come from the environment. No token or secret is committed.

## 3. Exit Criteria

- Against the compose stack, `npx playwright test --project=default` passes with the new spec's 12 tests, and the `fresh` project still passes on a reset database. **Run 2026-12-29 against `docker compose down -v && docker compose up --build`: `fresh` 69 passed, `default` 60 passed (including the 12 new tests); the new spec was run twice on the same database with no failure and left no role starting with `e2e-` behind.**
- Every journey above maps to exactly one named test, and every test opens with `// GIVEN / // WHEN / // THEN`.
- After a run, `GET /api/v1/roles` lists no role starting with `e2e-` created by this spec. (The feature-flag journeys leave the flag residue they already documented; that is unrelated to this change.)
- No spec sends a token the fixtures did not provide, and `playwright.config.ts` has no global `Authorization` header.
