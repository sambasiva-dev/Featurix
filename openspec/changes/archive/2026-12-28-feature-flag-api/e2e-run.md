# E2E run: feature-flag-api

Change: `feature-flag-api`. Plan: `e2e-test.md`. Suite: `tests/e2e/` (Playwright 1.66.1, Chromium headless shell 161, one worker, `list` reporter).

**Status: run.** Not all journeys passed. The first pass is clean for every feature-flag journey. The fresh-system pass has 3 failures, all caused by test ordering on a shared database, not by application behaviour. No test or assertion was changed, and no application code was changed.

## Environment

- Database: `postgres:16-alpine`, a disposable container (`featurix-db-e2e-disposable`) started from an equivalent of the repo's `docker-compose.yml`, on host port **5434**. The repo file binds 5433, which an unrelated SSH tunnel already holds, so the repo file was not used as-is. Credentials, database name and schema are the same. The container's volume was destroyed (`down -v`) before each pass.
- API: `featurix-api-0.1.0-SNAPSHOT.jar`, built from the working tree with `./mvnw -pl server/featurix-api -am -DskipTests package` (BUILD SUCCESS). Started with `java -jar` and `FEATURIX_DB_PORT=5434`. Other settings are the defaults in `application.yml`. Listening on `http://localhost:8080`.
- `BASE_URL=http://localhost:8080`.
- Browser: `npx playwright install chromium` (downloaded this session).

## Results

| Run | Setting | Database state at start | Passed | Failed | Skipped | Total | Exit |
| :-- | :-- | :-- | --: | --: | --: | --: | --: |
| 1 (plain) | no `E2E_FRESH_DB` | freshly migrated | 88 | 0 | 9 | 97 | 0 |
| 2 (fresh) | `E2E_FRESH_DB=1` | freshly migrated, reset before the run | 94 | 3 | 0 | 97 | 1 |
| 2b (diagnostic) | `E2E_FRESH_DB=1`, only `environments`, `global-workspace`, `standard-release`, `workflows` | freshly migrated, reset before the run | 48 | 0 | 0 | 48 | 0 |

Run 2b is a diagnostic I added to find the cause of run 2's failures. It is not a replacement for run 2.

### Run 1 (plain): feature-flag journeys

- `feature-flags-fresh.spec.ts`: 1 skipped (needs `E2E_FRESH_DB=1`), as designed.
- `feature-flags-in-use.spec.ts`: 5 of 5 passed.
- `feature-flags.spec.ts`: 19 of 19 passed.
- All 9 skipped tests are the "fresh system" journeys in the other files (`environments`, `global-workspace`, `standard-release`, `workflows`), which also need `E2E_FRESH_DB=1`.

### Run 2 (fresh): failures

`feature-flags-fresh.spec.ts` ("a fresh system lists no feature flags") passed, as did every feature-flag journey.

Three failures, all in the fresh-system journeys:

1. `global-workspace.spec.ts:32`, "a fresh system lists only Global, which uses Standard Release".
   - Assertion: `expect(listed).toHaveLength(1)` at line 42.
   - Received: 30 workspaces.
2. `standard-release.spec.ts:36`, "a fresh system has Standard Release with four ordered steps and ETag "1"".
   - Assertion: `expect(listed.map((w) => w.name)).toEqual([STANDARD_RELEASE])` at line 46.
   - Received: 21 workflows, the 20 `e2e-<id>-Release path` workflows left by earlier journeys, plus `Standard Release`.
3. `workflows.spec.ts:32`, "a fresh system lists only Standard Release".
   - Assertion: `expect(listed.map((w) => w.name)).toEqual(['Standard Release'])` at line 42.
   - Received: the same 21 workflow names.

**Cause: test ordering and isolation, not application behaviour.** Every journey shares one database. The feature-flag journeys run before `global-workspace`, `standard-release` and `workflows` (Playwright runs files alphabetically, one worker). They create workspaces and workflows named `e2e-<run>-...`, so the "fresh" assertions in the later files see those rows. The API's responses match what is in the database. `playwright.config.ts` says fresh-seed journeys run before any journey that mutates seeded rows, but the new flag journeys are alphabetically earlier and break that assumption.

**Confirmation (run 2b).** On a freshly reset database, running only the four fresh-sensitive files gives 48 passed, 0 failed. The three failures do not reproduce without the earlier journeys.

**Not changed.** The fix belongs in the suite layout: fresh-seed journeys should run in their own Playwright project or file set, or the flag journeys should clean up their workspaces and workflows. That is a test-design change, which this pass was not asked to make, so it is left for the owner.

### Other observations

- No TypeScript compile or syntax errors surfaced. Playwright transpiles without type-checking, so this does not prove the types are correct. No test or helper file was edited.
- `tests/e2e/feature-flags-in-use.spec.ts` has a fifth test, "removing the only share lets the workspace be deleted", that `e2e-test.md` does not list in its journeys. It passed. `e2e-test.md` should be updated to list it.

## Cleanup

- API stopped (PID checked; nothing listening on 8080).
- Database container stopped and removed, with its volume (`down -v`). No container or volume named `featurix-e2e-disposable` remains.
- The SSH tunnel on port 5433 was not touched.
- Logs are in the session temp directory (`feature-flag-e2e-infra/`): `e2e-plain.log`, `e2e-fresh.log`, `e2e-fresh-diag.log`.

