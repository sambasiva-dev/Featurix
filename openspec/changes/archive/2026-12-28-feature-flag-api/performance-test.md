# Performance & Load Plan

Change: `feature-flag-api`. Scripts: `tests/performance/feature-flags-smoke.js`, `tests/performance/feature-flags-sustained.js`, shared helpers in `tests/performance/support/feature-flags.js`.

**Status: authored, not run.** No k6 run has happened. This session has no shell, so k6 could not be executed and the API and database could not be started. Section 4 is `_pending_` for every figure.

Sources read: `proposal.md` (Artifact Plan: performance-test Include; no latency target stated), `design.md` (D3, D4, D5, D8; Risks), `specs/feature-flags/spec.md` (create, list, update, and the "Feature flag writes are safe against concurrent workspace deletion" requirement), `test-status.md`, `mutation-results.md`, `openspec/config.yaml` (rules for `performance-test`), `openspec/standards.md` (k6 in `tests/performance/`), and the implementation under `server/featurix-api/src/main/java/io/featurix/featureflag/` and `server/featurix-persistence/src/main/java/io/featurix/featureflag/repository/`.

Existing performance suites: **none.** `tests/performance/` did not exist before this change. The scripts therefore follow the structure of the e2e suite (`tests/e2e/support/feature-flags.ts`): the same paths, request bodies, and run-scoped names.

## 1. Service Level Indicators

No latency target is agreed for the Feature Flag API. Every threshold below is **PROPOSED** and needs the owner's agreement before it is treated as a gate. None has been measured. Each is encoded as a k6 threshold in `support/feature-flags.js` (`sliThresholds`), so a breach fails the run.

Thresholds are calibrated to what these endpoints should achieve: single-row reads and writes and small filtered lists on PostgreSQL. A platform-wide 200 ms p95 would pass at many times the real cost, so it is not used.

| SLI | Threshold | Rationale |
| :-- | :-- | :-- |
| Unexpected-status rate, steady phase (`http_req_failed{phase:steady}`) | `rate==0`, that is 0.00% **PROPOSED** | The workload is conflict-free by design: each VU writes its own flags, names are unique, and If-Match carries the current ETag. The endpoints touch PostgreSQL, but any 4xx or 5xx under this workload is a defect, so no allowance is given. |
| Functional checks, steady phase (`checks{phase:steady}`) | `rate==1` **PROPOSED** | Covers status codes, the ETag progression, and the list of the seeded workspace returning exactly the seeded count. |
| `create` p95 (`http_req_duration{op:create}`) | < 100 ms **PROPOSED** | One lock statement on two rows, a visible-name query, one insert, and a share insert, in one transaction. |
| `get` p95 | < 50 ms **PROPOSED** | One flat-row read by primary key. |
| `update` p95, no workspace lock (status and value only) | < 100 ms **PROPOSED** | Version guard and one update; the update path does not lock a workspace row (D4). |
| `update_share` p95, locks the target row (D4) | < 250 ms **PROPOSED** | Every VU shares into the same target workspace B, so this path serialises on B's row. This is the contention SLI. |
| `list_seeded` p95, filtered list of 200 rows | < 150 ms **PROPOSED** | Measures the unpaged list at a fixed volume (section 5.1). |
| `list_global` p95, unfiltered Global default (smoke only) | < 150 ms **PROPOSED** | Its size is whatever Global holds. Meaningful only on a clean database. |
| Anti-vacuity guard, each gated operation (`http_reqs{phase:steady,op:*}`) | `count>0` | Not an SLI. It stops a threshold from passing on zero samples. |

Reported but **not gated**: throughput (iterations per second) and the response size of the unpaged list. Neither has an agreed basis to gate on yet.

## 2. Scenarios

Two profiles are written. Spike and soak are not written and not run: `openspec/config.yaml` RUN POLICY excludes them because no dedicated performance environment exists.

