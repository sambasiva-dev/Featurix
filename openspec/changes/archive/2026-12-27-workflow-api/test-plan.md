# Test Plan

One test case per spec scenario, in dependency order. 61 scenarios (54 `workflows`, 7 `environments`), 61 named tests. Parameterised rows and "also" arms are cases of the named test, not extra tests. Tests with no spec scenario are listed separately under "Supplementary tests".

All paths are under `server/featurix-api/src/test/java/io/featurix/` unless stated; core unit tests are under `server/featurix-core/src/test/java/io/featurix/`. The tests described here exist; see "Verification".

## Harnesses and isolation rules

| Tag | Harness | Real | Mocked |
| :-- | :-- | :-- | :-- |
| **C** (`workflow/WorkflowControllerContractTest`) | `WebTestClient.bindToController`, as in `EnvironmentControllerContractTest` | controller, Bean Validation, `ApiExceptionHandler`, `WebJsonConfiguration` codecs | `WorkflowService` |
| **S** (`workflow/WorkflowServiceSliceTest`) | same host, real service | as C, plus the service and mapper; fixed `Clock` | `WorkflowRepository`, `EnvironmentRepository`, `WorkflowStepWriter`, `TransactionalOperator` (returns its argument) |
| **S** (`environment/EnvironmentDeleteSliceTest`) | same host, real `EnvironmentService` | controller, service, mapper, `ApiExceptionHandler`, codecs; fixed `Clock` | `EnvironmentRepository`, `WorkflowService` |
| **IT** (`Workflow*IT`, `Environment*IT`, `@Tag("integration")`) | `AbstractApiIT` / `AbstractWorkflowIT`: `@SpringBootTest` on a random port, Testcontainers PostgreSQL | everything | nothing |
| **core unit** (`workflow/WorkflowTest`, `environment/DomainExceptionsTest` in `featurix-core`) | plain JUnit 5 | domain records and exceptions | nothing; there is no collaborator, so a mock would be a smell |

- IT has no collaborator to substitute: there is no external system or broker. A mocked repository or database there would be a smell, not coverage.
- A mocked `TransactionalOperator` proves nothing about atomicity, locking or constraints. Those are asserted only in IT.
- In C, "nothing is stored/changed" is `verifyNoInteractions(workflowService)`. In S it is no call to `save`, `deleteSteps` or `WorkflowStepWriter.insertAll`.
- **Problem responses:** IT's `assertProblem` and C's `assertProblemShape` check status, `application/problem+json`, `status`, `instance`, non-blank `title` and `detail`, and no `trace` or `stackTrace`. S tests, and some IT arms, assert only the members named in their entry. C's field-error helper also checks the code and a non-blank `message`. No test checks the body for exception class names.
- **Precondition failures:** there is no workflow-specific precondition exception. Workflows and environments both raise the common `PreconditionFailedException` (`io.featurix.core.exception`), each with its own resource name, which appears in the 412 `detail`.
- **IT isolation:** `AbstractApiIT.clearAll` runs before and after each test and deletes workflows first (steps cascade), then environments. Tests create their own environments and never rely on seed rows.
- Timestamps in IT are compared with values read from earlier responses, not with the wall clock.

## Environment deletion (existing behaviour, then the new refusal)

### Test: deleteExistingEnvironmentReturns204AndSubsequentGetIs404
- **Spec scenario:** environments / Delete an existing environment
- **Arrange:** existing test in `EnvironmentDeleteIT`; one environment, no workflow.
- **Act:** `DELETE`, then `GET`.
- **Assert:** 204 with no body; `GET` is 404 problem.
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

### Test: deleteUnknownEnvironmentReturns404ProblemDetails
- **Spec scenario:** environments / Delete of an unknown environment returns not found
- **Arrange:** existing test in `EnvironmentDeleteIT`.
- **Act:** `DELETE` a random identifier.
- **Assert:** 404 problem.
- **Mocked / real:** IT.
- **Teardown:** none.

## Workflow create, read and list (`WorkflowCrudIT`)

