# Performance & Load Plan

Change: `user-access-control`. Scripts: `tests/performance/access-control.js` (new), helpers `tests/performance/support/access-control.js` and `tests/performance/support/auth.js` (new). The existing `feature-flags-smoke.js`, `feature-flags-sustained.js` and `support/feature-flags.js` were edited so they still run: every `/api/v1` route needs a bearer token, and a flag needs `environmentId`.

**Status: authored, not run.** No k6 run has happened. This session has no shell, so k6 could not be executed, the API could not be started, and the scripts are verified by reading only. Section 4 is `_pending_` for every figure.

Sources read: `proposal.md` (Artifact Plan: performance-test Include, reason "every write now needs a stored-grant lookup on the request path; caching is deferred (Q17), so latency needs a baseline without it"), `tasks.md`, the existing `tests/performance/` suite, `tests/e2e/support/auth.ts`, `docker/mock-oauth2-server/config.json`, the seeded roles in `005-create-roles.yaml`, and `io.featurix.security.AccessAuthorizer` and the users controller and response records.

## 1. Service Level Indicators

No latency target is agreed for the access path. Every threshold is **PROPOSED** and needs the owner's agreement before it is treated as a gate. None has been measured. Each is encoded as a k6 threshold in `support/access-control.js` (`accessThresholds`), so a breach fails the run.

Calibration. A guarded request is the legacy operation plus one indexed lookup on a unique key (`ux_users_identity`, joined to assignments and grants), and a flag update adds one primary-key read of the flag's environment. Ceilings therefore sit near the legacy flag ceilings (`create` 100, `update` 100, `get` 50 ms, `feature-flag-api`), and the 403 paths, which do a lookup and no write, sit far below them. A platform-wide 200 ms p95 is not used: it would pass at several times the real cost. The SLOs that apply to dependency-backed paths in general (for example a "< 0.1% errors" allowance) are not reused here either; see the failed-request row.

| SLI | Threshold | Rationale |
| :-- | :-- | :-- |
| Failed-request rate, steady phase (`http_req_failed{phase:steady}`) | `rate==0`, 0.00% **PROPOSED** | The endpoints are PostgreSQL-backed, but the workload is conflict-free by design (each VU writes its own flags and its own throwaway user), so any 4xx or 5xx outside the declared-expected 403 denials is a defect. An allowance would hide a failed lookup, and a lookup failure must surface as a 500, never as an allow. |
| Functional checks, steady phase (`checks{phase:steady}`) | `rate==1` **PROPOSED** | Status, content type AND body on every iteration: flag `environment` is exactly `{id, name}` of Dev, denials are `application/problem+json` with `status` 403, user bodies carry the expected assignment and non-empty `effectiveGrants`, assignment remove drops the assignment. A body that degrades under load points at shared mutable state. |
| `create_stored` p95: Developer creates a flag in Dev | < 120 ms **PROPOSED** | Create guard filter buffers the body, one access lookup, then the legacy create (workspace and environment locks, one insert). Legacy `create` is 100. |
| `update_stored` p95: Developer updates its flag | < 120 ms **PROPOSED** | Access lookup, flag-environment read, then the legacy update. Legacy `update` is 100. |
| `get_open` p95: read with a valid token, no lookup | < 50 ms **PROPOSED** | Reads need only a valid token, so the path should be unchanged from legacy `get`. A breach would mean a lookup leaked onto the open path. |
| `create_bootstrap` p95: control, bootstrap token | < 100 ms **PROPOSED** | Allowed with no query. The difference `create_stored` minus `create_bootstrap` is the lookup cost. |
| `denied_env` p95: Developer creates in Test (403) | < 40 ms **PROPOSED** | Body buffer, one lookup, no write. |
| `denied_unregistered` p95: unregistered token creates (403) | < 40 ms **PROPOSED** | Same cost as above; an unregistered identity matches no row. |
| `users_list_admin` p95: stored administrator lists users | < 100 ms **PROPOSED** | Lookup plus one unpaged joined read over a registry of tens of users (setup users plus one throwaway user per VU). Not meaningful at thousands of users. |
| `users_get_manager` p95: Manage-Workspace holder reads one user | < 60 ms **PROPOSED** | Lookup plus one joined statement. |
| `assignment_put` p95: stored administrator adds an assignment | < 150 ms **PROPOSED** | Lookup, three row locks (user, role, environment), one insert. |
| `assignment_delete` p95: stored administrator removes it | < 150 ms **PROPOSED** | Same lock set plus one delete. |
| Anti-vacuity guard, every operation above (`http_reqs{phase:steady,op:*}`) | `count>0` | Not an SLI. It stops a threshold from passing on zero samples. |

