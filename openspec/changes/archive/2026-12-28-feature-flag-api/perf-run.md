# Performance run: feature-flag-api

Change: `feature-flag-api`. Profile run: smoke only (`tests/performance/feature-flags-smoke.js`). The sustained profile was **not run** in this pass.

**Status: smoke passed on the final run.** The thresholds are still **PROPOSED**. None is agreed, and none was changed. They are the values in `tests/performance/support/feature-flags.js` (`SLI_P95_MS`) and the steady-state rules in `sliThresholds()`. A single 30-second, one-VU run on a laptop is a smoke check, not a baseline.

## Environment

- k6 v2.2.0 (darwin/arm64), at `/opt/homebrew/bin/k6`, already installed. Nothing was installed.
- API: the same local `featurix-api` jar used for the e2e run, on `http://localhost:8080`, against a disposable Postgres 16 container on port 5434. The database was destroyed and recreated before each attempt, so every attempt started clean.
- Profile: smoke, `constant-vus`, 1 VU, 30 s, `SEED_FLAGS` default 200, `WARMUP_MS` default 5000.

## Attempts

| Attempt | Outcome | k6 exit | Cause |
| :-- | :-- | --: | :-- |
| 1 | `setup()` aborted; no load ran | 107 | Helper bug: `flagBody()` already returns a JSON string, and `mustCreate()` serialised it again. The seed flag POST got a quoted string, and the API answered 400 "Request body must be a JSON object." |
| 2 | Load ran; `checks{phase:steady}` failed at 88.88% | 99 | Helper bug: `listSeeded()` passed the filter as `reqParams(..., { params })`. k6 has no request-level query option and ignored it, so the request listed the unfiltered Global default. Its length (0) never matched the seed count (200). The `list_seeded` latency in this attempt measured the wrong endpoint. |
| 3 | **All thresholds passed** | **0** | Final run, after both helper fixes. |

Attempt 2 was confirmed with a scratch script in the session temp directory: with the filter in the URL the seeded workspace returns 5 of 5 when seeded with 5, and the check passes.

## Helper fixes (test code only; no threshold, assertion or application code changed)

1. `tests/performance/support/feature-flags.js`, `mustCreate()`: serialise only when the body is not already a string (`typeof body === 'string' ? body : JSON.stringify(body)`). Fixes attempt 1.
2. `tests/performance/support/feature-flags.js`, `listSeeded()`: the filter is put in the URL (`?workspaceName=<encoded name>`) and the `params` option is no longer passed. Fixes attempt 2. `reqParams()` still accepts a `params` argument that k6 ignores; nothing else uses it.

These are the only edits in `tests/performance/`. The owner should review them, because they change what the smoke profile measures.

## Final run (attempt 3): summary

- Exit code 0. Every threshold passed.
- Checks: 14958 of 14958 passed (100.00%). Every check is listed below as passing.
- HTTP: 11840 requests, 0 failed (0.00%). Steady phase: 9991 requests, 0 failed.
- Iterations: 1662 complete, 0 interrupted.

Per-operation steady-state counts and p95:

| Operation | Steady requests | p95 (measured) | Proposed ceiling | Result |
| :-- | --: | --: | --: | :-- |
| create | 1427 | 4.45 ms | < 100 ms | pass |
| get | 1427 | 1.40 ms | < 50 ms | pass |
| update | 2854 | 4.79 ms | < 100 ms | pass |
| update_share | 1427 | 6.84 ms | < 250 ms | pass |
| list_seeded | 1428 | 4.80 ms | < 150 ms | pass |
| list_global | 1428 | 1.95 ms | < 150 ms | pass |

Threshold results, as k6 reports them:

| Threshold | Measured | Result |
| :-- | :-- | :-- |
| `checks{phase:steady}` `rate==1` | 100.00% | pass |
| `http_req_failed{phase:steady}` `rate==0` | 0.00% | pass |
| `http_req_duration{phase:steady,op:create}` `p(95)<100` | 4.45 ms | pass |
| `http_req_duration{phase:steady,op:get}` `p(95)<50` | 1.40 ms | pass |
| `http_req_duration{phase:steady,op:list_global}` `p(95)<150` | 1.95 ms | pass |
| `http_req_duration{phase:steady,op:list_seeded}` `p(95)<150` | 4.80 ms | pass |
| `http_req_duration{phase:steady,op:update_share}` `p(95)<250` | 6.84 ms | pass |
| `http_req_duration{phase:steady,op:update}` `p(95)<100` | 4.79 ms | pass |
| `http_reqs{phase:steady,op:*}` `count>0` (all six ops) | 1427 to 2854 each | pass |

All nine named checks passed on every iteration: create 201, get 200, update 200, share 200, unshare 200, seeded list 200, seeded list exactly the seed count, Global list 200, and Global list is an array.

## Not run

- **Sustained profile** (`tests/performance/feature-flags-sustained.js`): not run, by instruction for this pass.
- Results are one 30-second, single-VU run. They say nothing about capacity or concurrency.

## Cleanup

- API stopped, and nothing listens on 8080.
- Disposable database container and volume removed.
- k6 logs are in the session temp directory: `k6-smoke.log` (attempt 1), `k6-smoke-run2.log` (attempt 2), `k6-smoke-run3.log` (attempt 3).

## Re-run: smoke, thresholds non-gating (split pass)

Change: thresholds are now **report-only**. `tests/performance/feature-flags-smoke.js` and `feature-flags-sustained.js` declare each threshold as `{ threshold: <expression>, abortOnFail: false }`, and each file's header says the thresholds are PROPOSED and non-gating until a baseline is agreed. No threshold value was changed. `support/feature-flags.js` is unchanged. The sustained profile was not run.

### Environment

- k6 v2.2.0, the same local `featurix-api` jar (rebuilt from the working tree), on `http://localhost:8080`.
- Disposable `postgres:16-alpine` container on port 5434, created fresh for this run, with its volume removed afterwards.

### Result: smoke (`BASE_URL=http://localhost:8080 k6 run tests/performance/feature-flags-smoke.js`)

- k6 exit code **0**. Every threshold passed. Log: `k6-smoke-split.log` in the session temp directory.
- Checks: 17388 of 17388 passed (100.00%).
- HTTP: 13730 requests, 0 failed. Steady phase: 11895 requests, 0 failed.
- Iterations: 1932 complete, 0 interrupted.

| Operation | Steady requests | p95 (measured) | Proposed ceiling | Result |
| :-- | --: | --: | --: | :-- |
| create | 1699 | 2.93 ms | < 100 ms | pass |
| get | 1699 | 0.80 ms | < 50 ms | pass |
| update | 3398 | 3.06 ms | < 100 ms | pass |
| update_share | 1699 | 4.15 ms | < 250 ms | pass |
| list_seeded | 1700 | 5.06 ms | < 150 ms | pass |
| list_global | 1700 | 1.13 ms | < 150 ms | pass |

### Limit of "non-gating" (open)

`abortOnFail: false` stops a threshold miss from aborting the run. It does not stop k6 from returning a failing exit code (99) when a threshold is missed: k6 v2.2.0 has no script-level setting for that, and `--no-thresholds` also stops the thresholds from being computed. Until a baseline is agreed, the runner should map exit 99 to a warning, or the owner should choose another approach. This is not implemented in this pass.

### Cleanup

- API stopped; nothing listens on 8080.
- Disposable database container and volume removed.
