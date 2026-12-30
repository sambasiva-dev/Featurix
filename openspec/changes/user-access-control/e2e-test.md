# End-to-End Test Plan

Change `user-access-control`. Playwright, API only (the `request` client, no browser), in `tests/e2e/`. New files: `users.spec.ts` (capability `users`), `access-control.spec.ts` (stored-role authorization across flags, environments, workflows, roles, users, workspaces) and `support/access.ts` (users, assignments, per-identity contexts, residue reporting). Both specs run in the `default` project; they need no freshly migrated database.

**Run status:** authored without being run (the authoring session had no shell and could not start the stack). Nothing here is a measured result until the exit criteria in section 3 have been run against the compose stack and the output recorded.

Identities: `request` = bootstrap token (`featurix-admin-client`, role `featurix-admin`); `reader` = valid token with no `oid` (client credentials, no user); `anonymous` = no header; `access.as(client)` = a token whose `oid` is the identity a journey registers (`featurix-user-*-client`, section 2).

## 1. Journeys

### Journey: Register and read a user
- **GIVEN** the bootstrap token and an unused identity
- **WHEN** it registers the identity, retrieves the user and lists users
- **THEN** 201 `application/json`, `Location` ending the user path, no `ETag`, exactly `id`, `identity`, `assignments`, `effectiveGrants`, `createdAt`, `updatedAt`, both arrays empty, `createdAt == updatedAt` in ISO-8601 UTC; the read and the list element equal the create body
- **Test:** `tests/e2e/users.spec.ts` :: `an administrator registers a user and reads it back with exactly the six user properties`

### Journey: Invalid registration
- **GIVEN** the current user count
- **WHEN** the bootstrap token posts: no `identity`, `null`, `""`, `"   "`, 256 characters, an `assignments` property, an unknown property
- **THEN** each is a 400 problem for `/api/v1/users` with an `errors` entry for the field; the user count is unchanged
- **Test:** `users.spec.ts` :: `registration rejects a bad identity, assignments and unknown properties, and stores nothing`

### Journey: Unreadable body
- **GIVEN** the bootstrap token
- **WHEN** it posts malformed JSON, and a `text/plain` body
- **THEN** each is a 400 `application/problem+json` with no stack trace
- **Test:** `users.spec.ts` :: `a malformed JSON body and a text/plain body are 400 problems`

### Journey: Identity uniqueness
- **GIVEN** a registered user with a lower-case identity
- **WHEN** the same identity is registered again, then its upper-case form
- **THEN** the repeat is a 409 problem and one such user exists; the upper-case identity is 201 and a different user
- **Test:** `users.spec.ts` :: `a duplicate identity is a 409, a differently cased identity is a second user`

### Journey: List order, unknown and malformed ids
- **GIVEN** three users with identities `…-b`, `…-a` (upper-case) and `…-c`
- **WHEN** the bootstrap token lists users, retrieves an unknown UUID and `not-a-uuid`
- **THEN** the three appear ordered ignoring case (a, b, c); unknown is a 404 problem, malformed a 400 problem, each with its own `instance`
- **Test:** `users.spec.ts` :: `users are listed by identity ignoring case, and an unknown or malformed id is 404 or 400`

### Journey: Assign Developer on Dev, repeat it
- **GIVEN** a registered user, the seeded `Developer` role and `Dev` environment
- **WHEN** the bootstrap token assigns Developer on Dev twice, then lists the user's assignments
- **THEN** both 200; one assignment `{role, environment}` with `id` and `name`; `effectiveGrants` exactly `Edit-Flag`, `Manage-Flag`, `View-Environment`, `View-Flag`, `View-Workflow`, `View-Workspace` on Dev and nothing on Test, Stage or Production; `updatedAt` unchanged by the repeat; the list equals the assignments
- **Test:** `users.spec.ts` :: `assigning Developer on Dev gives exactly the six Dev grants, and repeating it changes nothing`

