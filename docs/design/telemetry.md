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