### Test: createReturns201WithEtagLocationAndOrderedSteps
- **Spec scenario:** workflows / Create a workflow
- **Arrange:** environments `Dev`, `Production`.
- **Act:** `POST` name `Release path`, description `Main release route`, both ids in order.
- **Assert:** 201; `ETag` `"1"`; `Location` ends `/api/v1/workflows/{id}`; body has exactly `id`, `name`, `description`, `steps`, `createdAt`, `updatedAt` (no `version`); `createdAt` equals `updatedAt`, both parse as UTC instants; each step has exactly `environmentId`, `name`; names are `Dev`, `Production`.
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

### Test: submittedSequenceOrderSurvivesReRead
- **Spec scenario:** workflows / Submitted order is preserved
- **Arrange:** `Dev`, `Stage`, `Production`, created in that order so submitted order differs from id and name order.
- **Act:** create with `Production`, `Dev`, `Stage`; `GET` it.
- **Assert:** step ids and names are `Production`, `Dev`, `Stage`.
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

### Test: oneEnvironmentCanBelongToTwoWorkflows
- **Spec scenario:** workflows / An environment is shared by two workflows
- **Arrange:** a workflow using `Dev`, `Stage`.
- **Act:** create `Hotfix path` using `Dev`, `Test`.
- **Assert:** 201; `GET` of each lists `Dev`.
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

### Test: rejectedCreateLeavesNoWorkflowBehind
- **Spec scenario:** workflows / A rejected create stores nothing
- **Arrange:** one existing workflow; record the list body.
- **Act:** create with a random UUID as second entry.
- **Assert:** 400 on `environmentIds[1]`; list body identical.
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

### Test: partwayStepFailureSavesNothingOnCreateOrUpdate (`WorkflowAtomicityIT`)
- **Spec scenario:** workflows / A write that fails partway saves nothing
- **Arrange:** one existing workflow at `"1"`; record its `GET` body, `ETag` and the list. Then install a test-only trigger on `workflow_steps` that raises on insert for `position = 1`, so the workflow row and first step are already written.
- **Act:** (a) a valid create with a new name; (b) a valid update of the existing workflow changing name, description and sequence.
- **Assert:** both are 500. After (a): list identical and workflow and step row counts unchanged (direct query). After (b): body (including name, description, steps and `updatedAt`) and `ETag` identical to the recorded ones.
- **Mocked / real:** IT; a mocked transaction cannot show rollback.
- **Teardown:** drop the trigger and its function in `finally`; shared cleanup.

### Test: listReturnsWorkflowsOrderedByNameIgnoringCase
- **Spec scenario:** workflows / Workflows are listed by name
- **Arrange:** create `beta path` then `Alpha path`. Also create `alpha zulu` and `Beta zulu`.
- **Act:** `GET /api/v1/workflows`.
- **Assert:** 200; names are exactly `Alpha path`, `alpha zulu`, `beta path`, `Beta zulu`; every element has the six body properties and its own steps in order. The second pair is required: the spec's two names also sort correctly case-sensitively, so alone they cannot fail.
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

### Test: listOnFreshSystemIsEmptyArray
- **Spec scenario:** workflows / No workflows exist
- **Arrange:** no workflows (same style as `FreshSeedIT`, but do not create any).
- **Act:** list.
- **Assert:** 200, body exactly `[]`.
- **Mocked / real:** IT.
- **Teardown:** none.

### Test: getReturnsWorkflowWithCurrentEtag
- **Spec scenario:** workflows / Retrieve an existing workflow
- **Arrange:** create, then update once so the version is 2.
- **Act:** `GET`.
- **Assert:** 200; `ETag` `"2"`; `id`, `name`, `description`, ordered `steps`, `createdAt`, `updatedAt` equal the update response.
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

### Test: getUnknownWorkflowReturns404
- **Spec scenario:** workflows / Unknown workflow
- **Arrange:** another workflow exists, so an unfiltered query would be caught.
- **Act:** `GET` a random UUID.
- **Assert:** 404 problem.
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

## Name rules

### Test: boundaryLengthsAndRepeatedSeparatorsAreStoredAsSent (`WorkflowCrudIT`)
- **Spec scenario:** workflows / Boundary lengths and repeated separators are accepted
- **Arrange:** two environments.
- **Act:** create with a 5-character name, a 35-character name, and `Dev  --  Prod`.
- **Assert:** each 201; `name` exact on create and on `GET`.
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