| Scenario | Load | Duration | Purpose |
| :-- | :-- | :-- | :-- |
| smoke | 1 VU (`constant-vus`) | 30 s, first 5 s discarded as warm-up | Sanity: every operation returns its expected status, and the proposed thresholds hold at minimum concurrency. Includes the Global default list. |
| sustained | Ramp 0 to 10 VUs over 30 s, hold 10 VUs for 2 m, ramp down over 15 s (`ramping-vus`) | About 3 m 15 s; the 30 s ramp-up is discarded as warm-up | Baseline figure under contention: all VUs share into one target workspace B. |
| soak | Not run | n/a | Excluded by RUN POLICY (`openspec/config.yaml`). |
| spike | Not run | n/a | Excluded by RUN POLICY (`openspec/config.yaml`). |

Each iteration (both profiles) runs one lifecycle on a flag unique to that VU and iteration: create in workspace A, get, update status and value, share into B (`update_share`), unshare, then the seeded list of C. Smoke also calls the Global default list. The fixture (two environments, a workflow, three workspaces, and 200 flags owned by C) is built in `setup()`. It is tagged `op:seed` and phase `seed`, so it stays out of every threshold.

## 3. Measurement Caveats

- **Build configuration:** the intent is a packaged `featurix-api` jar (the `spring-boot-maven-plugin` is in `server/featurix-api/pom.xml`), not `spring-boot:run` and not an IDE run. The build command has not been run in this session, so it is not confirmed.
- **Host spec:** not recorded. Nothing has been measured. `_pending_`.
- **Load generator location:** the same machine as the API and the database. This is a local session, so the template's "not on the machine under test" cannot be met. Figures from this setup are loopback figures and are not comparable to a remote-generator run.
- **Warm-up discarded via:** the `phase` tag. Steady samples only: smoke discards the first 5 s, and sustained discards the 30 s ramp-up (`WARMUP_MS`).
- **Measured:** across loopback to `BASE_URL` (default `http://localhost:8080`), with no ingress. The database is PostgreSQL as defined in `docker-compose.yml` (`localhost:5433`).
- **Disposable database required:** the API has no flag delete, and a workspace that owns or shares a flag cannot be deleted (409). Every run leaves its flags behind. Run against a database that can be reset, or the Global list in smoke will drift between runs.
- **Growth during the run:** workspace A gains one flag per iteration, and the sustained run creates many. A's list is not an SLI. The measured list is C, which is never written during the run.

## 4. Baseline Results

<!-- `_pending_` until a run actually happens. NEVER record a target as an observed result. -->

| Scenario | P95 | P99 | Error rate | Build / host | Date |
| :-- | :-- | :-- | :-- | :-- | :-- |
| smoke | _pending_ | _pending_ | _pending_ | _pending_ | _pending_ |
| sustained | _pending_ | _pending_ | _pending_ | _pending_ | _pending_ |

Per-operation figures (create, get, update, update_share, list_seeded, and list_global in smoke) are `_pending_` in the same way. P99 is reported, not gated.

## 5. Performance risks

### 5.1 Unpaged list over a shared table (`GET /api/v1/features`)

- **What it does.** The list has no paging and no limit. `FeatureFlagRepository.findFlagsUsingWorkspace` (`server/featurix-persistence/.../FeatureFlagRepository.java`, lines 64 to 74) returns one row per flag-and-share pair for every flag the selected workspace owns or has shared in, ordered by `name COLLATE "C"`. The mapper then groups the rows by flag. The unfiltered call defaults to Global, so Global has the same exposure.
- **Why it is a risk.** Response size and query work grow with the number of flags visible to one workspace. Shared rows multiply the join rows: a flag with 50 shares (the cap, F6) contributes 50 rows. The order is a sort over the union by `name COLLATE "C"`. I did not verify with `EXPLAIN` whether the plan sorts in memory, so that is an open check (section 5.1). The spec states that the list is "without paging" (`specs/feature-flags/spec.md`, list requirement). This is a spec decision, and this change does not alter it.
- **Measured here.** Only the 200-row case, through `list_seeded` (proposed p95 < 150 ms). **Not measured:** any volume beyond 200, and any shared-row fan-out. Figures are `_pending_`.
- **Recommended mitigation.** A follow-up change, not this one: keyset paging on `(name COLLATE "C", id)` with `limit` (proposed default 50, maximum 200) and an opaque cursor. Before that is designed, measure the current list at 1,000 and 10,000 flags by raising `SEED_FLAGS` on a disposable database, and check the plan with `EXPLAIN` on the union query. The paging decision needs the user's approval because it changes the spec. Until then the risk is recorded here, and the 200-row SLI is the only gate.

