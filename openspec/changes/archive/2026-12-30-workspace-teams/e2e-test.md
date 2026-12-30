> **Correction after archive:** the rule changed so that workspace create, edit, delete and every team write need an administrator or a direct Manage-Workspace; a team grants flag rights only. Journey WST-E2E-03 below is rewritten; other journeys are unchanged.

# End-to-End Test Plan

Proposal Artifact Plan marks `e2e-test` **Include** (auth/RBAC and a breaking public REST contract). The suite is `tests/e2e/workspace-teams.spec.ts` (Playwright, API-only through the `request` fixture; no browser) with helpers in `tests/e2e/support/teams.ts`. **Status: authored, not run.** Nothing in this document is a measured result. It is verified only when the exit criteria in section 3 are met against a deployed stack.

Scope kept to what a real socket adds: route registration, chain order (401, 403, then 400/404/409), the workspace write gate, team-aware flag writes, and cleanup cascades. Field-level and race cases stay in the in-process ITs (`test-plan.md`): the ID checks such as `WST-TEM-46` (collision), `WST-D-11` (body-guard variants), fail-closed 500s, logging, and migration/cascade constraints are not repeated here.

Existing specs were already updated for the breaking change (workspace writes with a non-grant token now give 403; see `access-control.spec.ts`, last journey step). They are not edited by this artifact.

## 1. Journeys

### Journey: WST-E2E-01 Administrator reads, fills, reorders and empties a team
- **GIVEN** a new workspace with no assignments, and two registered users whose identities sort differently by case
- **WHEN** the administrator reads the team, assigns Tester@Test and Developer@Dev, repeats an add, removes one assignment twice, and sends `POST` and `PUT` to `/team`
- **THEN** the empty read is 200 `{workspaceId, assignments: []}` with no `ETag`; each write is 200 with the whole team (exact keys at team and element level); order ignores case; the repeated add and the repeated remove change nothing; the user body shows `assignments: []` and `effectiveGrants: []`; `POST`/`PUT` on `/team` are 405 `application/problem+json`
- **Test:** `tests/e2e/workspace-teams.spec.ts` :: `WST-E2E-01 an administrator reads, fills, reorders and empties the team of a new workspace`
- **Covers:** WST-TEM-01, 03, 04, 05, 10, 16, 17, 18, 31

### Journey: WST-E2E-02 Team add errors and their order
- **GIVEN** a workspace, a registered user, and the seeded Admin and Developer roles
- **WHEN** the administrator adds with each parent unknown in turn, a malformed id in each of four path positions, `Admin` with all parents present, `Admin` with an unknown workspace/user/environment, removes `Admin`, and reads an unknown and a malformed team
- **THEN** unknown parents are 404; malformed ids are 400; `Admin` with all parents present is 409 whose detail mentions Admin and team; `Admin` with an unknown parent is 404 (never 409); removing `Admin` is a 200 no-op; the 404 carries `instance` = path and no internals; the team stays empty
- **Test:** `workspace-teams.spec.ts` :: `WST-E2E-02 a team add refuses unknown parents with 404, bad identifiers with 400 and Admin with 409, in that order`
- **Covers:** WST-TEM-08, 09, 12, 13, 14, 15, 20 (partly), 21, 22, 23, 49, 50, WST-D-09. The 409 detail is asserted loosely (contains `Admin` and `team`), because `test-plan.md` section 14 leaves the exact wording open.

### Journey: WST-E2E-03 A team-held Manage-Workspace grants nothing (corrected after archive)
- **GIVEN** two workspaces and a user assigned Manager@Dev through the first workspace's team, with no direct assignment
- **WHEN** it assigns through its own team and the other team, reads its own team, edits both workspaces, deletes its own, creates a workspace, and creates a role
- **THEN** every one of those is a 403 `application/problem+json` for its own path: a team manages feature flags only, so a team-held Manage-Workspace allows no workspace write and no team write; both teams and both workspaces are unchanged and no workspace was added
- **Test:** `workspace-teams.spec.ts` :: `WST-E2E-03 Manage-Workspace held only through a workspace team grants nothing: a team manages flags only`
- **Covers:** WST-TEM-24, WST-AUT-04, WST-D-14, WST-D-16 (workspace, role subset). WST-TEM-34, 35 and WST-WSP-06 (team-scoped edit) no longer apply.