### Test: missingNameIsRejected (C)
- **Spec scenario:** workflows / Missing name is rejected
- **Arrange:** valid body without `name`; second row `"name": null`.
- **Act:** `POST`.
- **Assert:** 400; one error for `name`, code `REQUIRED`.
- **Mocked / real:** C.
- **Teardown:** none.

### Test: wrongNameLengthIsRejected (C)
- **Spec scenario:** workflows / Name of the wrong length is rejected
- **Arrange:** rows of 4 and 36 characters.
- **Act:** `POST`; also `PUT` for the 4-character row.
- **Assert:** 400; `name`, code `INVALID_LENGTH`; message does not mention the environment limit (36).
- **Mocked / real:** C.
- **Teardown:** none.

### Test: disallowedNameCharactersAreRejected (C)
- **Spec scenario:** workflows / Disallowed characters are rejected
- **Arrange:** `Release_path`, `Release.path`, `Relése path`, a tab inside, a trailing newline.
- **Act:** `POST`.
- **Assert:** 400; `name`, code `INVALID_FORMAT`.
- **Mocked / real:** C.
- **Teardown:** none.

### Test: leadingOrTrailingSeparatorIsRejected (C)
- **Spec scenario:** workflows / Leading or trailing separator is rejected
- **Arrange:** ` Release`, `Release `, `-Release`, `Release-`.
- **Act:** `POST`.
- **Assert:** 400; `name`, code `INVALID_FORMAT`.
- **Mocked / real:** C.
- **Teardown:** none.

## Name uniqueness (`WorkflowUniquenessIT`)

### Test: createWithNameDifferingOnlyInCaseReturns409
- **Spec scenario:** workflows / Name differing only in case is rejected on create
- **Arrange:** `Release path`.
- **Act:** create `RELEASE PATH`.
- **Assert:** 409 problem; list holds only `Release path`.
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

### Test: renameToAnotherWorkflowsNameReturns409AndKeepsEverything
- **Spec scenario:** workflows / Renaming to another workflow's name is rejected
- **Arrange:** `Release path`, `Hotfix path`.
- **Act:** update `Hotfix path` with `release path`, a new description and a new sequence.
- **Assert:** 409; `GET` shows the old name, description, steps, `ETag` and `updatedAt`.
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

### Test: workflowMayChangeTheCaseOfItsOwnName
- **Spec scenario:** workflows / A workflow can change the case of its own name
- **Arrange:** `Release path`.
- **Act:** update with `Release Path`.
- **Assert:** 200; `name` `Release Path`; `ETag` `"2"`.
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

### Test: concurrentCreatesOfOneNameYieldOne201AndOne409
- **Spec scenario:** workflows / Concurrent creation of one name
- **Arrange:** two environments.
- **Act:** send `Canary path` and `canary PATH` concurrently, released by one latch; repeat 20 times, cleaning between rounds.
- **Assert:** each round: statuses are exactly {201, 409}; list size 1.
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

## Description rules

### Test: maximumLengthDescriptionIsStoredExactly (`WorkflowCrudIT`)
- **Spec scenario:** workflows / Maximum length is accepted
- **Arrange:** 255-character description.
- **Act:** create; `GET`.
- **Assert:** 201; exact string both times.
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

### Test: missingOrBlankDescriptionIsRejected (C)
- **Spec scenario:** workflows / Missing or blank description is rejected
- **Arrange:** absent, `null`, `""`, `"   "`.
- **Act:** `POST`.
- **Assert:** 400; `description`, code `REQUIRED`.
- **Mocked / real:** C.
- **Teardown:** none.

### Test: overLongDescriptionIsRejected (C)
- **Spec scenario:** workflows / Over-long description is rejected
- **Arrange:** 256 characters.
- **Act:** `POST` and `PUT`.
- **Assert:** 400; `description`, code `MAX_LENGTH`; message mentions 255, not 500.
- **Mocked / real:** C.
- **Teardown:** none.

### Test: nulCharacterInDescriptionIsRejected (C)
- **Spec scenario:** workflows / U+0000 in a description is rejected
- **Arrange:** JSON escape `\u0000` mid-description.
- **Act:** `POST` and `PUT`.
- **Assert:** 400; `description`, code `INVALID_FORMAT`; no service interaction.
- **Mocked / real:** C.
- **Teardown:** none.

