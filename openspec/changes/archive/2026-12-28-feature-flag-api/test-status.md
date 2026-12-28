# Test status: feature-flag-api

Task 7.2 (`task-49`). Every test ID in `test-plan.md` is listed below with the class that implements it and its status
in the last full `./mvnw verify` run (see the result line at the end). Status values:

- **Pass**: implemented and passing in the full suite.
- **Partial**: passing, but the plan's full assertion is not yet provable as written. The gap is named.
- **Mechanism only**: passing with stubs; the real database path is not exercised for that scenario.
- **Service level only**: proven in the service tests; no HTTP-level test in this change.
- **Accepted risk**: passing only while the API is unauthenticated.
- **Pinned gap**: a test that records a designed gap; it passes by design.

Test IDs are not tagged in the code, so each row names the class that implements the range. Those classes were
recorded when groups 1 to 6 were marked done.

## Core (`featurix-core`, unit)

| IDs | Class | Status |
| :-- | :-- | :-- |
| CORE-NAME-01 to CORE-NAME-09 | `FeatureFlagNameRulesTest` | Pass |
| CORE-DESC-01 to CORE-DESC-06 | `FeatureFlagDescriptionRulesTest` | Pass |
| CORE-OWN-01 to CORE-OWN-04, CORE-BODY-01, CORE-BODY-02, CORE-SHARE-01 to CORE-SHARE-03 | `FeatureFlagOwnerAndShapeTest` | Pass |
| CORE-VAL-01 to CORE-VAL-20 | `FeatureFlagValueTest`, `FeatureFlagValueTypesTest` | Pass |
| CRON-01 to CRON-12 | `UnixCronExpressionTest` | Pass |
| CORE-STATUS-01 to CORE-STATUS-04 | `FeatureFlagStatusTest` | Pass |
| CORE-EXC-01 | `WorkspaceInUseExceptionTest` | Pass |

## Persistence (`featurix-persistence`, integration)

| IDs | Class | Status |
| :-- | :-- | :-- |
| PIT-MIG-01 to PIT-MIG-14 | `FeatureFlagMigrationIT` (PIT-MIG-13 runs in a disposable container) | Pass |
| PIT-KEY-01 | `FeatureFlagKeyIT` | Pinned gap (no database backstop for shared-in clashes; by design) |
| PIT-JSON-01 to PIT-JSON-05 | `FeatureFlagValueJsonIT` (PIT-JSON-01 is the D2 gate and passed) | Pass |
| PIT-REPO-01, PIT-REPO-02, PIT-NAMES-01, PIT-LIST-03 | `FeatureFlagRepositoryIT` | Pass |
| PIT-VIS-01 to PIT-VIS-05 | `FeatureFlagVisibilityIT` | Pass |
| PIT-LIST-01, PIT-LIST-02, PIT-GET-01 | `FeatureFlagListQueryIT` | Pass |

## API unit and contract (`featurix-api`)

| IDs | Class | Status |
| :-- | :-- | :-- |
| MAP-01, MAP-02 | `FeatureFlagMapperTest` | Pass |
| SVC-01 to SVC-19, SVC-21 to SVC-34 | `FeatureFlagServiceTest` | Pass |
| SVC-20 (S76) | `FeatureFlagServiceTest` | **Mechanism only**: 11 attempts with stubbed saves; no real stale-write exhaustion |
| SVC-35 to SVC-38, SVC-40 to SVC-42 | `FeatureFlagServiceTest` | Pass |
| SVC-39 (S68) | `FeatureFlagServiceTest` | **Partial**: asserts field and status only; the code `INVALID` waits on open item S9 |
| WS-01, WS-03, WS-04 | `WorkspaceDeleteFeatureFlagTest` | HTTP slice (WebTestClient) |
| WS-02, WS-05 to WS-08, WS-11 | `WorkspaceDeleteFeatureFlagTest` | Pass |
| WS-09 (W9, G1) | `WorkspaceDeleteFeatureFlagTest` | **Mechanism only**: stubs; the real race is covered by RACE-06 and RACE-07 |
| WS-10 (W9, G1) | `WorkspaceDeleteFeatureFlagTest` | **Mechanism only**: stubs |
| HTTP-01 to HTTP-41, HTTP-43 to HTTP-48, HTTP-50, HTTP-51, HTTP-52 | `FeatureFlagControllerContractTest` | Pass |
| HTTP-42 (S92) | `FeatureFlagControllerContractTest` | **Partial**: the 256 KB limit's location is unconfirmed; the test asserts only a 4xx problem for a ~300 KB body |
| HTTP-49 (S68) | `FeatureFlagControllerContractTest` | **Partial**: field and status only; the code waits on S9 |