### 5.2 Lock contention on update and share (design D4)

- **What it does.** A share-add, an owner change, or a name change takes `FOR NO KEY UPDATE` on each affected workspace row, in ascending id order (`FeatureFlagService.lockAndCheckUpdate`, lines 242 to 266; create at lines 214 to 219). The lock is held through the visible-name query, the version re-read, the flag save, and the share replace, all in one transaction. Every writer that shares into the same target therefore serialises on that target's row, and each lock is held for the length of the whole write.
- **Why it is a risk.** Lock wait grows with the number of concurrent writers into one target. An update without If-Match retries up to 10 times on a version conflict (D7), and each retry is a new transaction that re-locks.
- **What the workload measures.** `update_share` under sustained load: every VU writes into B, so the contention is on B's row alone. Each VU writes its own flag, so version conflicts are not expected in this workload and the failure gate (`http_req_failed`) would catch any that occurred.
- **What is not covered.** Owner change and rename are not in the load mix. They lock the old owner, the new owner, and every submitted share, up to 52 rows. That is the worst case, and it is not measured. Correctness of these paths is covered by the race tests (`RACE-01` to `RACE-10`, `test-status.md`), which prove outcomes and not throughput.
- **Recommended mitigation.** Measurement first. If `update_share` breaches its proposed p95 under the sustained profile, the first step is to shorten the locked span: fewer statements between the lock and the commit, and a single statement in place of the share DELETE and INSERT. The lock sets themselves are the correctness design (D4), so they are not changed for speed without a design change. Owner-change contention needs its own scenario before release if it becomes a concern. Control-plane volume is low, so this is the risk the design already records (`design.md`, Risks).

## 6. Scripts written

- `tests/performance/support/feature-flags.js`: shared helpers. Paths and request bodies mirror `tests/e2e/support/feature-flags.ts`. Builds the fixture in `setup()`, runs the lifecycle, the seeded list, and the Global list, and builds the threshold map.
- `tests/performance/feature-flags-smoke.js`: smoke profile (1 VU, 30 s, 5 s warm-up discarded).
- `tests/performance/feature-flags-sustained.js`: sustained profile (ramp to 10 VUs, hold 2 m, ramp down; 30 s warm-up discarded). Overridable through `VUS`, `HOLD`, `SEED_FLAGS`, `WARMUP_MS`, and `BASE_URL`.

Run commands, for the owner's local session after the API and database are up:

```
k6 run tests/performance/feature-flags-smoke.js
k6 run tests/performance/feature-flags-sustained.js
```

The scripts have not been executed. They were written against the implemented endpoints and checked by reading only.

## 7. Run status

**Not run.** Reasons, in the order found:

1. This session has no shell tool, so `k6` cannot be executed, and the API and database cannot be started.
2. `openspec instructions performance-test --change feature-flag-api --json` could not be run for the same reason. This artifact follows `openspec/schemas/sdlc-workflow/templates/performance-test.md` and the `performance-test` rules in `openspec/config.yaml`.
3. An attempt to check whether k6 is installed (`/opt/homebrew/bin`, `/usr/local/bin`) was denied by the sandbox (external-directory rule). Whether k6 is installed is therefore unknown.

To run the smoke profile: start PostgreSQL from `docker-compose.yml`; build and start the packaged `featurix-api`; confirm `curl` reaches `http://localhost:8080/api/v1/features`; then run the smoke command above. Record the output and fill section 4.

## 8. Open items

- **No agreed latency target.** Every threshold in section 1 is PROPOSED. The owner should agree them, or change them, after the first measured run.
- **The list has no paging.** Section 5.1's mitigation needs a spec decision before any work starts.
- **Scripts are unexecuted.** They are verified by reading only. The first run may find a helper error.
- **Spike and soak are excluded** by RUN POLICY, so no evidence is gathered on burst tolerance or long-run leaks.