## Split run (`fresh` and `default` projects)

Purpose: fix the ordering failures recorded above by running fresh-seed journeys in their own project. No test assertion and no application code was changed. `E2E_FRESH_DB` gating is unchanged.

### Project split (`tests/e2e/playwright.config.ts`)

- `fresh` (one worker, run alone on a reset database, `E2E_FRESH_DB=1 --project=fresh`): `environments.spec.ts`, `feature-flags-fresh.spec.ts`, `global-workspace.spec.ts`, `standard-release.spec.ts`, `workflows.spec.ts`.
- `default` (one worker, excludes the `fresh` files, run after `fresh` on the same database): `environments-in-use.spec.ts`, `feature-flags.spec.ts`, `feature-flags-in-use.spec.ts`, `workflows-in-use.spec.ts`, `workspaces.spec.ts`.
- `environments.spec.ts` moved whole. Only its first `describe('fresh system')` block is fresh-sensitive. Its other tests create and delete their own environments and leave the four seeded ones alone, so they are harmless in the `fresh` project.
- Playwright `dependencies` were not used: they would re-run `fresh` against a database the default journeys had already changed.

### Environment

- Database: `postgres:16-alpine`, disposable container `featurix-db-e2e-disposable` (compose project `featurix-e2e-disposable`), host port **5434**, created fresh for this pass.
- API: `featurix-api-0.1.0-SNAPSHOT.jar` rebuilt from the working tree (`./mvnw -pl server/featurix-api -am -DskipTests package`, BUILD SUCCESS), started with `FEATURIX_DB_PORT=5434`, listening on `http://localhost:8080`.

### Results

| Project | Setting | Database state at start | Passed | Failed | Skipped | Total | Exit |
| :-- | :-- | :-- | --: | --: | --: | --: | --: |
| `fresh` | `E2E_FRESH_DB=1` | freshly migrated, no journey has run | 49 | 0 | 0 | 49 | 0 |
| `default` | none | the same database, after the `fresh` run | 48 | 0 | 0 | 48 | 0 |

Combined: 97 of 97 passed, 0 failed, 0 skipped. The three failures recorded in "Run 2 (fresh)" do not occur with this split.

Logs: `e2e-split-fresh.log` and `e2e-split-default.log` in the session temp directory (`feature-flag-e2e-infra/`).

### Cleanup

- API stopped; nothing listens on 8080.
- Container `featurix-db-e2e-disposable` and its volume removed (`down -v`).
- The `featurix-db` container on port 5433 was not touched.
- An unattached anonymous volume (`e85fc73…`, created 2026-07-28, before this pass) exists on the host. It is not from this pass and was left alone.

## I1 re-run

Purpose: re-run the split projects after decision I1. An unknown `workspaceName` on `GET /api/v1/features` (and an identifier used as the filter) is now 404 `UNKNOWN_WORKSPACE` on `workspaceName`. An empty `workspaceName` stays 400 on `workspaceName` (code `INVALID`, open item S9). The e2e assertions in `feature-flags.spec.ts` were changed for the unknown and identifier filters only (404, not 400). No other assertion or application behaviour was changed by this pass beyond I1.

### Environment

- Database: `postgres:16-alpine`, disposable container `featurix-db-e2e-i1` with volume `featurix-e2e-i1-data`, host port **5434** (not 5433). Created fresh for this pass, with the same credentials and database as the repo's `docker-compose.yml`.
- API: `featurix-api-0.1.0-SNAPSHOT.jar` rebuilt from the working tree (`./mvnw -pl server/featurix-api -am -DskipTests package`, BUILD SUCCESS), started with `FEATURIX_DB_PORT=5434`, listening on `http://localhost:8080`. The startup log has no failure; its one `ERROR` line is a benign Netty DNS-resolver fallback on macOS.
- Live check before the suite: `GET /api/v1/features?workspaceName=No such team` returned 404 `application/problem+json` with `UNKNOWN_WORKSPACE` on `workspaceName`; `?workspaceName=` returned 400 with `INVALID` on `workspaceName`.

### Results

| Project | Setting | Database state at start | Passed | Failed | Skipped | Total | Exit |
| :-- | :-- | :-- | --: | --: | --: | --: | --: |
| `fresh` | `E2E_FRESH_DB=1` | freshly migrated, no journey has run | 49 | 0 | 0 | 49 | 0 |
| `default` | none | the same database, after the `fresh` run | 48 | 0 | 0 | 48 | 0 |

Combined: 97 of 97 passed, 0 failed, 0 skipped. The unknown-filter journey (`feature-flags.spec.ts`, "the workspace filter returns owned and shared flags in name order, matched ignoring case" and the unknown and identifier assertions in the same test) passed with 404 and the empty filter passed with 400.

Logs: `e2e-fresh.log`, `e2e-default.log` and `api.log` in the session temp directory (`i1-e2e/`).

### Cleanup

- API stopped (PID 28765); nothing listens on 8080.
- Container `featurix-db-e2e-i1` removed, and its volume `featurix-e2e-i1-data` removed with it.
- The `featurix-db` container on port 5433 was not touched.