### Journey: WST-E2E-04 Direct manager creates, reads, fills and deletes a workspace
- **GIVEN** a user assigned Manager@Dev directly and a registered member
- **WHEN** it creates a workspace, reads its team, assigns the member, and deletes the workspace
- **THEN** 201; team read 200 and empty; assignment 200; delete 204; the team is then 404 for the administrator; the member still exists
- **Test:** `workspace-teams.spec.ts` :: `WST-E2E-04 a manager holding Manage-Workspace directly creates, reads, fills and deletes a workspace`
- **Covers:** WST-WSP-03, WST-TEM-33, 36, WST-ROL-08

### Journey: WST-E2E-05 Callers without the right are refused first
- **GIVEN** a workspace; a Developer@Dev-only user; a token matching no user; the client-credentials token; and a client with no token
- **WHEN** each refused caller reads workspaces, then creates (empty body), edits, deletes, deletes an unknown workspace with a malformed `If-Match`, reads the team, assigns, reads an unknown team, and assigns with a malformed user id
- **THEN** the read is 200; every other request is 403 problem for its own path (never 400, 404 or 412); workspace `ETag`, list and team unchanged. The administrator gets 404/400/404 for the unknown/malformed requests. With no token the answers are 401 with a `Bearer` challenge
- **Test:** `workspace-teams.spec.ts` :: `WST-E2E-05 callers without Manage-Workspace are refused every workspace write and team route before validation or lookup`
- **Covers:** WST-WSP-01, 02, 05, 07, 10, 11, WST-AUT-05, 06, 07, 10, 11, 34, 38, 39, 42, WST-TEM-38, 39, 40, WST-ROL-07, WST-D-13 (partly)

### Journey: WST-E2E-06 A team assignment decides the next flag write, in its workspace only
- **GIVEN** Global and an empty second workspace, and a registered user with no direct assignment
- **WHEN** the user creates a flag before any assignment; the administrator assigns Developer@Dev through Global's team; the user creates in Global for Dev and for Test, creates in the second workspace for Dev, updates its flag; the administrator removes the assignment; the user creates again
- **THEN** 403, then 201 (environment `{id, name: Dev}`), 403, 403, update 200 with `ETag` `"2"`; the user body shows no team assignment; the next create after removal is 403; the second workspace owns no flag
- **Test:** `workspace-teams.spec.ts` :: `WST-E2E-06 a team assignment allows the next flag write in its workspace only, and removing it stops the next one`
- **Covers:** WST-TEM-25, 26 (create-then-update), 27 (create half), 29, 31, 47, 48, WST-FLG-14, 15

### Journey: WST-E2E-07 A team does not decide a flag owned elsewhere
- **GIVEN** a flag owned by Global in Dev, an empty second workspace, and a user assigned Developer@Dev through the second workspace's team only
- **WHEN** it updates the flag keeping Global as owner, and moves it to the second workspace
- **THEN** both are 403 problems for the flag path; the flag keeps owner, body and `ETag`
- **Test:** `workspace-teams.spec.ts` :: `WST-E2E-07 a team-only caller cannot update a flag another workspace owns, even one shared with its team, nor move one without a right there`
- **Covers:** WST-TEM-27 (update half), WST-FLG-04. The shared-flag scenario (WST-TEM-28) is covered through the owner-only decision, not by an actual share; see section 4.

### Journey: WST-E2E-08 Flag update and move by a team-only caller
- **GIVEN** a flag owned by Global in Dev, an empty second workspace, and a user assigned Developer@Dev through Global's team only
- **WHEN** it updates keeping the owner; moves to the second workspace (no right there); sends the move with a 2-character name; sends no `workspaceId` and a malformed one; the administrator sends the same missing and malformed bodies; then the user is also assigned through the second team and moves the flag
- **THEN** keep-owner 200 `"2"`; the four refusals are 403 and change nothing; the administrator gets 400 with an `errors` entry for `workspaceId`; the move is 200, `workspaceId` is the second workspace, `ETag` `"3"`. The flag is moved back by the administrator in teardown
- **Test:** `workspace-teams.spec.ts` :: `WST-E2E-08 a team-only caller updates its own workspace flag, is refused a move without a right in the target or without a readable target, and moves where it holds both`
- **Covers:** WST-TEM-26, WST-FLG-01, 02, 07, 08, 09