### Test: supplementaryCharactersCountAsTwo (`WorkflowCrudIT`)
- **Spec scenario:** workflows / Supplementary characters count as two
- **Arrange:** 127 emoji + `a` (255 units); 128 emoji (256 units).
- **Act:** create each with distinct names.
- **Assert:** first 201 and exact round trip; second 400 on `description`.
- **Mocked / real:** IT, because the column must also accept the accepted value.
- **Teardown:** shared cleanup.

## Sequence rules

### Test: tenStepSequenceIsAcceptedInOrder (`WorkflowCrudIT`)
- **Spec scenario:** workflows / A ten-environment sequence is accepted
- **Arrange:** ten environments; submit their ids permuted (reverse of creation order).
- **Act:** create; `GET`.
- **Assert:** 201; ten steps, in submitted order.
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

### Test: elevenStepSequenceIsRejectedAndStoresNothing (`WorkflowCrudIT`)
- **Spec scenario:** workflows / An eleven-environment sequence is rejected
- **Arrange:** eleven environments; record the workflow list.
- **Act:** create with all eleven.
- **Assert:** 400 problem; field `environmentIds`, code `INVALID_LENGTH`, message `Provide between 2 and 10 environment identifiers.`; list unchanged.
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

### Test: oversizedBodyIsA4xxAndStoresNothing (`WorkflowErrorIT`)
- **Spec scenario:** workflows / Oversized request body is rejected
- **Arrange:** otherwise-valid body with 10,000 distinct UUIDs; assert in the test that it exceeds 262,144 bytes.
- **Act:** `POST`.
- **Assert:** status 400-499; `application/problem+json`; list is `[]`. The exact status is not specified and is not verified today.
- **Mocked / real:** IT, so the real codec limit applies.
- **Teardown:** shared cleanup.

### Test: missingOrTooShortSequenceIsRejected (C)
- **Spec scenario:** workflows / Missing or too-short sequence is rejected
- **Arrange:** absent, `null`, `[]`, one id.
- **Act:** `POST`.
- **Assert:** 400; `environmentIds`; code `REQUIRED` for absent/null, `INVALID_LENGTH` for the others.
- **Mocked / real:** C.
- **Teardown:** none.

### Test: repeatedEnvironmentIsReportedAtTheLaterIndex (S)
- **Spec scenario:** workflows / Repeated environment is rejected
- **Arrange:** `lockAllByIdIn` returns `Dev`, `Stage`.
- **Act:** `POST` `Dev`, `Stage`, `Dev`; second row writes the repeat in upper case.
- **Assert:** 400; only `environmentIds[2]`, code `DUPLICATE`; no write.
- **Mocked / real:** S.
- **Teardown:** none.

### Test: unknownEnvironmentIsReportedAtItsIndex (S)
- **Spec scenario:** workflows / Unknown environment is rejected
- **Arrange:** `lockAllByIdIn` omits the second id. Second row: entry 1 unknown and entry 2 repeats entry 0.
- **Act:** `POST`.
- **Assert:** 400; `environmentIds[1]`, code `UNKNOWN_ENVIRONMENT`; second row reports `[1]` and `[2]` together. No write.
- **Mocked / real:** S.
- **Teardown:** none.

### Test: unknownEnvironmentListedTwiceIsUnknownThenDuplicate (S)
- **Spec scenario:** workflows / Unknown environment listed twice
- **Arrange:** `lockAllByIdIn` returns only the first id's environment.
- **Act:** `POST` existing, unknown, the same unknown.
- **Assert:** 400; exactly two errors: `environmentIds[1]` `UNKNOWN_ENVIRONMENT` and `environmentIds[2]` `DUPLICATE`; no write.
- **Mocked / real:** S.
- **Teardown:** none.

### Test: nullOrMalformedEntryIsReportedAtItsIndex (C)
- **Spec scenario:** workflows / Null or malformed entry is rejected
- **Arrange:** second entry `null`, `"not-a-uuid"`, `""`, `"1-1-1-1-1"` (accepted by `UUID.fromString`), number `5`.
- **Act:** `POST`.
- **Assert:** 400; `environmentIds[1]`; code `REQUIRED` for null, `INVALID_UUID` for bad strings; the number row asserts the field only, plus non-blank code. A final row with two bad entries reports both indexes.
- **Mocked / real:** C.
- **Teardown:** none.

