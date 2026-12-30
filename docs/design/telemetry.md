# Non-functional telemetry

Append only. Unmeasured figures are marked TARGET or Pending.

| Metric | Value | Target or Observed | Build / host | Date |
| :-- | :-- | :-- | :-- | :-- |
| Java tests (49 unit, 47 integration) | 96 run, 0 failed, 0 skipped | Observed (surefire and failsafe reports) | 0.1.0-SNAPSHOT, local | 2026-12-26 |
| Playwright end-to-end | 12 of 12 passed | Observed (reported by the apply session) | local | 2026-12-26 |
| Environment count | tens to low hundreds | TARGET (sizing assumption) | none | 2026-12-26 |
| Request rate | a few per minute | TARGET (sizing assumption) | none | 2026-12-26 |
| Latency | no SLO; not measured | Pending | none | 2026-12-26 |
| Java tests after UUIDv7 (50 unit, 47 integration) | 97 run, 0 failed, 0 skipped | Observed (surefire and failsafe reports) | 0.1.0-SNAPSHOT, local | 2026-12-26 |
| Playwright end-to-end after UUIDv7 | 12 of 12 passed on a fresh PostgreSQL 16 | Observed (reported by the apply session) | local | 2026-12-26 |
| Java tests after `@Version` (8 core, 12 persistence, 43 API unit, 31 API integration) | 94 run, 0 failed, 0 skipped | Observed (surefire and failsafe reports) | 0.1.0-SNAPSHOT, local | 2026-12-26 |
| Playwright end-to-end after `@Version` | 12 of 12 passed | Observed (reported by the apply session) | local | 2026-12-26 |
| Java tests after concurrent-update 409 (8 core, 12 persistence, 45 API unit, 31 API integration) | 96 run, 0 failed, 0 skipped | Observed (reported by the apply session; API unit count matches surefire reports) | 0.1.0-SNAPSHOT, local | 2026-12-26 |
| Final pre-archive Java tests | 96 run, 0 failed, 0 skipped | Observed (reported by the apply session) | 0.1.0-SNAPSHOT, local | 2026-12-26 |
| Final pre-archive Playwright end-to-end | 12 of 12 passed | Observed (reported by the apply session) | local | 2026-12-26 |
| Java tests after feature-flag-api (180 core unit; 2 persistence unit and 61 integration; 220 API unit and 180 integration) | 643 run, 0 failed, 0 errors, 0 skipped | Observed (`./mvnw verify` result recorded in feature-flag-api `test-status.md`) | 0.1.0-SNAPSHOT, local, Testcontainers `postgres:16-alpine` | 2026-12-28 |
| Feature flag list, 200 rows, filtered, p95 | _pending_ | TARGET < 150 ms (PROPOSED, not agreed; not run) | none | 2026-12-28 |
| Feature flag create, p95 | _pending_ | TARGET < 100 ms (PROPOSED, not agreed; not run) | none | 2026-12-28 |
| Feature flag update with a share add into a contended workspace, p95 | _pending_ | TARGET < 250 ms (PROPOSED, not agreed; not run) | none | 2026-12-28 |
| Java tests after user-access-control (251 core, 89 persistence, 366 API unit, 458 API integration) | 1,164 run, 0 failed | Observed (figures from user-access-control tasks.md 12.4, `./mvnw verify` reported by the apply session; not re-run here) | 0.1.0-SNAPSHOT, local, Testcontainers `postgres:16-alpine` | 2026-12-30 |
| Access lookup per guarded write or user read | one indexed statement (reasoned, not measured) | TARGET; baseline from performance-test, caching deferred (Q17) | none | 2026-12-30 |
| Guarded write latency including the lookup, p95 | _pending_ | TARGET, no value agreed; not run | none | 2026-12-30 |
| Registered users (unpaged `GET /api/v1/users`) | unknown | TARGET (sizing open question) | none | 2026-12-30 |
| Java tests after workspace-teams (260 core, 101 persistence, 392 API unit, 494 API integration) | 1,247 run, 0 failed, 0 skipped | Observed (figures from workspace-teams tasks.md 12.5, reported by the apply session; not re-run here) | 0.1.0-SNAPSHOT, local, Testcontainers `postgres:16-alpine` | 2026-12-30 |
| Playwright end-to-end after the workspace gate (existing specs) | 84 passed default project, 69 passed fresh project | Observed (figures from workspace-teams tasks.md 12.4; the new `workspace-teams.spec.ts` is not in that count) | local | 2026-12-30 |
| Access lookup per guarded request, now with a team branch (`UNION ALL`) | one indexed statement, rows bounded by assignments times eight responsibilities (reasoned, not measured) | TARGET; baseline from workspace-teams `performance-test.md`, k6 not run; caching deferred (Q17) | none | 2026-12-30 |
| Team-only flag update (body buffered up to 256 KB, parsed twice), p95 | _pending_ | TARGET, no value agreed; not run | none | 2026-12-30 |
| Workspace write and team route latency, p95 | _pending_ | TARGET, no value agreed; not run | none | 2026-12-30 |
| Users per workspace team and number of workspaces (unpaged `GET .../team`) | unknown | TARGET (sizing open question, owner Sambasiva Reddy) | none | 2026-12-30 |