### Journey: Accumulate, order, remove one
- **GIVEN** a user holding Tester on Test, Developer on Dev, Tester on Dev
- **WHEN** the bootstrap token removes Developer on Dev
- **THEN** before: `Developer@Dev, Tester@Dev, Tester@Test`, `View-Flag@Dev` once; after: 200 with `Tester@Dev, Tester@Test`, no `Manage-Flag@Dev`, `Edit-Flag@Test` kept
- **Test:** `users.spec.ts` :: `assignments accumulate, are listed by role then environment, and one removal keeps the others`

### Journey: Unknown and malformed assignment paths
- **GIVEN** a user holding Developer on Dev
- **WHEN** the bootstrap token adds and removes with an unknown user, unknown role, unknown environment, and malformed ids
- **THEN** 404 problems for the unknown ones, 400 problems for the malformed ones; the user's assignments and `updatedAt` are unchanged
- **Test:** `users.spec.ts` :: `assigning or removing with an unknown user, role or environment is 404, a malformed id is 400, and nothing changes`

### Journey: Delete a user
- **GIVEN** a user assigned Developer on Dev
- **WHEN** the bootstrap token deletes it, registers the identity again, and deletes an unknown id
- **THEN** 204 empty; the user is a 404; Developer and Dev still exist; the new user has a new `id` and no assignments; the unknown delete is 404
- **Test:** `users.spec.ts` :: `deleting a user removes its assignments only, and the identity can be registered again`

### Journey: Role and environment deletion remove assignments
- **GIVEN** a user assigned Developer on Dev, a journey role on Dev and Developer on a journey environment
- **WHEN** the bootstrap token deletes the journey role, then the journey environment
- **THEN** both 204; after the role, two Developer assignments remain; after the environment only Developer on Dev remains and no grant refers to the deleted environment
- **Test:** `users.spec.ts` :: `deleting a role removes its assignments, and deleting an environment removes the ones on it`

### Journey: Role changes and renames reach the holder
- **GIVEN** a journey role with `Edit-Flag` on a journey environment, held by a user
- **WHEN** the grant is removed from the role and the environment is renamed
- **THEN** the holder has no `Edit-Flag`; its assignment keeps the environment `id` with the new `name`
- **Test:** `users.spec.ts` :: `changing a role grant shows in its holder, and a renamed environment shows its new name`

### Journey: Users routes need a token
- **GIVEN** no `Authorization` header and an existing user
- **WHEN** a client lists users, reads one, posts a registration
- **THEN** each is a 401 problem with a `Bearer` challenge
- **Test:** `users.spec.ts` :: `the users routes refuse a request with no token with a 401 problem`

### Journey: Developer creates a flag in Dev
- **GIVEN** a registered user assigned Developer on Dev, sending a token whose `oid` is its identity
- **WHEN** it creates a flag with `environmentId` Dev
- **THEN** 201 JSON, `ETag "1"`, `Location`, the eleven flag properties, `environment` exactly `{id, name:"Dev"}`; a bootstrap read returns the same body
- **Test:** `tests/e2e/access-control.spec.ts` :: `a user holding Developer on Dev creates a flag in Dev and the response names that environment`

### Journey: Developer refused in Test, before validation
- **GIVEN** Developer on Dev only
- **WHEN** it creates a flag in Test, with no `environmentId`, in an unknown environment, and posts `{}`
- **THEN** each is a 403 problem for `/api/v1/features` (not 400), no `WWW-Authenticate`, and the flag list is unchanged
- **Test:** `access-control.spec.ts` :: `a user holding Developer on Dev is refused a flag in Test, and a bad body is refused before it is validated`

### Journey: Developer updates in Dev only
- **GIVEN** a flag in Dev and a flag in Test, both made by the bootstrap token, and Developer on Dev
- **WHEN** the user updates each with `If-Match "1"`, and both identities update an unknown flag
- **THEN** Dev: 200 with `ETag "2"`; Test: 403 and the flag is unchanged (`ETag "1"`); unknown flag: 403 for the user, 404 for the bootstrap token
- **Test:** `access-control.spec.ts` :: `a user holding Developer on Dev updates a flag in Dev, but not one in Test, and an unknown flag is 403 for it and 404 for the bootstrap token`