## Update and precedence

### Test: malformedIfMatchOnUpdateOfUnknownWorkflowReturns412 (S)
- **Spec scenario:** workflows / Malformed If-Match on an unknown workflow
- **Arrange:** repository would return no rows (lenient stubs).
- **Act:** valid `PUT` to a random id with `If-Match: abc`; second row `W/"1"`.
- **Assert:** 412 problem whose `detail` does not say "environment"; `verifyNoInteractions` on both repositories. A third row with a 4-character name and `If-Match: abc` is 400 on `name`.
- **Mocked / real:** S, with the real `If-Match` parser.
- **Teardown:** none.

### Test: workflowDeletedDuringConditionalUpdateReturns404 (`WorkflowConcurrencyIT`)
- **Spec scenario:** workflows / Workflow deleted during a conditional update
- **Arrange:** workflow at `"1"`; a second R2DBC connection deletes it in an uncommitted transaction.
- **Act:** send `PUT` with `If-Match: "1"` (it reads the still-visible row, then waits to write it); poll `pg_stat_activity` until it is waiting on a lock, with a bounded timeout; commit the delete.
- **Assert:** `PUT` is 404 problem, not 412 or 500; `GET` is 404; no workflow or step rows remain.
- **Mocked / real:** IT.
- **Teardown:** roll back and close the holder in `finally`; shared cleanup.

### Test: invalidBodyWinsOverUnknownWorkflow (S)
- **Spec scenario:** workflows / Invalid body is reported before an unknown workflow
- **Arrange:** repository would return no rows.
- **Act:** `PUT` random id with a 4-character name.
- **Assert:** 400 on `name`; `verifyNoInteractions` on both repositories.
- **Mocked / real:** S.
- **Teardown:** none.

### Test: unknownWorkflowWinsOverStaleTagAndBadEnvironment (S)
- **Spec scenario:** workflows / Unknown workflow is reported before stale tag and bad environment
- **Arrange:** repository returns no rows.
- **Act:** `PUT` with `If-Match: "1"` and an unknown environment id.
- **Assert:** 404; `lockAllByIdIn` never called.
- **Mocked / real:** S.
- **Teardown:** none.

### Test: staleTagWinsOverBadEnvironment (S)
- **Spec scenario:** workflows / Stale tag is reported before a bad environment
- **Arrange:** workflow at version 2.
- **Act:** `PUT` with `If-Match: "1"` and an unknown id.
- **Assert:** 412; `lockAllByIdIn` and writes never called.
- **Mocked / real:** S.
- **Teardown:** none.

### Test: badEnvironmentWinsOverDuplicateName (`WorkflowUpdateIT`)
- **Spec scenario:** workflows / Bad environment is reported before a duplicate name
- **Arrange:** `Release path`, `Hotfix path`.
- **Act:** update `Hotfix path` with name `Release path` and an unknown id at index 1.
- **Assert:** 400 on `environmentIds[1]`, not 409.
- **Mocked / real:** IT, so a real name conflict exists.
- **Teardown:** shared cleanup.

### Test: updateReplacesSequenceAndAdvancesVersion (`WorkflowUpdateIT`)
- **Spec scenario:** workflows / Update replaces the sequence
- **Arrange:** workflow at `"1"` with `Dev`, `Stage`.
- **Act:** `PUT` same name and description with `Test`, `Production`; then `GET`.
- **Assert:** 200; steps `Test`, `Production` only; `ETag` `"2"`; `createdAt` unchanged; `updatedAt` not earlier than before; `GET` equals the response. Same name and description prove a steps-only change still advances the tag.
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

### Test: rejectedUpdateChangesNothing (`WorkflowUpdateIT`)
- **Spec scenario:** workflows / A rejected update changes nothing
- **Arrange:** workflow at `"1"`.
- **Act:** `PUT` a new name, new description and an unknown id.
- **Assert:** 400; `GET` shows previous name, description, steps, `ETag`, `updatedAt`.
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

### Test: validUpdateOfUnknownWorkflowReturns404 (`WorkflowUpdateIT`)
- **Spec scenario:** workflows / Update of an unknown workflow
- **Arrange:** two environments.
- **Act:** valid `PUT` to a random id, without `If-Match`.
- **Assert:** 404 problem; list is `[]` (no upsert).
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