Reported but **not gated**: throughput (iterations per second), P99, and the `create_stored` minus `create_bootstrap` difference. Section 4 records them once a run happens. Caching is deferred (Q17), so these SLIs describe the uncached lookup; a cache would be a new change with its own baseline.

## 2. Scenarios

All four are defined in `tests/performance/access-control.js`, selected with `PROFILE`. Soak and spike are **not run** for now: `openspec/config.yaml` RUN POLICY says no dedicated performance environment exists.

| Scenario | Load | Duration | Purpose |
| :-- | :-- | :-- | :-- |
| smoke (`PROFILE=smoke`) | 1 VU, `constant-vus` | 30 s, first 5 s discarded | Sanity: every operation returns its expected status, content type and body, and the thresholds hold at minimum concurrency. |
| sustained (`PROFILE=sustained`) | Ramp 0 to `VUS` (default 10) over 30 s, hold 2 m, ramp down 15 s | About 3 m 15 s; the 30 s ramp-up is discarded | Baseline figure for the uncached lookup under concurrency. |
| soak (`PROFILE=soak`) | `VUS` constant | `SOAK_HOLD`, default 30 m; first 60 s discarded | Leak detection. **Defined, not run** (RUN POLICY). |
| spike (`PROFILE=spike`) | 1 to `SPIKE_VUS` (default 50) in 10 s, hold 1 m, back to 1 | About 1 m 20 s; first 10 s discarded | Burst tolerance; p95 ceilings multiplied by `SPIKE_FACTOR` (default 3, an unmeasured guess). **Defined, not run** (RUN POLICY). |

Each iteration runs, on flags unique to the VU and iteration: `create_stored`, `get_open`, `update_stored`, `denied_env`, `denied_unregistered`, `create_bootstrap`, `users_list_admin`, `users_get_manager`, then `assignment_put` and `assignment_delete` on the VU's own throwaway user. Setup builds the fixture and is tagged `op:seed`, `phase:seed`, so it stays out of every threshold.

The legacy `feature-flags-smoke.js` and `feature-flags-sustained.js` now send the **bootstrap** token (no lookup) and `environmentId`, so their figures stay comparable to the pre-change baseline. Their thresholds were already report-only (`abortOnFail: false`) and are unchanged; they still pass `rate==0` only if every request carries a token.

## 3. Measurement Caveats

- **Build configuration:** a packaged `featurix-api` jar (release), not `spring-boot:run` and not an IDE run. Not confirmed, nothing has been run. `_pending_`.
- **Host spec:** not recorded. `_pending_`.
- **Load generator location:** not on the machine under test. This session and the owner's usual local setup co-locate k6, the API and PostgreSQL; figures from that setup are loopback figures and not comparable with a remote-generator run. Label them as such.
- **Warm-up discarded via:** the `phase` tag. Smoke discards the first 5 s, sustained the 30 s ramp-up (`WARMUP_MS` in the profile table), soak 60 s, spike 10 s. Thresholds read `phase:steady` samples only.
- **Measured:** across loopback to `BASE_URL` (default `http://localhost:8080`), no ingress. PostgreSQL as in `docker-compose.yml`. Transport is plain HTTP (open item in `openspec/config.yaml`).
- **Tokens are operator-supplied.** The mock IdP (`docker/mock-oauth2-server/config.json`) has no client that issues the configured identity claim (`oid` in `docker-compose.yml`), and this change does not edit it. Before a run, mint four tokens the API accepts (issuer, audience, tenant) and export `TOKEN_DEVELOPER`, `TOKEN_MANAGER`, `TOKEN_STORED_ADMIN`, `TOKEN_UNREGISTERED`, plus the identity claim value inside the first three as `IDENTITY_DEVELOPER`, `IDENTITY_MANAGER`, `IDENTITY_ADMIN`. The first three must NOT carry the `featurix-admin` role: a bootstrap token skips the lookup this profile measures. `TOKEN_UNREGISTERED` must not match any registered identity. The bootstrap token is `TOKEN_BOOTSTRAP` or is minted from `TOKEN_URL` (default the mock at `http://localhost:8081/featurix/token`, client `featurix-admin-client`, placeholder secret `dev`). Tokens expire (the mock issues 3600 s), so mint them just before the run. No host and no token is hardcoded.
- **Disposable database required:** flags cannot be deleted, and the run registers users. Re-runs reuse a registered identity (409 then list) but leave flags and throwaway users behind. Reset the database between baseline runs, or `users_list_admin` and the Global list drift.
- **The fixture assumes the seeded roles and the Dev and Test environments** (pinned ids from migrations 004 and 005); setup fails if a role name or environment name differs, for example after a rename.
- **Cold lookup path:** every request runs the lookup; there is no cache, so there is no cache warm-up to discard, only JIT and connection-pool warm-up.