### Journey: Flag environment rules
- **GIVEN** a flag in Dev
- **WHEN** the bootstrap token creates without, with a malformed and with an unknown `environmentId`, and updates naming Test and naming an unknown environment
- **THEN** creates are 400 naming `environmentId` (unknown: `UNKNOWN_ENVIRONMENT`); both updates are 400 `ENVIRONMENT_IMMUTABLE`; the flag is unchanged
- **Test:** `access-control.spec.ts` :: `a flag needs a known environment, cannot change its environment, and the answers are 400 problems for the bootstrap token`

### Journey: View-only callers
- **GIVEN** a registered user with no assignments, a valid token matching no user, and the client-credentials reader token
- **WHEN** each reads flags, environments, workflows, workspaces and roles, creates a flag, and lists users
- **THEN** reads are 200; the flag create and the user list are 403 problems; no flag is stored
- **Test:** `access-control.spec.ts` :: `a registered user with no assignments, an unregistered token and a client-credentials token are view-only`

### Journey: Developer cannot administer, workspaces stay open
- **GIVEN** Developer on Dev only
- **WHEN** it posts a user, deletes a user, assigns a role, posts a role, posts and deletes an environment, posts and deletes a workflow, then posts a workspace
- **THEN** the eight administration writes are 403 problems for their own paths and nothing changed; the workspace create is 201 (and is removed by the bootstrap token)
- **Test:** `access-control.spec.ts` :: `a user holding only Developer on Dev is refused every administration write, but may still write a workspace`

### Journey: Manager reads users
- **GIVEN** a user assigned Manager on Dev
- **WHEN** it lists users, reads itself, lists its assignments, then posts a user and deletes itself
- **THEN** the reads are 200; the two writes are 403 problems; the user still exists
- **Test:** `access-control.spec.ts` :: `a user holding Manager on Dev reads the user registry but cannot write to it`

### Journey: Stored Admin is an administrator
- **GIVEN** a user assigned Admin on Dev, with a token that has no `featurix-admin`
- **WHEN** it creates an environment, a role, a user and a flag in Test
- **THEN** each is 201; the flag's `environment` is Test; the environment, role and user are deleted afterwards
- **Test:** `access-control.spec.ts` :: `a user holding the stored Admin role is an administrator: it writes environments, roles, users and flags`

### Journey: Identity is matched exactly
- **GIVEN** a user `e2e-user-dev` with Developer on Dev, a flag in Dev, and a token whose `oid` is `E2E-USER-DEV`
- **WHEN** that token updates the flag
- **THEN** 403 problem; the flag is unchanged
- **Test:** `access-control.spec.ts` :: `a token whose identity differs only in case matches no user and is refused a flag update`

### Journey: Changes decide the next write
- **GIVEN** Developer on Dev and a first flag created
- **WHEN** the assignment is removed and the same token writes; the assignment is restored and it writes; the user is deleted and it writes
- **THEN** 403, 201, 403
- **Test:** `access-control.spec.ts` :: `removing an assignment takes effect on the very next write, and deleting the user does the same`

### Journey: Environment in use by a flag
- **GIVEN** a journey environment with a flag in it, owned by Global
- **WHEN** the bootstrap token deletes the environment
- **THEN** 409 problem whose `detail` contains `NAME (Global)`; the environment still exists and the flag still shows it
- **Test:** `access-control.spec.ts` :: `an environment used by a flag is not deleted, and the 409 names the flag with its workspace`

### Journey: 401 comes first
- **GIVEN** no `Authorization` header
- **WHEN** it creates a flag, updates an unknown flag, posts an empty environment and an empty workflow
- **THEN** each is a 401 problem with a `Bearer` challenge (not 403, 400 or 404)
- **Test:** `access-control.spec.ts` :: `the flag and administration routes check the token before anything else`