## Concurrency and delete

### Test: matchingIfMatchUpdatesAndReturnsNextEtag (`WorkflowConcurrencyIT`)
- **Spec scenario:** workflows / Matching If-Match
- **Arrange:** workflow at `"1"`.
- **Act:** `PUT` with `If-Match: "1"`.
- **Assert:** 200; `ETag` `"2"`.
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

### Test: staleIfMatchOnUpdateReturns412 (`WorkflowConcurrencyIT`)
- **Spec scenario:** workflows / Stale If-Match on update
- **Arrange:** workflow at `"2"`.
- **Act:** `PUT` changing everything with `If-Match: "1"`; repeat with `abc` and `W/"2"`.
- **Assert:** 412; `GET` unchanged, `ETag` `"2"`.
- **Also (lost race):** two concurrent `PUT`s with `If-Match: "2"` yield exactly {200, 412}, and the final body is wholly the winner's (name and steps from the same request).
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

### Test: staleIfMatchOnDeleteReturns412AndKeepsWorkflow (`WorkflowConcurrencyIT`)
- **Spec scenario:** workflows / Stale If-Match on delete
- **Arrange:** workflow at `"2"`.
- **Act:** `DELETE` with `If-Match: "1"`.
- **Assert:** 412; `GET` 200 with steps intact.
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

### Test: exhaustedUpdateRetriesReturn409 (S)
- **Spec scenario:** workflows / Retries are exhausted
- **Arrange:** reads and locks succeed; `save` always fails with `OptimisticLockingFailureException`.
- **Act:** `PUT` without `If-Match`.
- **Assert:** 409; `title` `Concurrent update conflict`; `save` subscribed exactly 11 times (count subscriptions, not mock calls alone); `deleteSteps` and `WorkflowStepWriter.insertAll` never called; `transactional` applied 11 times.
- **Mocked / real:** S.
- **Teardown:** none.

### Test: malformedIfMatchOnDeleteOfUnknownWorkflowReturns412 (S)
- **Spec scenario:** workflows / Delete with a malformed If-Match on an unknown workflow
- **Arrange:** repository would report no such workflow (lenient stubs).
- **Act:** `DELETE` a random id with `If-Match: abc`; second row `W/"1"`.
- **Assert:** 412 problem whose `detail` does not say "environment"; `verifyNoInteractions` on the repositories.
- **Mocked / real:** S, with the real `If-Match` parser.
- **Teardown:** none.

### Test: deleteRemovesWorkflowButNoEnvironment (`WorkflowCrudIT`)
- **Spec scenario:** workflows / Delete an existing workflow
- **Arrange:** workflow using `Dev`, `Stage`.
- **Act:** `DELETE` without `If-Match`.
- **Assert:** 204, empty body; workflow `GET` 404; both environments `GET` 200; no step rows remain.
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

### Test: deleteUnknownWorkflowReturns404 (`WorkflowCrudIT`)
- **Spec scenario:** workflows / Delete of an unknown workflow
- **Arrange:** none.
- **Act:** `DELETE` a random id.
- **Assert:** 404 problem.
- **Mocked / real:** IT.
- **Teardown:** none.

## Environment renames (`WorkflowRenameIT`)

### Test: environmentRenameShowsNewNameInSteps
- **Spec scenario:** workflows / A renamed environment shows its new name
- **Arrange:** workflow using `Stage`.
- **Act:** rename to `Staging`; `GET` the workflow and the list.
- **Assert:** the step with that `environmentId` is named `Staging` in both.
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

### Test: environmentRenameLeavesEtagAndUpdatedAtUnchanged
- **Spec scenario:** workflows / Version and timestamp survive an environment rename
- **Arrange:** workflow at `"1"` using `Stage`; record `updatedAt`.
- **Act:** rename; `GET`.
- **Assert:** step `Staging`; `ETag` `"1"`; `updatedAt` identical.
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

### Test: ifMatchTakenBeforeRenameStillSucceeds
- **Spec scenario:** workflows / An If-Match taken before a rename still succeeds
- **Arrange:** workflow at `"1"`; rename one of its environments.
- **Act:** `PUT` with `If-Match: "1"`.
- **Assert:** 200; `ETag` `"2"`.
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

