# Mutation checks: feature-flag-api

Task 6.9 (`task-46`). Manual checks from `test-plan.md` ("Mutation checks"). Each check changed one production line or
query, ran the feature flag integration tests (`FeatureFlag*IT`, `WorkspaceFeatureFlagDeleteIT`) through
`./mvnw verify` with Testcontainers PostgreSQL, recorded the failures, and restored the file. Each restored file was
compared byte for byte with a copy taken before the mutation. No mutation marker remains in `server/`.

Run environment: local Docker, `postgres:16-alpine`, Liquibase migrations on every run.

| Check | Mutation | Expected | Observed | Outcome |
| :-- | :-- | :-- | :-- | :-- |
| (a) | `FeatureFlagService.lockAndCheckUpdate`: the share-only branch no longer adds the added shares to the lock set | RACE-02 and RACE-03 fail | RACE-02 (`createOfAnOwnedNameAndShareOfSameNameIntoOneWorkspaceSerialise`), RACE-03 (`shareOfAFlagIntoAWorkspaceRacingARenameOfItsOwnedFlagSerialise`) and RACE-06 (`shareIntoAWorkspaceRacingItsDeleteLeavesNoDanglingShare`) fail in `awaitLockWaiters`: "expected 2 sessions waiting on a lock", after the 10 s bound. The share returns without waiting. The other 7 integration tests pass. | As expected. RACE-06 also fails; the plan did not list it, and it fails for the same reason (the share no longer waits on the holder). |
| (b) | Version guard removed: `FeatureFlagRepository.overwriteUnguarded` (a new `UPDATE` with no `WHERE version`) replaces `save` for updates, and writes `current.version() + 1` | RACE-08 fails | RACE-08 (`shareRetriesAgainstARenamedFlagAndAppliesItsBodyOnTheNewVersion`) fails at `FeatureFlagConcurrencyIT:224`: ETag `"2"`, expected `"3"`. The holder's committed version bump is overwritten, not retried. RACE-10 (`twoUnconditionedPutsOfOneFlagLoseNoUpdate`) also fails at `:283` with the same assertion: ETag `"2"`, expected `"3"`. | As expected. RACE-10 also fails; the plan did not list it. |
| (c) | Lock order: the create path locks each target in submitted order, one `lockAllByIdIn` per id, instead of one ascending-id statement | RACE-09 shows SQLSTATE 40P01 | RACE-09 (`writersInOppositeLockOrdersNeverDeadlockOverFiftyIterations`) fails on iteration 0: writer B got HTTP 500 where 201 was expected (`:252`). The server log and failsafe report contain `40P01 deadlock detected`. | As expected. |
| (d) | Excluded id removed from the visible-name query: `AND (CAST(:excludedId AS uuid) IS NULL OR TRUE)` in `FeatureFlagRepository.findVisibleNameHolders` | PIT-VIS-03 and FIT-UNIQ-10 fail | PIT-VIS-03 (`FeatureFlagVisibilityIT.theExcludedFlagIsNotReturnedEvenWhenSharedIntoTheTarget`) fails: the excluded flag is returned. **FIT-UNIQ-10 does not fail**: all 47 API integration tests pass under the mutation. | **Not as expected.** FIT-UNIQ-10 cannot reach the query. An update with the same name, owner and an unchanged share has no added share, so `checkVisibleNameForUpdate` returns before it calls the query (`targets` is empty). The excluded id is consulted only when the owner or name changes, or a share is added. The test was not weakened. The plan's expectation for FIT-UNIQ-10 needs a decision. |

## Decisions recorded after the checks

- **RACE-08 expected name (decided):** the stored name is the submitted name and the version is 3. A share PUT replaces the whole body, so the retry re-applies the submitted name; the renamed name is not kept.
- **FIT-UNIQ-10 under mutation (d) (decided):** mutation (d) does not reach FIT-UNIQ-10, because a share-unchanged update never calls the visible-name query. FIT-UNIQ-10 is therefore not a detector for mutation (d). The test is kept and not weakened; PIT-VIS-03 is the detector for (d).
- **Extra evidence accepted:** RACE-06 failing under mutation (a), and RACE-10 failing under mutation (b), are accepted as additional evidence that the race tests detect the lock and guard removals.

## Restoration

After each check the file was restored from its backup and compared with `cmp`. The compiled classes of the mutated
sources were removed, and the restored sources were touched so that the next build recompiles them.

After restoration, `./mvnw verify` from the repository root passed (`BUILD SUCCESS`, exit 0). Counts: featurix-core 180
unit; featurix-persistence 2 unit and 61 integration; featurix-api 220 unit and 180 integration. That is 643 tests with
0 failures, 0 errors and 0 skipped. The 47 integration tests of this group are among the 180 API integration tests.

The race class `FeatureFlagConcurrencyIT` passed on every unmutated run: four targeted runs and the full suite.