### Not covered here (on purpose)
- Startup failure when `identity-claim` is unset, custom `bootstrap-role`, other identity claims (`preferred_username`, `sub`), claim shapes the mock cannot mint (array, numeric, blank), buffer release and fail-closed 500s: the deployed stack runs one configuration and the mock token endpoint cannot mint those tokens. They belong to the integration tests of `test-plan.md`.
- Concurrency (registration, assignment against role or environment delete): covered by `UserRegistrationIT`, `UserAssignmentCollisionIT`.
- Migration 007 placement of existing flags: `FeatureFlagEnvironmentMigrationIT`.
- Performance: owned by the `performance-test` artifact.

### Known gap in the existing suite (not fixed here)
This change makes `environmentId` required on flag create and update, and makes environment, workflow and role writes admin-only. The older specs `feature-flags.spec.ts`, `feature-flags-fresh.spec.ts`, `feature-flags-in-use.spec.ts` and `support/feature-flags.ts` (`flagBody`, `FlagLedger.postFlag`) build flag bodies without `environmentId` and will receive 400 until they are updated. They belong to other capabilities and were not rewritten here; the Playwright specs must be updated (add `environmentId`, assert `environment`) before the full e2e run can pass. Their admin token is the bootstrap token, so the 403 rules do not break them.

## 2. Environment

- **Target:** `BASE_URL` (default `http://localhost:8080`, in `playwright.config.ts`). Token endpoint: `AUTH_URL` (default `http://localhost:8081/featurix/token`). Start the stack with `docker compose up --build`. The API must run with `FEATURIX_SECURITY_IDENTITY_CLAIM=oid` (already set in `docker-compose.yml`) and the default bootstrap role `featurix-admin`.
- **Mock identity provider:** five clients were added to `docker/mock-oauth2-server/config.json` (the mock must be restarted to read them): `featurix-user-dev-client` (`oid` `e2e-user-dev`), `featurix-user-dev-upper-client` (`oid` `E2E-USER-DEV`), `featurix-user-manager-client` (`oid` `e2e-user-manager`), `featurix-user-stored-admin-client` (`oid` `e2e-user-stored-admin`), `featurix-user-unregistered-client` (`oid` `e2e-user-unregistered`). All carry `aud` `featurix-api`, the dev `tid` and `roles: ["reader"]`, so none is a bootstrap token. They are mapped in `support/auth.ts` (`CLIENTS`).
- **Seed data:** none beyond the seeded roles, environments and Global workspace, which are only read (ids are looked up by name, never hardcoded). Journeys register users with the identities above and assign seeded roles. Teardown: the `access` fixture deletes every user a journey registered (assignments cascade); a user left by an aborted run is removed at the next registration of the same identity; journey roles and environments are removed by the `roles` and `ledger` fixtures.
- **Residue (cannot be avoided):** the Feature Flag API has no delete, so flags created by these journeys stay in the Global workspace (names start `E2E-<run>-`), and the journey `…-flagged` environment, which a flag uses, stays too. Both are reported as `e2e-residue` annotations in the Playwright report. Run against a disposable database, not a shared one.
- **Secrets:** `E2E_CLIENT_SECRET` (placeholder default `dev`, accepted by the mock, not a credential) and `AUTH_URL`/`BASE_URL` come from the environment. No token or secret is committed.

## 3. Exit Criteria

- `docker compose down -v && docker compose up --build`, then `npx playwright test --project=default users.spec.ts access-control.spec.ts` from `tests/e2e`: all 12 tests in `users.spec.ts` and all 12 in `access-control.spec.ts` pass, and a second run on the same database passes too. **Not yet run.**
- The old flag specs listed under "Known gap" are updated and the full `fresh` then `default` run passes. **Not yet done.**
- Every journey above maps to exactly one named test, and every test opens with `// GIVEN / // WHEN / // THEN`. (Two tests, the 404/400 path journey and the view-only journey, loop over cases inside one test.)
- After a run, no user whose identity starts `e2e-` remains, and the only rows left are the flag residue named above.
- No spec hardcodes a host, port or token; `playwright.config.ts` has no global `Authorization` header.