## 4. Baseline Results

<!-- `_pending_` until a run actually happens. NEVER record a target as an observed result. -->

| Scenario | P95 | P99 | Error rate | Build / host | Date |
| :-- | :-- | :-- | :-- | :-- | :-- |
| smoke | _pending_ | _pending_ | _pending_ | _pending_ | _pending_ |
| sustained | _pending_ | _pending_ | _pending_ | _pending_ | _pending_ |
| soak | not run (RUN POLICY) | | | | |
| spike | not run (RUN POLICY) | | | | |

Per-operation figures for the ten operations in section 1, and the lookup cost (`create_stored` minus `create_bootstrap`), are `_pending_` in the same way.

## 5. Performance risks

- **Uncached lookup on every guarded write (Q17 deferred).** The read is one joined statement by unique identity; the cost grows with a user's assignment and grant rows, not with the user count. Measured here: a user with one assignment. **Not measured:** a user with many assignments, or the registry at production size (expected user count is still open, proposal open question 5). The profile uses an indexed lookup only; no `EXPLAIN` has been checked.
- **Unpaged `GET /api/v1/users`.** Like the flag list, it has no paging. Only a registry of tens of users is measured.
- **Create guard buffers the body for non-administrators** (up to 256 KB) before the controller sees it. Only small bodies are measured; an over-limit body is covered by correctness tests, not by load.
- **Assignment writes lock three rows** (`FOR NO KEY UPDATE` on the user, `FOR KEY SHARE` on role and environment). Each VU churns its own user, so contention on one user, role or environment under many concurrent admins is **not measured**; `UserAssignmentCollisionIT` asserts allowed outcomes only, not throughput or deadlock freedom.
- **Fail-closed behaviour under load is not exercised.** A lookup failure must give 500 and never an allow (covered by the `*FailClosed*` integration tests); no scenario here injects database failure.

## 6. Scripts written

- `tests/performance/access-control.js`: profiles `smoke`, `sustained`, `soak`, `spike` (soak and spike not run).
- `tests/performance/support/access-control.js`: fixture, the per-iteration workload with status, content type and body checks, and the threshold map.
- `tests/performance/support/auth.js`: bootstrap token from `TOKEN_BOOTSTRAP` or a client-credentials call to `TOKEN_URL`; required-variable helper.
- Edited: `tests/performance/support/feature-flags.js` (bearer token, `environmentId`, exported `mustCreate`); the two `feature-flags-*.js` profiles need no edit.

Run (after the API and a disposable database are up and the tokens are exported):

```
PROFILE=smoke     k6 run tests/performance/access-control.js
PROFILE=sustained k6 run tests/performance/access-control.js
```

## 7. Run status

**Not run.** The scripts have not been executed, so a helper error on first run is possible. k6 availability on the owner's machine is unknown. To record a baseline: start PostgreSQL and a packaged `featurix-api` (identity claim set), mint the tokens, run smoke, then sustained from a separate machine if one is available, and fill section 4 with build, host, location and date.

## 8. Open items

- No agreed latency target; every ceiling in section 1 is PROPOSED. Re-baseline after the first real run and record the measured figure here before changing a ceiling.
- Registered-user tokens must be minted by hand until the mock IdP gains a client that issues the identity claim; adding it is a change to `docker/mock-oauth2-server/config.json`, outside this artifact.
- Expected user count and assignments per user are unknown (proposal open question 5), so the registry-size risk in section 5 stays open.
- Soak and spike are defined but excluded by RUN POLICY.