## Errors and anonymous access

### Test: unknownPropertyIsRejected (C)
- **Spec scenario:** workflows / Unknown property is rejected
- **Arrange:** valid body plus `color`.
- **Act:** `POST`.
- **Assert:** 400; error for `color`, code `UNKNOWN_PROPERTY`; no service interaction.
- **Mocked / real:** C.
- **Teardown:** none.

### Test: unreadableRequestIsA400Problem (C)
- **Spec scenario:** workflows / Unreadable request is rejected
- **Arrange:** malformed JSON; `text/plain` body; `GET /api/v1/workflows/not-a-uuid`.
- **Act:** send each.
- **Assert:** 400 problem, `status` 400, no trace; path row reports `workflowId`, `INVALID_UUID`, and its message does not say "environment".
- **Mocked / real:** C.
- **Teardown:** none.

### Test: listWithoutCredentialsReturns200 (`WorkflowAnonymousAccessIT`)
- **Spec scenario:** workflows / Read without credentials
- **Arrange:** client with no `Authorization` header.
- **Act:** list.
- **Assert:** 200.
- **Mocked / real:** IT, the application as configured.
- **Teardown:** none.

### Test: createWithoutCredentialsReturns201 (`WorkflowAnonymousAccessIT`)
- **Spec scenario:** workflows / Write without credentials
- **Arrange:** two environments; no `Authorization` header.
- **Act:** valid `POST`.
- **Assert:** 201.
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

## Environment deletion against workflows (`EnvironmentInUseIT` unless stated)

### Test: deleteOfEnvironmentInUseReturns409NamingEveryWorkflow
- **Spec scenario:** environments / Delete of an environment in use is refused
- **Arrange:** `Release path` and `Hotfix path` use `Stage`; an unrelated workflow does not.
- **Act:** `DELETE` `Stage` without `If-Match`; repeat with the matching tag.
- **Assert:** 409 problem; `title` `Environment in use`; `type` `https://featurix.io/problems/environment-in-use`; `detail` lists `Hotfix path` then `Release path` and not the unrelated name; `Stage` and both workflows have unchanged bodies and `ETag`s.
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

### Test: staleIfMatchOnEnvironmentInUseReturns412
- **Spec scenario:** environments / Stale If-Match on an environment in use
- **Arrange:** environment at `"2"` used by a workflow.
- **Act:** `DELETE` with `If-Match: "1"`.
- **Assert:** 412; environment `GET` 200.
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

### Test: releasedEnvironmentCanBeDeleted
- **Spec scenario:** environments / A released environment can be deleted
- **Arrange:** row (a) its only workflow is deleted; row (b) its only workflow is updated to leave it out.
- **Act:** `DELETE` the environment.
- **Assert:** 204 in both; `GET` 404.
- **Mocked / real:** IT.
- **Teardown:** shared cleanup.

### Test: exhaustedDeleteRetriesReturn409NamingNoWorkflow (`environment/EnvironmentDeleteSliceTest`, S)
- **Spec scenario:** environments / Deletion retries are exhausted
- **Arrange:** the delete always fails with a driver-shaped foreign-key failure (`DataIntegrityViolationException` caused by `R2dbcDataIntegrityViolationException`, SQLSTATE 23503, naming `fk_workflow_steps_environment`); `WorkflowService.namesUsingEnvironment` is always empty.
- **Act:** `DELETE` without `If-Match`; second row with `If-Match: "1"` on `deleteByIdAndVersion`.
- **Assert:** 409; `title` `Concurrent update conflict`; `detail` contains no workflow name and is not the in-use text; delete subscribed exactly 11 times. "Environment still exists" means no delete signal ever succeeded; this mock cannot show database state.
- **Mocked / real:** S.
- **Teardown:** none.

### Test: deleteCollidingWithSaveEndsIn201And409Or204And400 (`EnvironmentDeleteCollisionIT`)
- **Spec scenario:** environments / Environment deletion collides with a workflow save
- **Arrange:** a second R2DBC connection used to hold transactions. Before each release, poll `pg_stat_activity` until the expected request is waiting on a lock, with a bounded timeout that fails the test. No sleeps.
- **Act:**
  - Delete first: holder deletes the unused environment uncommitted; send `POST`; wait; commit.
  - Save first: holder inserts, uncommitted, a workflow row with the same name; send `POST` (it locks environments, then waits on the name index); send `DELETE`; wait until both wait; roll back the holder.
  - Unforced: 20 rounds of concurrent `POST` and `DELETE`.
  - Deadlock guard: repeated concurrent update (keeping and removing the environment), environment delete and environment rename.
