> **Correction after archive:** a team-held Manage-Workspace no longer edits a workspace or writes a team (those need a direct Manage-Workspace or an administrator). The scenarios `workspace_edit_team`, `team_put`, `team_delete` and `denied_team_read` below, which use a team-only Manager, are stale and the profile has not been run; they are deferred to a future requirement with the rest of the k6 work.

# Performance & Load Plan

Change: `workspace-teams`. Scripts: `tests/performance/workspace-teams.js` (new), helper `tests/performance/support/workspace-teams.js` (new). It reuses `support/auth.js` and `support/feature-flags.js` and follows the stage 1 `access-control.js` layout. No existing script was edited.

**Status: authored, not run.** No k6 run has happened. This session has no shell, so k6 could not be executed and the API could not be started. The scripts are checked by reading only, so a helper error on first run is possible. Section 4 is `_pending_` for every figure.

Sources read: `proposal.md` (Artifact Plan: performance-test Include, reason "flag and workspace writes now need an extra team-row lookup on the request path, persistence-backed with caching deferred, so latency needs a baseline"), `design.md` (the UNION ALL access query, `FlagUpdateGuardFilter`, the team routes, Risks), `test-plan.md`, `tasks.md`, the stage 1 `performance-test.md` (archived) and the existing `tests/performance/` suite.

## 1. Service Level Indicators

No latency target is agreed. Every threshold is **PROPOSED** and needs the owner's agreement before it is a gate. None has been measured. Each is encoded as a k6 threshold in `support/workspace-teams.js` (`teamThresholds`), so a breach fails the run.