## API integration (`featurix-api`, full host)

| IDs | Class | Status |
| :-- | :-- | :-- |
| FIT-CRUD-01 to FIT-CRUD-05, FIT-NAME-01, FIT-GLOBAL-01 | `FeatureFlagCrudIT` | Pass |
| FIT-ANON-01, FIT-ANON-02 | `FeatureFlagAnonymousAccessIT` | **Accepted risk**: pass while unauthenticated; expected to change when authentication lands |
| FIT-DEL-01 | `FeatureFlagDeleteIT` | Pass |
| FIT-SHARE-01 to FIT-SHARE-03 | `FeatureFlagSharingIT` | Pass |
| FIT-UNIQ-01 to FIT-UNIQ-12 | `FeatureFlagUniquenessIT` | Pass (FIT-UNIQ-10 does not detect mutation (d); see `mutation-results.md`) |
| FIT-VAL-01, FIT-VAL-02 | `FeatureFlagValueIT` | Pass |
| FIT-LIST-01 to FIT-LIST-04 | `FeatureFlagListIT` | Pass |
| FIT-WSDEL-01 to FIT-WSDEL-06 | `WorkspaceFeatureFlagDeleteIT` | Pass |
| RACE-01 to RACE-10 | `FeatureFlagConcurrencyIT` | Pass (held locks, bounded polls, allowed outcome sets; RACE-08 expects the submitted name and version 3) |

## Recorded deviations

- **RACE-08 expected name**: the stored name is the submitted name, not the renamed one, because a share PUT replaces the whole body. Decided by the user; see `mutation-results.md`.
- **FIT-WSDEL-03**: the test plan names the default workflow `Standard Release`. The per-test truncation removes the seeded workflow, so the test uses a fixture workflow created the same way.
- **Global row in host tests**: the per-test truncation removes the seeded Global row, so `AbstractFeatureFlagIT` re-inserts it, exactly as the migration does.

## Open items that keep rows partial

- **S9**: the error code for an empty `workspaceName` is pending (`SVC-39`, `HTTP-49`, scenario S68).
- **S92**: the 256 KB limit's location is unconfirmed (`HTTP-42`, scenario S92).
- **S76 and W9**: retry exhaustion is mechanism only, by design (`SVC-20`, `WS-09`, `WS-10`).

## Result

Final `./mvnw verify` from the repository root, after the mutation checks were restored: `BUILD SUCCESS`, exit 0. featurix-core 180 unit; featurix-persistence 2 unit and 61 integration; featurix-api 220 unit and 180 integration. Total 643 tests, 0 failures, 0 errors, 0 skipped.

## Review fixes

Documentation-only corrections made in the pre-archive review. No test or application code changed.

- **test-plan.md, layer table (line 19):** persistence integration count 31 to 32, for `PIT-GET-01`. The list group is now 4.
- **test-plan.md, layer table (line 21):** grand total 246 to 247. The column sum is 61 + 53 + 2 + 52 + 32 + 47 = 247.
- **test-plan.md, persistence total (line 385):** 31 to 32, with the list group 3 to 4. The parts sum to 32.
- **test-plan.md, FIT-UNIQ-10 (line 425):** recorded that the test is a share-unchanged update, so the visible-name query is never reached and the test does not detect mutation (d).
- **test-plan.md, mutation check (d) (line 611):** removed FIT-UNIQ-10 from the expectation. `PIT-VIS-03` is the detector.
- **test-status.md, WS-01, WS-03, WS-04 (line 48):** relabelled from "Service level only" to "HTTP slice (WebTestClient)". `WorkspaceDeleteFeatureFlagTest` binds `WorkspaceController` through `bindToController`.

Open discrepancy, not edited here: the test-plan coverage summary and scenario table (W1, W3, W4 "Service level only", lines 578 to 581 and 594) still describe those three as service-level only. They need the same relabel when the test plan is next revised.