- **Assert:** delete first: holder's delete stands and `POST` is 400 on `environmentIds[i]`; no workflow. Save first: `POST` 201, `DELETE` 409 naming it. Unforced: only those two pairs. Guard: no 5xx. After every round each step's `environmentId` resolves to an environment.
- **Mocked / real:** IT.
- **Teardown:** roll back and close holder connections in `finally`; shared cleanup.

## Supplementary tests (no spec scenario)

These pin defences and failure paths behind the API. They are outside the scenario count.

### `WorkflowDatabaseRulesIT` (IT)

Real PostgreSQL, writing straight to the `workflows` table and bypassing the API.

#### Test: databaseRefusesNamesOutsideTheRules
- **Act / Assert:** insert each of `abcd`, `Bad!name`, ` Release` and `Release `; each fails with SQLSTATE `23514` and a message naming `ck_workflows_name`.

#### Test: databaseRefusesANameLongerThanTheColumn
- **Act / Assert:** insert a 36-character name; it fails with SQLSTATE `22001` (string truncation). The column type, `varchar(35)`, refuses it before the check constraint is evaluated, so the length check in `ck_workflows_name` is a second line of defence for the rule, not the first.

#### Test: databaseRefusesABlankDescription
- **Act / Assert:** insert a description of three spaces; it fails with SQLSTATE `23514` and a message naming `ck_workflows_description`.

#### Test: databaseAcceptsARowThatMeetsTheRules
- **Act / Assert:** insert a valid row; `workflows` counts 1. This is the control for the refusals above.

### `environment/EnvironmentDeleteSliceTest` (S)

#### Test: otherIntegrityFailureIsNotReportedAsEnvironmentInUse
- **Arrange:** delete fails with an unrelated `DataIntegrityViolationException`.
- **Assert:** 500 problem, `title` `Internal Server Error`; no workflow lookup.

#### Test: stalePreconditionOnDeleteNamesTheEnvironmentResource
- **Arrange:** conditional delete matches no row and the environment exists.
- **Assert:** 412; `detail` is exactly `The If-Match header does not match the current version of the environment.`

### `workflow/WorkflowTest` (core unit)

| Test | Asserts |
| :-- | :-- |
| `acceptsTheLimitsExactly` | the maximum of ten steps is accepted |
| `rejectsElevenSteps` | `IllegalArgumentException` |
| `rejectsOneStep` | `IllegalArgumentException` |
| `rejectsAnEnvironmentListedTwice` | `IllegalArgumentException` |
| `rejectsNamesOutsideTheRules` | parameterised over five names; each `IllegalArgumentException` |
| `rejectsBlankOrNulDescriptions` | `IllegalArgumentException` for both |
| `rejectsMissingValues` | `NullPointerException` for a null name or description |
| `stepsCannotBeChangedThroughTheListPassedIn` | adding to the source list leaves two steps |

### `environment/DomainExceptionsTest` (core unit)

These two replace the earlier precondition test.

| Test | Asserts |
| :-- | :-- |
| `preconditionFailedIsTypedDomainExceptionNamingItsResource` | a `FeaturixDomainException`; message mentions `If-Match`; `resource()` is the one given; no cause |
| `preconditionFailedRejectsNullResource` | `NullPointerException` |

## Also required (no new test cases)

- `LiquibaseMigrationIT` must still pass with the new changeset. It asserts no changeset count today.
- OpenAPI updates and migration rollback have no spec scenario and are not covered here.

## Note on spec examples

The names in "Workflows are listed by name" also sort correctly case-sensitively, so `listReturnsWorkflowsOrderedByNameIgnoringCase` adds a pair that does not.

## Verification

Review fixes, last full run (all passing):

| Suite | Tests |
| :-- | --: |
| api unit | 68 |
| core unit | 21 |
| api integration | 73 |
| persistence integration | 12 |

The Playwright end-to-end suite is not covered by these figures and has to be re-run after this change.