Calibration. Every path here touches PostgreSQL, so the platform-wide SLOs (a 200 ms p95, a "< 0.1% errors" allowance) are not reused. The new cost per guarded request is one extra indexed branch (`workspace_team_assignments` joined by user) in the same single statement; a team-only flag update adds one placement read (the stage 1 update already read the flag's environment) plus one buffer and parse of a body of a few hundred bytes. Ceilings therefore sit at or slightly above the stage 1 ceilings for the same operation (`create_stored` 120, `update_stored` 120, `denied_*` 40, `assignment_put/delete` 150), and a ceiling much higher would hide the added cost. The `_direct` and `_bootstrap` operations run in the same iteration as in-run controls: the team cost is the team operation minus its control, reported and not gated.

| SLI | Threshold | Rationale |
| :-- | :-- | :-- |
| Failed-request rate, steady phase (`http_req_failed{phase:steady}`) | `rate==0`, 0.00% **PROPOSED** | The workload is conflict-free by design (each VU writes its own flags, workspaces and throwaway user; workspace edits omit `If-Match` and so retry rather than 412). Any 4xx or 5xx outside the declared-expected 403s is a defect, and a failed lookup must surface as 500, never as an allow. An allowance would hide that. |
| Functional checks, steady phase (`checks{phase:steady}`) | `rate==1` **PROPOSED** | Status, content type AND body on every iteration: a team-only create has the Dev `environment`; a move changes `workspaceId` to W2 and back to W; a refused move is `application/problem+json` 403; the team read holds the fixture members and the add and remove show or drop the churn user. A body that degrades under load points to shared mutable state. |
| `create_team` p95: team-only Developer creates a flag in W | < 130 ms **PROPOSED** | Profile load with team rows, buffer, parse `environmentId` and `workspaceId`, `flagWrite`, then the legacy create. Stage 1 `create_stored` is 120. |
| `update_team_same` p95: team-only update, owner unchanged | < 130 ms **PROPOSED** | Profile, placement read, buffer and parse, replay, legacy update. Stage 1 `update_stored` is 120. |
| `update_team_move` p95: team-only move W to W2, and back | < 150 ms **PROPOSED** | As above, plus the target-workspace rule, and the service locks two workspace rows in id order. |
| `create_direct` p95: control, direct Developer | < 120 ms **PROPOSED** | Same stage 1 path, now with the extra empty team branch. Compared with stage 1 `create_stored` it shows what the branch costs a caller with no team rows. |
| `update_direct` p95: control, direct Developer, body unbuffered | < 120 ms **PROPOSED** | Design step 7: a direct holder passes with the body unread. A breach here with `update_team_*` healthy would mean buffering leaked onto direct holders. |
| `create_bootstrap` p95: control, bootstrap token | < 100 ms **PROPOSED** | No query. |
| `get_open` p95: read with a valid token | < 50 ms **PROPOSED** | Reads need only a valid token and make no lookup. A breach would mean a lookup leaked onto the open path. |
| `denied_team_other_ws` p95: create owned by a workspace with no team row (403) | < 40 ms **PROPOSED** | Buffer, one lookup, no write. |
| `denied_team_move` p95: team-only move to a workspace with no team row (403) | < 50 ms **PROPOSED** | Profile, placement read, buffer and parse, no write. |
| `workspace_create_direct` p95: direct Manager creates a workspace | < 100 ms **PROPOSED** | One profile load in the chain, then a single insert. |
| `workspace_delete_direct` p95: delete of that workspace (204) | < 100 ms **PROPOSED** | One profile load, one delete statement that cascades zero team rows. |
| `workspace_edit_team` p95: team-only Manager edits W | < 100 ms **PROPOSED** | One profile load (team rule), then the update. |
| `denied_workspace_write` p95: Developer creates a workspace (403) | < 40 ms **PROPOSED** | One lookup, no write; refused before validation. |
| `team_get` p95: direct Manager reads W's team | < 80 ms **PROPOSED** | Lookup plus one unpaged joined read over `TEAM_FILLER_USERS + 3` members (default 23). Not meaningful at hundreds of members. |
| `team_put` p95: team-only Manager adds an assignment | < 150 ms **PROPOSED** | Lookup, four `FOR KEY SHARE` locks, one insert, and the team read for the response. |
| `team_delete` p95: team-only Manager removes it | < 150 ms **PROPOSED** | Same lock set, one delete, team read. |
| `denied_team_read` p95: team-only Manager reads the team (403) | < 40 ms **PROPOSED** | One lookup, no read. The accepted read asymmetry. |
| Anti-vacuity guard, every operation above (`http_reqs{phase:steady,op:*}`) | `count>0` | Not an SLI. It stops a threshold from passing on zero samples. |

Reported but **not gated**: throughput, P99, and each team-minus-control difference (`create_team` minus `create_direct`, `update_team_same` minus `update_direct`). Caching is deferred (stage 1 Q17), so every SLI describes the uncached lookup.

## 2. Scenarios

All four are defined in `tests/performance/workspace-teams.js`, selected with `PROFILE`. Soak and spike are **not run** for now: `openspec/config.yaml` says no performance environment exists.

| Scenario | Load | Duration | Purpose |
| :-- | :-- | :-- | :-- |
| smoke (`PROFILE=smoke`) | 1 VU, `constant-vus` | 30 s, first 5 s discarded | Sanity: every operation returns its expected status, content type and body, and the thresholds hold at minimum concurrency. |
| sustained (`PROFILE=sustained`) | Ramp 0 to `VUS` (default 10) over 30 s, hold 2 m, ramp down 15 s | About 3 m 15 s; the 30 s ramp-up is discarded | Baseline for the team branch, team-only update and team routes under concurrency. |
| soak (`PROFILE=soak`) | `VUS` constant | `SOAK_HOLD`, default 30 m; first 60 s discarded | Leak detection, mainly body buffers on the team-only update path. **Defined, not run.** |
| spike (`PROFILE=spike`) | 1 to `SPIKE_VUS` (default 50) in 10 s, hold 1 m, back to 1 | About 1 m 20 s; first 10 s discarded | Burst tolerance; ceilings multiplied by `SPIKE_FACTOR` (default 3, an unmeasured guess). **Defined, not run.** |

Each iteration, on flags and workspaces unique to the VU and iteration: `create_team`, `get_open`, `update_team_same`, `denied_team_move`, `update_team_move` (twice: to W2, back to W), `denied_team_other_ws`, `create_direct`, `update_direct`, `create_bootstrap`, `workspace_create_direct`, `workspace_delete_direct`, `workspace_edit_team`, `denied_workspace_write`, `team_get`, `team_put`, `team_delete`, `denied_team_read`. Setup builds the fixture and is tagged `op:seed`, `phase:seed`, so it stays out of every threshold.

Fixture (setup): workspaces W (flags and team under test), W2 (move target; the team-only developer holds Developer@Dev there), W3 (the team-only developer holds nothing), `TEAM_FILLER_WORKSPACES` filler workspaces (default 10, the team-only developer holds Tester@Test in each, so its profile load returns that many extra team rows), `TEAM_FILLER_USERS` filler members of W's team (default 20), one throwaway user per VU. The team-only developer and team-only manager have no direct assignment.

The stage 1 `access-control.js` profile is unchanged and still runs. Re-running it against this build, next to its stage 1 figures, is the cleanest read of what the team branch costs callers with no team rows; no stage 1 figure exists yet either (stage 1 was never run).

## 3. Measurement Caveats

- **Build configuration:** a packaged `featurix-api` jar (release), not `spring-boot:run` and not an IDE run. Not confirmed, nothing has been run. `_pending_`.
- **Host spec:** not recorded. `_pending_`.
- **Load generator location:** not on the machine under test. The owner's usual local setup co-locates k6, the API and PostgreSQL; figures from that are loopback figures, not comparable with a remote-generator run. Label them.
- **Warm-up discarded via:** the `phase` tag. Smoke discards the first 5 s, sustained the 30 s ramp-up, soak 60 s, spike 10 s. Thresholds read `phase:steady` samples only.
- **Measured:** across loopback to `BASE_URL` (default `http://localhost:8080`), no ingress. PostgreSQL as in `docker-compose.yml`. Plain HTTP (open item in `openspec/config.yaml`).
- **Tokens are operator-supplied** (the mock IdP has no client issuing the identity claim). Export `TOKEN_DEVELOPER`, `TOKEN_MANAGER`, `TOKEN_STORED_ADMIN`, `TOKEN_UNREGISTERED` (as for `access-control.js`) and two new ones, `TOKEN_TEAM_DEVELOPER` and `TOKEN_TEAM_MANAGER`, plus the identity claim value in each registered user's token: `IDENTITY_DEVELOPER`, `IDENTITY_MANAGER`, `IDENTITY_ADMIN`, `IDENTITY_TEAM_DEVELOPER`, `IDENTITY_TEAM_MANAGER`. None may carry the `featurix-admin` role (it skips the lookup). The two team-only identities are registered and given their team assignments by setup, never a direct one. The bootstrap token is `TOKEN_BOOTSTRAP` or minted from `TOKEN_URL`. Tokens expire (the mock issues 3600 s); mint them just before the run. No host and no token is hardcoded.
- **Disposable database required:** flags cannot be deleted, and the run registers users and creates workspaces that own flags. Reset the database between baseline runs.
- **Volume is part of the figure:** record `TEAM_FILLER_USERS` and `TEAM_FILLER_WORKSPACES` with every result. The profile row count and the team size change `team_get` and every guarded request.
- **Assumes the seeded roles and the Dev and Test environments** (pinned ids from migrations 004 and 005); setup fails if a name differs.
- **Shared workspace rows:** every VU writes flags owned by W, and moves lock W and W2 (`FOR NO KEY UPDATE`, ascending id), so W and W2 are a deliberate contention point. Team add and remove take only `FOR KEY SHARE`.
- **Cold lookup path:** every request runs the lookup; there is no cache, so only JIT and connection-pool warm-up are discarded.

## 4. Baseline Results

<!-- `_pending_` until a run actually happens. NEVER record a target as an observed result. -->

| Scenario | P95 | P99 | Error rate | Build / host | Date |
| :-- | :-- | :-- | :-- | :-- | :-- |
| smoke | _pending_ | _pending_ | _pending_ | _pending_ | _pending_ |
| sustained | _pending_ | _pending_ | _pending_ | _pending_ | _pending_ |
| soak | not run (no performance environment) | | | | |
| spike | not run (no performance environment) | | | | |

Per-operation figures for the 17 operations in section 1, and the team-minus-control differences, are `_pending_` in the same way.

## 5. Performance risks

- **Extra rows on every profile load.** The team branch returns the caller's team rows for every workspace, even on routes that cannot use them (design Risks). Measured only for one team-only developer with `2 + TEAM_FILLER_WORKSPACES` team rows. A user in hundreds of teams is **not measured**. No `EXPLAIN` has been checked for the UNION ALL; the index on `workspace_team_assignments(user_id)` is the assumed path.
- **Buffering on the team-only update path.** The body is buffered (up to 256 KB) and parsed twice. Only a body of a few hundred bytes is measured. A buffer leak would show only in the soak scenario, which is **not run**; correctness tests for release counting are in `test-plan.md` (WST-B-*), and tasks 7.1 and 8.2 record that part of that matrix was not written.
- **Unpaged team read.** Expected team size is an open question (proposal). Only about 23 members are measured.
- **Fail-closed under load is not exercised.** A failed lookup must give 500; no scenario injects database failure.
- **Collisions are not load-tested.** Team add against role, user, environment or workspace delete is asserted for allowed outcomes only in `WorkspaceTeamCollisionIT`; this profile never deletes a parent of a team row, and the two-cascade deadlock noted in the design is not exercised.
- **The 403 read asymmetry is measured, not judged.** `denied_team_read` only shows it is cheap.
- **`workspace_delete_direct` has no content-type check** (204 has no body); it checks status and an empty body.

## 6. Scripts written

- `tests/performance/workspace-teams.js`: profiles `smoke`, `sustained`, `soak`, `spike` (soak and spike not run).
- `tests/performance/support/workspace-teams.js`: fixture, the per-iteration workload with status, content type and body checks, and the threshold map.

Run (after the API and a disposable database are up and the tokens are exported):

```
PROFILE=smoke     k6 run tests/performance/workspace-teams.js
PROFILE=sustained k6 run tests/performance/workspace-teams.js
```

## 7. Run status

**Not run.** To record a baseline: start PostgreSQL and a packaged `featurix-api` with the identity claim set, mint the six tokens, run smoke, then sustained from a separate machine if one is available, and fill section 4 with build, host, location, filler sizes and date. Nothing in this file is an observed figure.

## 8. Open items

- No agreed latency target; every ceiling in section 1 is PROPOSED. Record the measured figure here before changing a ceiling.
- Team-only tokens must be minted by hand until the mock IdP gains a client issuing the identity claim (outside this artifact).
- Expected team size, teams per user and workspace count are unknown (proposal open question 1), so the volume risks in section 5 stay open.
- Soak and spike are defined but excluded by the run policy.