### Journey: WST-E2E-09 Cleanup cascades
- **GIVEN** a workspace whose team holds assignments for a user, for a survivor through a journey role, and through a journey environment, and Tester@Test for the survivor
- **WHEN** the administrator deletes the first user, the role, the environment, and finally the workspace
- **THEN** each delete is 204 and removes exactly its matching rows (4, 3, 2, then 1 left); the workspace delete is 204 (a team never blocks), its team is then 404, and the survivor and the seeded Tester role still read 200
- **Test:** `workspace-teams.spec.ts` :: `WST-E2E-09 deleting a user, a role, an environment or a workspace removes the matching team assignments`
- **Covers:** WST-TEM-41, 42, 43, 44, WST-USR-02, 07, 09, WST-WSP-24, 25

### Journey: WST-E2E-10 A re-registered identity does not regain team rights
- **GIVEN** a user with Developer@Dev through Global's team who is deleted, then the same identity registered again
- **WHEN** its token creates a flag in Global for Dev
- **THEN** 403 problem, a new user id, and Global's team holds nothing for the identity
- **Test:** `workspace-teams.spec.ts` :: `WST-E2E-10 a registered user who is deleted and registered again does not regain its team rights`
- **Covers:** WST-USR-04

## 2. Environment

- **Target:** `BASE_URL` (default in `playwright.config.ts` is the local API on port 8080). The identity provider is read from `AUTH_URL` and the client secret from `E2E_CLIENT_SECRET`, as in `support/auth.ts`. The API must run with `FEATURIX_SECURITY_IDENTITY_CLAIM=oid` (docker-compose), as for stage 1.
- **Project:** the spec runs in the `default` project (it is not in `FRESH_SPECS`; it needs the seeded Global workspace, Standard Release and the four environments, but no flag-free database). One worker, so the shared identities `e2e-user-dev` and `e2e-user-manager` never run at the same time.
- **Identities:** the bootstrap token is `request`. `access.as('userDev' | 'userManager' | 'userUnregistered')`, `reader` and `anonymous` come from the existing fixtures. **No mock-oauth2 client was added**; the three existing `oid` clients are enough.
- **Seed data and teardown:**
  - Users: registered through `access.register` (stale rows from an aborted run are removed first); `access.cleanUp` deletes every one, which cascades their team and direct assignments. Journeys that delete a user themselves tolerate the 404 in teardown.
  - Workspaces: created through the `ledger` (`e2e-<run>-` prefix) and deleted in teardown. Each owns no flag, so the delete cannot return 409. WST-E2E-04 creates one through the manager's token and deletes it itself, with an administrator `finally`.
  - Role and environment (WST-E2E-09): created through the `roles` and `ledger` fixtures, deleted in teardown (a 404 is accepted).
  - **Flags cannot be deleted.** Flag journeys therefore create flags only in the seeded Global workspace, and each is reported as an `e2e-residue` annotation (`access.postFlag`, `access.seedFlag`). The one flag a journey moves (WST-E2E-08) is moved back to Global in a `finally`, so the second workspace stays deletable. Global's team is only touched through users that are deleted in teardown.
- **Secrets:** none committed. Tokens come from the mock IdP at run time.

## 3. Exit Criteria

1. `npx playwright test --project=default workspace-teams.spec.ts` (from `tests/e2e`) passes against a rebuilt stack: all ten journeys, with the only annotations being `e2e-residue` for flags.
2. The whole `default` project still passes, so no earlier journey was disturbed (the existing workspace and access specs were updated before this artifact; they are not edited here).
3. After a run, the workspace, user, role and environment lists contain no `e2e-` row from this spec; only flags remain, as annotated.
4. A reviewer sees every journey named in section 1 as a test of the same name, with `// GIVEN`, `// WHEN`, `// THEN` comments.

**Not yet met:** none of the above has been run by this artifact. Until it is, the journeys are verified only by the in-process integration tests in `test-plan.md` (reported green in `tasks.md` 12.5, with the ID-coverage gaps listed there).

## 4. Known limits (stated, not hidden)

- **No shared-flag journey.** The API offers no share operation reachable without a second workspace owning a flag, and flags cannot be removed. WST-TEM-28 and WST-AUT-26 stay covered by the integration tests only.
- **Not covered here:** refused workspace delete with a flag (WST-TEM-45, would leave an undeletable workspace), the collision races (WST-TEM-46, WST-D-10), renamed-role cases (WST-TEM-37, WST-AUT-03: they would rename a seeded role in a shared database), logging assertions, fail-closed 500s, body-guard variants, and any latency figure (the k6 artifact owns that).
- **Assumption not verified against a running stack:** `If-Match` is sent on workspace and flag updates from a fresh `GET`. The 409 `detail` wording is asserted loosely (see WST-E2E-02).
