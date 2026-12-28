# Test Plan

One test case per spec scenario, in dependency order. 86 scenarios (70 in `specs/workspaces/spec.md`, 16 in `specs/workflows/spec.md` under ADDED and MODIFIED), 86 scenario tests, plus a short list of design-derived pins (section 9) that do not map to a scenario and are labelled as such.

## 0. Provenance and honesty notes

- I tried `openspec instructions test-plan --change workspace-api --json`: **no shell tool was available to this subagent, so I could not run it.** I followed `openspec/schemas/sdlc-workflow/templates/test-plan.md` (one block per test: Spec scenario, Arrange, Act, Assert, Mocked / real, Teardown) and the artifact rules of `openspec/schemas/sdlc-workflow/schema.yaml` read directly from disk.
- Nothing in this plan exists yet. Every class named below marked **new** is unbuilt; classes marked **existing** were read from disk. The production classes under test (`WorkspaceService`, `WorkspaceController`, `WorkspaceRules`, ...) do not exist yet, so constructor signatures are taken from `design.md` and are provisional until implemented.
- No figure here is measured. Concurrency expectations (no deadlock, no 5xx) are *reasoned* in `design.md` and stay "pending" until the concurrency ITs run.
- I read `openspec/standards.md` `## Structure and layering` only (lines 38-61) before naming paths: tests live in the same module and feature package as the code they pin; `featurix-core` tests use no Spring; `featurix-persistence` tests never import `featurix-api`.

## 1. Harness decisions (narrowest harness that can assert the risk)

| Level | Harness | Used for | Mirrors (existing) |
| :-- | :-- | :-- | :-- |
| unit | JUnit 5, no Spring, no mocks | pure rules/records in `featurix-core` (design pins only) | `WorkflowTest` |
| contract | `WebTestClient.bindToController` over the **real** controller, Bean Validation, strict JSON codecs, `ApiExceptionHandler`, mapper; **service mocked** | routing, status codes, field errors, serialization; rejection tests also prove nothing was stored via `verifyNoInteractions(workspaceService)` | `WorkflowControllerContractTest` |
| slice | same host; **real** `WorkspaceService` / `WorkflowService`; repositories, `TransactionalOperator` (pass-through) and `Clock` replaced | error precedence order, retry counts, "no write issued", exception-to-problem mapping | `WorkflowServiceSliceTest`, `EnvironmentDeleteSliceTest` |
| integration | `@Tag("integration")` Spring Boot on a random port + Testcontainers `postgres:16-alpine`, nothing mocked | CHECKs, trigger, FK, Liquibase seed, unique index, locking, races, ETag round trips, 256 KB limit | `AbstractApiIT` -> `AbstractWorkflowIT`, `FreshSeedIT`, `EnvironmentDeleteCollisionIT` |

Unit, contract and slice tests use no real PostgreSQL. A scenario that needs the database (CHECK, trigger guarding Global, FK, Liquibase seed, unique index race, row locking, retries against real conflicts) is an integration test; none of those is attempted with mocks.

**Mock-isolation rules**

- `WorkspaceRules`, `Workspace`, `DefaultWorkflow`, the exception types, `WorkspaceMapperImpl`: **no collaborator exists to substitute**. They are tested with real instances. A mock of any of them would be a smell, not coverage.
- Contract tests mock only `WorkspaceService` (and `WorkflowService` for the changed workflow delete). Slice tests mock only `WorkspaceRepository`, `WorkflowRepository`, `TransactionalOperator`, and (for the workflow delete) `WorkspaceService`. Neither ever mocks the controller, validator, codec, handler or mapper.
- The transaction boundary is a pass-through in slices (`Mockito.mock(TransactionalOperator.class, inv -> inv.getArgument(0))`); atomicity and locking are never claimed by a slice, only by an integration test.
- Network boundaries: none (no outbound calls). The only external system is PostgreSQL, real in every integration test.

**Defaults referenced by each case** (a case lists only deviations):

- **[C]** contract host as above. Mocked: `WorkspaceService`. Real: everything else on the HTTP path. Teardown: `validator.close()` in `@AfterEach`. Rejections assert `verifyNoInteractions(workspaceService)`.
- **[S]** slice host. Mocked: repositories, pass-through transaction, `Clock.fixed(2026-12-26T12:00Z)`. Real: controller, validation, handler, `WorkspaceService`, mapper. Teardown: `validator.close()`.
- **[I]** shared-fixture IT. Class extends **new** `AbstractWorkspaceIT` (extends `AbstractWorkflowIT`). Real: application, PostgreSQL, Liquibase migrations. Mocked: nothing. Setup/teardown: the fixture truncates `workspaces, workflows, environments CASCADE` before and after every test (section 2), so the database is empty at the start of each test.
- **[F]** fresh-seed IT. Own container started by `PostgresSupport.start()` (each class gets its own container, as `FreshSeedIT` does), stopped in `@AfterAll`, **never truncated**. Tests must not leave state behind: a test that creates anything deletes it again by id in `finally`, and never edits a seeded row. Real everything, mocked nothing.

## 2. Fixture strategy (the choice `design.md` left to this plan)

`AbstractApiIT.clearAll` becomes `TRUNCATE TABLE workspaces, workflows, environments CASCADE` (bypasses the row trigger, as the design records) and does **not** re-seed. Reason, read from the existing tests: about 25 existing ITs create environments named `Dev`, `Stage`, `Test`, `Production` and assert empty lists or `count(*) = 0` (for example `WorkflowCrudIT.listOnFreshSystemIsEmptyArray`, `WorkflowErrorIT`, `WorkflowUpdateIT`, `EnvironmentDeleteCollisionIT`, `EnvironmentDeleteIT`). Re-seeding would make every one of them fail on a name conflict or a non-empty list. Keeping the shared fixture empty means those tests need no behavioural edit.

Scenarios that start from "a freshly initialized system" are asserted in two dedicated [F] classes on their own containers, because the seed is the thing under test and re-creating it in test code (a second copy of the UUIDs) would only test the copy:

- `SeededSystemIT` (**new**): read-only or self-cleaning tests.
- `GlobalUpdateIT` (**new**): exactly one mutating test (W33), isolated so it cannot disturb the `"1"` ETag the other [F] tests assert.

Rule for [F] classes (documented in the class Javadoc): adding a test that mutates a seeded row there is a defect.

## 3. Files (all paths under `server/`)

| Module / kind | File | Status |
| :-- | :-- | :-- |
| core unit | `featurix-core/src/test/java/io/featurix/core/workspace/WorkspaceRulesTest.java`, `WorkspaceTest.java` | new |
| core unit | `featurix-core/src/test/java/io/featurix/core/workflow/WorkflowInUseExceptionTest.java` | new |
| api contract | `featurix-api/src/test/java/io/featurix/workspace/WorkspaceControllerContractTest.java` | new |
| api slice | `featurix-api/src/test/java/io/featurix/workspace/WorkspaceServiceSliceTest.java` | new |
| api mapper | `featurix-api/src/test/java/io/featurix/workspace/WorkspaceMapperTest.java` | new (mirrors `EnvironmentMapperTest`) |
| api slice | `featurix-api/src/test/java/io/featurix/workflow/WorkflowDeleteSliceTest.java` | new |
| api slice | `featurix-api/src/test/java/io/featurix/workflow/WorkflowServiceSliceTest.java` | existing, adjusted |
| persistence unit | `featurix-persistence/src/test/java/io/featurix/workspace/WorkspaceDefaultWorkflowForeignKeyTest.java` | new |
| persistence IT | `featurix-persistence/src/test/java/io/featurix/workspace/WorkspaceMigrationIT.java`, `WorkspaceRepositoryIT.java` | new |
| api IT (shared fixture) | `featurix-api/src/test/java/io/featurix/` : `AbstractWorkspaceIT`, `WorkspaceCreateIT`, `WorkspaceReadIT`, `WorkspaceUpdateIT`, `WorkspaceDeleteIT`, `WorkspaceUniquenessIT`, `WorkspaceConcurrencyIT`, `WorkspaceWorkflowRenameIT`, `WorkspaceWorkflowCollisionIT`, `WorkspaceErrorIT`, `WorkspaceAnonymousAccessIT`, `WorkspaceDatabaseRulesIT`, `WorkflowInUseIT` | new |
| api IT ([F]) | `featurix-api/src/test/java/io/featurix/SeededSystemIT.java`, `GlobalUpdateIT.java` | new |

Existing ITs sit flat in `io.featurix` (not feature sub-packages); the new ITs follow that precedent so they can reach the package-private `AbstractApiIT`/`PostgresSupport`.

## 4. Traceability

Level legend: **C** contract, **S** slice, **I** integration shared fixture, **F** integration fresh-seed. "Existing" means the test already exists and is retained (named from the directory listing and greps I ran).

### 4.1 `specs/workspaces/spec.md` (70)

| ID | Scenario | Test name | Level | File |
| :-- | :-- | :-- | :-- | :-- |
| W01 | Create a workspace | `createReturns201WithLocationEtagOneAndJoinedWorkflowName` | I | WorkspaceCreateIT |
| W02 | A workflow is shared by two workspaces | `twoWorkspacesMayShareOneDefaultWorkflow` | I | WorkspaceCreateIT |
| W03 | A rejected create stores nothing | `createWithUnknownWorkflowStoresNothing` | I | WorkspaceCreateIT |
| W04 | Body properties | `responseBodiesHaveExactlyTheSixPropertiesAndNoVersion` | C | WorkspaceControllerContractTest |
| W05 | A renamed workflow shows its new name | `retrievedWorkspaceShowsTheRenamedWorkflowName` | I | WorkspaceWorkflowRenameIT |
| W06 | Boundary lengths and repeated separators are accepted | `boundaryLengthsAndRepeatedSeparatorsAreStoredAsSent` | I | WorkspaceCreateIT |
| W07 | Missing name is rejected | `missingNameIsRejected` | C | WorkspaceControllerContractTest |
| W08 | Name of the wrong length is rejected | `nameOfTheWrongLengthIsRejected` | C | WorkspaceControllerContractTest |
| W09 | Disallowed characters are rejected | `disallowedNameCharactersAreRejected` | C | WorkspaceControllerContractTest |
| W10 | Leading or trailing separator is rejected | `leadingOrTrailingSeparatorInNameIsRejected` | C | WorkspaceControllerContractTest |
| W11 | Name differing only in case is rejected on create | `createWithNameDifferingOnlyInCaseReturns409` | I | WorkspaceUniquenessIT |
| W12 | Renaming to another workspace's name is rejected | `renameToAnotherWorkspacesNameReturns409AndKeepsEverything` | I | WorkspaceUniquenessIT |
| W13 | A workspace can change the case of its own name | `workspaceMayChangeTheCaseOfItsOwnName` | I | WorkspaceUniquenessIT |
| W14 | Concurrent creation of one name | `concurrentCreatesOfOneNameYieldOne201AndOne409` | I | WorkspaceUniquenessIT |
| W15 | Maximum length is accepted | `descriptionOfMaximumLengthIsStoredAsSent` | I | WorkspaceCreateIT |
| W16 | Missing or blank description is rejected | `missingOrBlankDescriptionIsRejected` | C | WorkspaceControllerContractTest |
| W17 | Over-long description is rejected | `overLongDescriptionIsRejected` | C | WorkspaceControllerContractTest |
| W18 | U+0000 in a description is rejected | `nulCharacterInDescriptionIsRejected` | C | WorkspaceControllerContractTest |
| W19 | Supplementary characters count as two | `supplementaryCharactersInDescriptionCountAsTwo` | I | WorkspaceCreateIT |
| W20 | Missing default workflow is rejected | `missingOrNullDefaultWorkflowIsRejected` | C | WorkspaceControllerContractTest |
| W21 | Malformed default workflow is rejected | `malformedDefaultWorkflowIsRejected` | C | WorkspaceControllerContractTest |
| W22 | Unknown default workflow is rejected | `unknownDefaultWorkflowIsReportedAsUnknownWorkflow` | S | WorkspaceServiceSliceTest |
| W23 | Update changes the default workflow | `updateChangesTheDefaultWorkflow` | I | WorkspaceUpdateIT |
| W24 | Update with an unknown default workflow changes nothing | `updateWithUnknownDefaultWorkflowChangesNothing` | I | WorkspaceUpdateIT |
| W25 | The response-only object is not accepted in a request | `defaultWorkflowObjectInARequestIsRejected` | C | WorkspaceControllerContractTest |
| W26 | A fresh system lists only Global | `freshSystemListsOneWorkspaceGlobalWithStandardRelease` | F | SeededSystemIT |
| W27 | Retrieve Global | `freshSystemGlobalHasEtagOneAndStableId` | F | SeededSystemIT |
| W28 | Create Global | `createGlobalReturns409AndLeavesOneGlobal` | F | SeededSystemIT |
| W29 | Create Global in other letter case | `createGlobalInOtherLetterCaseReturns409AndStoresNothing` | S | WorkspaceServiceSliceTest |
| W30 | Renaming Global is refused | `renamingGlobalIsRefused` | S | WorkspaceServiceSliceTest |
| W31 | Changing only the case of Global's name is refused | `changingOnlyTheCaseOfGlobalsNameIsRefused` | S | WorkspaceServiceSliceTest |
| W32 | Renaming another workspace to Global is refused | `renamingAnotherWorkspaceToGlobalIsRefused` | S | WorkspaceServiceSliceTest |
| W33 | Global keeps its name while other fields change | `globalKeepsItsNameWhileDescriptionAndWorkflowChange` | F | GlobalUpdateIT |
| W34 | Delete Global | `deleteOfGlobalReturns409AndGlobalRemains` | F | SeededSystemIT |
| W35 | Stale If-Match on Global | `staleIfMatchOnDeleteOfGlobalReturns412` | S | WorkspaceServiceSliceTest |
| W36 | Oversized request body is rejected | `oversizedRequestBodyIsA4xxAndStoresNothing` | I | WorkspaceErrorIT |
| W37 | Workspaces are listed by name | `workspacesAreListedByNameIgnoringCase` | F | SeededSystemIT |
| W38 | Global alone on a fresh system | `freshSystemListIsASingleGlobalElement` | F | SeededSystemIT |
| W39 | Retrieve an existing workspace | `retrieveReturnsBodyAndQuotedVersionEtag` | I | WorkspaceReadIT |
| W40 | Unknown workspace | `retrieveOfUnknownWorkspaceReturns404` | S | WorkspaceServiceSliceTest |
| W41 | Update replaces all three fields | `updateReplacesNameDescriptionAndDefaultWorkflow` | I | WorkspaceUpdateIT |
| W42 | A rejected update changes nothing | `rejectedUpdateChangesNothing` | I | WorkspaceUpdateIT |
| W43 | Update of an unknown workspace | `updateOfUnknownWorkspaceReturns404` | S | WorkspaceServiceSliceTest |
| W44 | Invalid body is reported before an unknown workflow | `invalidBodyIsReportedBeforeAnUnknownWorkflowOnCreate` | C | WorkspaceControllerContractTest |
| W45 | Unknown workflow is reported before a reserved name | `unknownWorkflowIsReportedBeforeAReservedNameOnCreate` | S | WorkspaceServiceSliceTest |
| W46 | Reserved name is reported as reserved | `reservedNameOnCreateIsReportedAsReserved` | S | WorkspaceServiceSliceTest |
| W47 | Invalid body is reported before an unknown workspace | `invalidBodyIsReportedBeforeAnUnknownWorkspaceOnUpdate` | C | WorkspaceControllerContractTest |
| W48 | Unknown workspace is reported before stale tag and bad workflow | `unknownWorkspaceIsReportedBeforeStaleTagAndBadWorkflow` | S | WorkspaceServiceSliceTest |
| W49 | Stale tag is reported before a bad workflow | `staleTagIsReportedBeforeABadWorkflow` | S | WorkspaceServiceSliceTest |
| W50 | Bad workflow is reported before a locked name | `badWorkflowIsReportedBeforeALockedGlobalName` | S | WorkspaceServiceSliceTest |
| W51 | Locked name is reported before a duplicate name | `lockedGlobalNameIsReportedBeforeADuplicateName` | S | WorkspaceServiceSliceTest |
| W52 | Malformed If-Match on an unknown workspace | `malformedIfMatchOnUpdateOfUnknownWorkspaceReturns412` | S | WorkspaceServiceSliceTest |
| W53 | Workspace deleted during a conditional update | `workspaceDeletedDuringConditionalUpdateReturns404` | I | WorkspaceConcurrencyIT |
| W54 | Delete with a malformed If-Match on an unknown workspace | `malformedIfMatchOnDeleteOfUnknownWorkspaceReturns412` | S | WorkspaceServiceSliceTest |
| W55 | Delete an existing workspace | `deleteRemovesTheWorkspaceButNotItsWorkflow` | I | WorkspaceDeleteIT |
| W56 | Delete of an unknown workspace | `deleteOfUnknownWorkspaceReturns404` | S | WorkspaceServiceSliceTest |
| W57 | Unknown workspace is reported before a stale tag | `unknownWorkspaceIsReportedBeforeAStaleTagOnDelete` | S | WorkspaceServiceSliceTest |
| W58 | Matching If-Match | `matchingIfMatchUpdatesAndReturnsNextEtag` | I | WorkspaceConcurrencyIT |
| W59 | Stale If-Match on update | `staleIfMatchOnUpdateReturns412AndChangesNothing` | I | WorkspaceConcurrencyIT |
| W60 | Stale If-Match on delete | `staleIfMatchOnDeleteReturns412AndKeepsWorkspace` | I | WorkspaceConcurrencyIT |
| W61 | Retries are exhausted | `exhaustedUpdateRetriesReturn409` | S | WorkspaceServiceSliceTest |
| W62 | Version and timestamp survive a workflow rename | `workflowRenameKeepsWorkspaceEtagAndUpdatedAt` | I | WorkspaceWorkflowRenameIT |
| W63 | An If-Match taken before a workflow rename still succeeds | `ifMatchTakenBeforeAWorkflowRenameStillSucceeds` | I | WorkspaceWorkflowRenameIT |
| W64 | Workspace create collides with deletion of its default workflow | `createCollidingWithDeleteOfItsDefaultWorkflowEndsIn201And409Or204And400` | I | WorkspaceWorkflowCollisionIT |
| W65 | Workspace update collides with deletion of its new default workflow | `updateCollidingWithDeleteOfItsNewDefaultWorkflowEndsIn200And409Or204And400` | I | WorkspaceWorkflowCollisionIT |
| W66 | No workspace is left pointing at a missing workflow | `noWorkspaceIsLeftPointingAtAMissingWorkflowAfterCollisions` | I | WorkspaceWorkflowCollisionIT |
| W67 | Unknown property is rejected | `unknownPropertyIsRejected` | C | WorkspaceControllerContractTest |
| W68 | Unreadable request is rejected | `unreadableRequestIsA400Problem` | C | WorkspaceControllerContractTest |
| W69 | Read without credentials | `listWithoutCredentialsReturns200` | I | WorkspaceAnonymousAccessIT |
| W70 | Write without credentials | `createWithoutCredentialsReturns201` | I | WorkspaceAnonymousAccessIT |

### 4.2 `specs/workflows/spec.md` (16)

| ID | Scenario | Test name | Level | File |
| :-- | :-- | :-- | :-- | :-- |
| S01 | A fresh system has Standard Release | `freshSystemHasOnlyStandardReleaseWithFourOrderedSteps` | F | SeededSystemIT |
| S02 | Standard Release steps use the seeded environments | `standardReleaseStepsReferenceTheSeededEnvironmentsById` | F | SeededSystemIT |
| S03 | Standard Release reserves its name | `workflowNamedStandardReleaseInOtherCaseReturns409` | F | SeededSystemIT |
| S04 | Standard Release cannot be deleted while Global uses it | `standardReleaseCannotBeDeletedWhileGlobalUsesIt` | F | SeededSystemIT |
| S05 | Seeded environments are in use | `seededEnvironmentIsInUseByStandardRelease` | F | SeededSystemIT |
| S06 | Deletion retries are exhausted | `exhaustedWorkflowDeleteRetriesReturn409NamingNoWorkspace` | S | WorkflowDeleteSliceTest |
| S07 | Workflows are listed by name | `workflowsAreListedByNameAlongsideStandardRelease` | F | SeededSystemIT |
| S08 | No workflows exist | `freshSystemWorkflowListIsOnlyStandardRelease` | F | SeededSystemIT |
| S09 | Deleting every other workflow leaves the seeded one | `deletingEveryClientWorkflowLeavesStandardRelease` | F | SeededSystemIT |
| S10 | Delete with a malformed If-Match on an unknown workflow | `malformedIfMatchOnDeleteOfUnknownWorkflowReturns412` | S | WorkflowServiceSliceTest (existing, adjusted) |
| S11 | Delete an existing workflow | `deleteRemovesWorkflowButNoEnvironment` | I | WorkflowCrudIT (existing, retained) |
| S12 | Delete of an unknown workflow | `deleteUnknownWorkflowReturns404` | I | WorkflowCrudIT (existing, retained) |
| S13 | Delete of a workflow in use is refused | `deleteOfWorkflowInUseReturns409NamingEveryWorkspace` | I | WorkflowInUseIT |
| S14 | Stale If-Match on a workflow in use | `staleIfMatchOnWorkflowInUseReturns412` | I | WorkflowInUseIT |
| S15 | Unknown workflow is reported before the in-use refusal | `unknownWorkflowIsReportedBeforeTheInUseRefusal` | S | WorkflowDeleteSliceTest |
| S16 | A released workflow can be deleted | `releasedWorkflowCanBeDeleted` | I | WorkflowInUseIT |

Counts: contract 15, slice 22 (19 workspace + 3 workflow), shared-fixture IT 34 (29 + 5), fresh-seed IT 15 (7 + 8) = **86**. No scenario is a pure unit test: every scenario is phrased as an HTTP or database outcome, so unit tests appear only as design pins (section 9).

Ordering note on S11/S12: both already exist and pass today; they stay valid because the fixture is empty and the workflow used is the default of no workspace. They are mapped, not rewritten. Their assertion that no environment is deleted is unchanged.

## 5. Unit tests (`featurix-core`) — design pins, no scenario

Real instances only; **no collaborator exists**, so no mocks, and a fabricated mock here would be a smell.

### WorkspaceRulesTest (new) — see D01-D04 in section 9.

### WorkspaceTest (new) — see D05 in section 9.

## 6. Contract tests — `WorkspaceControllerContractTest` [C]

Setup: `@BeforeEach` builds `WorkspaceController(workspaceService, new WorkspaceMapperImpl())` with `ApiExceptionHandler`, `LocalValidatorFactoryBean`, `WebJsonConfiguration` codecs. Constants: valid body `{"name":"Payments team","description":"Payments toggles","defaultWorkflowId":"<UUID>"}`. Helpers `post`, `put`, `assertFieldError(result, status, field, code)` as in `WorkflowControllerContractTest`. Every case below is mocked-service + real HTTP stack; teardown `validator.close()`.

### Test: missingNameIsRejected
- **Spec scenario:** workspaces / Workspace name rules / Missing name is rejected
- **Arrange:** two bodies: `name` absent, and `"name":null`, otherwise valid.
- **Act:** `POST /api/v1/workspaces` each.
- **Assert:** 400 `application/problem+json`; `errors` has exactly one entry with `field=name`, `code=REQUIRED`, non-blank `message`; `instance` starts `/api/v1/workspaces`; `verifyNoInteractions(workspaceService)`.
- **Mocked / real:** [C]. **Teardown:** [C].

### Test: nameOfTheWrongLengthIsRejected
- **Spec scenario:** Workspace name rules / Name of the wrong length is rejected
- **Arrange:** names of 4 characters (`Rel1`) and 36 characters; and a PUT with the 4-character name.
- **Act:** POST both, PUT one.
- **Assert:** 400, `name`:`INVALID_LENGTH`; the message names the limit 35 and not 36 (mirrors the workflow test); service untouched.
- **Mocked / real:** [C]. **Teardown:** [C].

### Test: disallowedNameCharactersAreRejected
- **Spec scenario:** Workspace name rules / Disallowed characters are rejected
- **Arrange:** parameter rows `Payments_team`, `Payments.team`, `Paymént team`, a name containing a tab (`\t` in JSON), and a name with a trailing newline.
- **Act:** POST each.
- **Assert:** 400, `name`:`INVALID_FORMAT` for every row; service untouched. The trailing-newline row guards `$` vs `\z` in the regex (a name ending in `\n` must not pass).
- **Mocked / real:** [C]. **Teardown:** [C].

### Test: leadingOrTrailingSeparatorInNameIsRejected
- **Spec scenario:** Workspace name rules / Leading or trailing separator is rejected
- **Arrange / Act:** rows ` Payments`, `Payments `, `-Payments`, `Payments-`; POST each.
- **Assert:** 400, `name`:`INVALID_FORMAT`; service untouched.
- **Mocked / real:** [C]. **Teardown:** [C].

### Test: missingOrBlankDescriptionIsRejected
- **Spec scenario:** Workspace description rules / Missing or blank description is rejected
- **Arrange / Act:** `description` absent, `null`, `""`, `"   "`; POST each.
- **Assert:** 400, `description`:`REQUIRED` (existing workflow behaviour reused; the code is the one `FieldErrors` already produces); service untouched.
- **Mocked / real:** [C]. **Teardown:** [C].

### Test: overLongDescriptionIsRejected
- **Spec scenario:** Workspace description rules / Over-long description is rejected
- **Arrange:** 256 `x` characters; POST and PUT.
- **Assert:** 400, `description`:`MAX_LENGTH`, message contains `255`, not `500` (guards a copy of the environment limit); service untouched.
- **Mocked / real:** [C]. **Teardown:** [C].

### Test: nulCharacterInDescriptionIsRejected
- **Spec scenario:** Workspace description rules / U+0000 in a description is rejected
- **Arrange:** JSON `"Main\u0000route"` as description; POST and PUT.
- **Assert:** 400, `description`:`INVALID_FORMAT`; `verifyNoInteractions(workspaceService)` (this is the "nothing is stored" half).
- **Mocked / real:** [C]. **Teardown:** [C].

### Test: missingOrNullDefaultWorkflowIsRejected
- **Spec scenario:** Workspace default workflow rules / Missing default workflow is rejected
- **Arrange / Act:** `defaultWorkflowId` absent, then `null`; POST.
- **Assert:** 400, one entry `defaultWorkflowId`:`REQUIRED`; service untouched.
- **Mocked / real:** [C]. **Teardown:** [C].

### Test: malformedDefaultWorkflowIsRejected
- **Spec scenario:** Workspace default workflow rules / Malformed default workflow is rejected
- **Arrange / Act:** `not-a-uuid`, `""`, `1-1-1-1-1`, and the JSON number `5`; POST.
- **Assert:** 400, `defaultWorkflowId`:`INVALID_UUID` for the string rows (field reported on `defaultWorkflowId`, not on a decoder path; that is why the design binds it as a string); for the number row, 400 with a non-blank code on that field; service untouched.
- **Mocked / real:** [C]. **Teardown:** [C].

### Test: defaultWorkflowObjectInARequestIsRejected
- **Spec scenario:** Workspace default workflow rules / The response-only object is not accepted in a request
- **Arrange:** valid body plus `"defaultWorkflow":{"id":"<UUID>","name":"Standard Release"}`.
- **Act:** POST.
- **Assert:** 400, an entry `defaultWorkflow`:`UNKNOWN_PROPERTY`; service untouched.
- **Mocked / real:** [C]. **Teardown:** [C].

### Test: responseBodiesHaveExactlyTheSixPropertiesAndNoVersion
- **Spec scenario:** Workspace response body / Body properties
- **Arrange:** `workspaceService.create(..)` and `get(..)` stubbed to return a `Workspace` whose version is 7 and whose `DefaultWorkflow` is `(id, "Standard Release")`.
- **Act:** POST, then GET `/api/v1/workspaces/{id}`.
- **Assert:** both bodies' property names equal exactly `{id,name,description,defaultWorkflow,createdAt,updatedAt}`; `defaultWorkflow` has exactly `{id,name}`; `createdAt`/`updatedAt` parse as ISO-8601 UTC (`Z`); `ETag` is `"7"` on GET, proving the version travels only in the header. The version being "unmapped, not leaked" is asserted here at the serialization boundary and in `WorkspaceMapperTest` (D06).
- **Mocked / real:** [C]. **Teardown:** [C].

### Test: invalidBodyIsReportedBeforeAnUnknownWorkflowOnCreate
- **Spec scenario:** Workspace create error precedence / Invalid body is reported before an unknown workflow
- **Arrange:** 4-character `name` and a well-formed `defaultWorkflowId` of no workflow.
- **Act:** POST.
- **Assert:** 400 with an `errors` entry for `name` and none for `defaultWorkflowId`; `verifyNoInteractions(workspaceService)` proves the workflow lookup was never reached.
- **Mocked / real:** [C]. **Teardown:** [C].

### Test: invalidBodyIsReportedBeforeAnUnknownWorkspaceOnUpdate
- **Spec scenario:** Workspace update error precedence / Invalid body is reported before an unknown workspace
- **Arrange:** PUT to a random UUID with a 4-character `name`.
- **Assert:** 400, entry for `name`; `verifyNoInteractions(workspaceService)` (a 404 would need the service).
- **Mocked / real:** [C]. **Teardown:** [C].

### Test: unknownPropertyIsRejected
- **Spec scenario:** Workspace error and malformed request handling / Unknown property is rejected
- **Arrange:** valid body plus `"color":"blue"`.
- **Assert:** 400, entry `color`:`UNKNOWN_PROPERTY`; service untouched.
- **Mocked / real:** [C]. **Teardown:** [C].

### Test: unreadableRequestIsA400Problem
- **Spec scenario:** Workspace error and malformed request handling / Unreadable request is rejected
- **Arrange / Act:** POST `{"name":`; POST `text/plain`; GET `/api/v1/workspaces/not-a-uuid`.
- **Assert:** each is 400 `application/problem+json` with `status` 400, matching `instance`, non-blank `title` and `detail`, no `trace`/`stackTrace`, no exception class name in `detail`; the path case has an entry `workspaceId`:`INVALID_UUID` whose message does not say "environment" or "workflow" (guards a copy-paste of the workflow handler). Service untouched.
- **Mocked / real:** [C]. **Teardown:** [C].

## 7. Slice tests

### 7.1 `WorkspaceServiceSliceTest` [S]

Setup: `new WorkspaceService(workspaceRepository, workflowRepository, transactionalOperator, Clock.fixed(NOW, UTC))` (constructor provisional). Fixture entities: `WORKFLOW_ID` (name `Standard Release`), `OTHER_WORKFLOW_ID`, a Global entity built with `WorkspaceRules.GLOBAL_ID`, version 1, and a user workspace `Payments team`. Verbs/helpers as in `WorkflowServiceSliceTest`. All cases: mocked repositories + pass-through transaction + fixed clock; real service/controller/handler; teardown `validator.close()`.

### Test: unknownDefaultWorkflowIsReportedAsUnknownWorkflow
- **Spec scenario:** Workspace default workflow rules / Unknown default workflow is rejected
- **Arrange:** `workflowRepository.lockById(UNKNOWN)` returns `Mono.empty()`.
- **Act:** POST a valid body naming `UNKNOWN`.
- **Assert:** 400, one entry `defaultWorkflowId`:`UNKNOWN_WORKFLOW`; `verify(workspaceRepository, never()).save(any())`.
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: createGlobalInOtherLetterCaseReturns409AndStoresNothing
- **Spec scenario:** Global cannot be created / Create Global in other letter case
- **Arrange:** `lockById(WORKFLOW_ID)` returns the workflow. Rows `GLOBAL`, `global`, `gLoBaL`.
- **Act:** POST each.
- **Assert:** 409 `application/problem+json`, type `workspace-name-reserved`, `detail` `The name Global is reserved.`; `save` never called for any row.
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: renamingGlobalIsRefused
- **Spec scenario:** Global's name is locked and other workspaces cannot take it / Renaming Global is refused
- **Arrange:** `findById(GLOBAL_ID)` returns Global (version 1); `lockById` returns the workflow.
- **Act:** PUT Global with name `Everyone team`.
- **Assert:** 409, type `workspace-name-locked`, `detail` `The name of the Global workspace cannot be changed.`; `save` never called (so name, description, workflow and version cannot have changed).
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: changingOnlyTheCaseOfGlobalsNameIsRefused
- **Spec scenario:** Global's name is locked ... / Changing only the case of Global's name is refused
- **Arrange / Act:** as above, PUT name `GLOBAL`.
- **Assert:** 409 `workspace-name-locked` (not `workspace-name-reserved`: the locked check precedes the reserved check); `save` never called.
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: renamingAnotherWorkspaceToGlobalIsRefused
- **Spec scenario:** Global's name is locked ... / Renaming another workspace to Global is refused
- **Arrange:** `findById(PAYMENTS_ID)` returns `Payments team` (version 1); `lockById` returns the workflow.
- **Act:** PUT name `global`.
- **Assert:** 409 `workspace-name-reserved`, `detail` `The name Global is reserved.`; `save` never called.
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: staleIfMatchOnDeleteOfGlobalReturns412
- **Spec scenario:** Global cannot be deleted / Stale If-Match on Global
- **Arrange:** `findById(GLOBAL_ID)` returns Global at version 2.
- **Act:** DELETE Global with `If-Match: "1"`.
- **Assert:** 412 (not 409); `verify(never())` on both `removeById` and `deleteByIdAndVersion` and `deleteById`.
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: retrieveOfUnknownWorkspaceReturns404
- **Spec scenario:** Retrieve a workspace / Unknown workspace
- **Arrange:** the joined read returns `Mono.empty()`.
- **Act:** GET `/api/v1/workspaces/{random}`.
- **Assert:** 404 `application/problem+json`, type `workspace-not-found`, `instance` is the request path, no stack trace.
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: updateOfUnknownWorkspaceReturns404
- **Spec scenario:** Update a workspace / Update of an unknown workspace
- **Arrange:** `findById` empty.
- **Act:** valid PUT.
- **Assert:** 404 `workspace-not-found`; `lockById` and `save` never called.
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: unknownWorkflowIsReportedBeforeAReservedNameOnCreate
- **Spec scenario:** Workspace create error precedence / Unknown workflow is reported before a reserved name
- **Arrange:** `lockById(UNKNOWN)` empty.
- **Act:** POST name `Global` with `UNKNOWN`.
- **Assert:** 400, entry for `defaultWorkflowId`:`UNKNOWN_WORKFLOW` (not 409); `save` never called.
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: reservedNameOnCreateIsReportedAsReserved
- **Spec scenario:** Workspace create error precedence / Reserved name is reported as reserved
- **Arrange:** `lockById(WORKFLOW_ID)` returns the workflow.
- **Act:** POST name `global`.
- **Assert:** 409, `detail` states `The name Global is reserved.`, title `Reserved workspace name`; `save` never called (so the answer is not the duplicate-name 409 from the database).
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: unknownWorkspaceIsReportedBeforeStaleTagAndBadWorkflow
- **Spec scenario:** Workspace update error precedence / Unknown workspace is reported before stale tag and bad workflow
- **Arrange:** `findById(UNKNOWN_WS)` empty.
- **Act:** PUT valid body with `defaultWorkflowId` of no workflow and `If-Match: "1"`.
- **Assert:** 404; `verify(workflowRepository, never()).lockById(any())`; `save` never called.
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: staleTagIsReportedBeforeABadWorkflow
- **Spec scenario:** Workspace update error precedence / Stale tag is reported before a bad workflow
- **Arrange:** `findById` returns a workspace at version 2.
- **Act:** PUT with `If-Match: "1"` and an unknown `defaultWorkflowId`.
- **Assert:** 412; `lockById` never called; `save` never called.
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: badWorkflowIsReportedBeforeALockedGlobalName
- **Spec scenario:** Workspace update error precedence / Bad workflow is reported before a locked name
- **Arrange:** `findById(GLOBAL_ID)` returns Global; `lockById(UNKNOWN)` empty.
- **Act:** PUT name `Everyone team` with `UNKNOWN`.
- **Assert:** 400, entry `defaultWorkflowId`:`UNKNOWN_WORKFLOW`; `save` never called.
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: lockedGlobalNameIsReportedBeforeADuplicateName
- **Spec scenario:** Workspace update error precedence / Locked name is reported before a duplicate name
- **Arrange:** `findById(GLOBAL_ID)` returns Global; `lockById` returns an existing workflow; `save` would throw `DuplicateKeyException` if reached.
- **Act:** PUT Global with name `Payments team`.
- **Assert:** 409 whose `detail` is `The name of the Global workspace cannot be changed.`; `save` never called (the duplicate path was not reached, so it cannot have been the source of the 409).
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: malformedIfMatchOnUpdateOfUnknownWorkspaceReturns412
- **Spec scenario:** Conditional update of a missing workspace / Malformed If-Match on an unknown workspace
- **Arrange:** `lenient()` stubs (`findById` returns empty) so an unwanted call is a visible failure rather than an unstubbed null.
- **Act:** PUT a valid body with `If-Match: abc` and with `W/"1"`; then an invalid body (4-character name) with `If-Match: abc`.
- **Assert:** valid bodies: 412 `application/problem+json`, `detail` non-blank and not mentioning "workflow" or "environment"; invalid body: 400 with `name:INVALID_LENGTH` (invalid body still first); `verifyNoInteractions(workspaceRepository, workflowRepository)` (the tag is parsed before any read).
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: malformedIfMatchOnDeleteOfUnknownWorkspaceReturns412
- **Spec scenario:** Delete a workspace / Delete with a malformed If-Match on an unknown workspace
- **Arrange:** lenient stubs returning 0 rows / empty.
- **Act:** DELETE random id with `If-Match: abc` and `W/"1"`.
- **Assert:** 412 problem, detail names only the workspace; `verifyNoInteractions(workspaceRepository, workflowRepository)`.
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: deleteOfUnknownWorkspaceReturns404
- **Spec scenario:** Delete a workspace / Delete of an unknown workspace
- **Arrange:** `removeById` returns `Mono.just(0L)`; `existsById` false.
- **Act:** DELETE with no `If-Match`.
- **Assert:** 404 `application/problem+json`, `workspace-not-found`.
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: unknownWorkspaceIsReportedBeforeAStaleTagOnDelete
- **Spec scenario:** Delete a workspace / Unknown workspace is reported before a stale tag
- **Arrange:** `deleteByIdAndVersion(any, 1)` returns `0L`; `existsById` false.
- **Act:** DELETE with `If-Match: "1"`.
- **Assert:** 404 (not 412).
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: exhaustedUpdateRetriesReturn409
- **Spec scenario:** Workspace optimistic concurrency / Retries are exhausted
- **Arrange:** `findById` returns a workspace; `lockById` returns the workflow; `save` is a `defer` answer incrementing a counter and returning `OptimisticLockingFailureException` every time (as the workflow test).
- **Act:** PUT with no `If-Match`.
- **Assert:** 409 `application/problem+json`, `title` `Concurrent update conflict`; save subscriptions == 11 (initial + 10); `transactionalOperator.transactional` called 11 times (each attempt its own transaction); `detail` names no workspace. Real-database exhaustion cannot be reproduced (it needs eleven consecutive lost races), so this is the only assertion of the count; see section 11.
- **Mocked / real:** [S]. **Teardown:** [S].

### 7.2 `WorkflowDeleteSliceTest` [S] (new)

Mirrors `EnvironmentDeleteSliceTest`. Setup: real `WorkflowService` built with mocked `WorkflowRepository`, `EnvironmentRepository`, `WorkflowStepWriter`, a mocked **`WorkspaceService`**, pass-through `TransactionalOperator`, fixed clock; real `WorkflowController` and handler. The foreign-key failure is built exactly like `workflowStepForeignKeyViolation()` but with `WorkspaceDefaultWorkflowForeignKey.CONSTRAINT` and table names `workflows`/`workspaces`: `DataIntegrityViolationException("foreign key", new R2dbcDataIntegrityViolationException(message, "23503"))`.

### Test: exhaustedWorkflowDeleteRetriesReturn409NamingNoWorkspace
- **Spec scenario:** workflows / Workflow deletion is safe against concurrent workspace saves / Deletion retries are exhausted
- **Arrange:** `removeById` and `deleteByIdAndVersion` each return `Mono.defer(...)` that counts and errors with the workspace FK violation; `workspaceService.namesUsingWorkflow(any())` returns `Mono.just(List.of())`.
- **Act:** DELETE without a tag, then with `If-Match: "1"`.
- **Assert:** each is 409 `application/problem+json`, `title` `Concurrent update conflict`, `detail` non-blank and not containing `default workflow of` or any workspace name; counters equal 11 each; the workflow is not reported as deleted (no 204). Real-database exhaustion is not reproducible (section 11).
- **Mocked / real:** [S] with `WorkspaceService` mocked. **Teardown:** `validator.close()`.

### Test: unknownWorkflowIsReportedBeforeTheInUseRefusal
- **Spec scenario:** Delete a workflow / Unknown workflow is reported before the in-use refusal
- **Arrange:** `removeById` returns `0L`, `existsById` false; `workspaceService.namesUsingWorkflow(any())` is `lenient()` returning `["Payments team"]` (workspaces exist).
- **Act:** DELETE a random id with no tag, and with `If-Match: "1"` (`deleteByIdAndVersion` returns 0).
- **Assert:** 404 both times (not 409, not 412); `verify(workspaceService, never()).namesUsingWorkflow(any())`.
- **Mocked / real:** [S]. **Teardown:** `validator.close()`.

### 7.3 `WorkflowServiceSliceTest` (existing, adjusted)

### Test: malformedIfMatchOnDeleteOfUnknownWorkflowReturns412 (existing)
- **Spec scenario:** workflows / Delete a workflow / Delete with a malformed If-Match on an unknown workflow
- **Arrange:** unchanged, plus a new `@Mock WorkspaceService workspaceService` passed to the new `WorkflowService` constructor.
- **Act:** unchanged (`abc`, `W/"1"`).
- **Assert:** unchanged, with `verifyNoInteractions(workflowRepository, environmentRepository, workspaceService)`.
- **Mocked / real:** as the existing class. **Teardown:** existing `validator.close()`.

## 8. Integration tests

All [I] cases extend `AbstractWorkspaceIT` (**new**), which provides: `WORKSPACES = "/api/v1/workspaces"`; `createWorkspace(body)`, `getWorkspace(id)`, `listWorkspaces()`, `putWorkspace(id, body, ifMatch...)`, `deleteWorkspace(id, ifMatch...)`; `workspaceBody(name, description, workflowId)`; `workflowFixture(name)` which creates two environments with generated unique names and a workflow through the real APIs and returns its id; and a lifted `awaitLockWaiters(int)`. `AbstractWorkflowIT.execute/scalar/beginHeldTransaction` are reused.

### 8.1 `WorkspaceCreateIT`

### Test: createReturns201WithLocationEtagOneAndJoinedWorkflowName
- **Spec scenario:** Create a workspace / Create a workspace
- **Arrange:** `workflowFixture("Standard Release")` (a user workflow with that name; the seeded one does not exist in this fixture).
- **Act:** POST name `Payments team`, description `Payments toggles`, that workflow id.
- **Assert:** 201; `ETag` `"1"`; `Location` ends `/api/v1/workspaces/{id}` and a GET of it returns the same body; `createdAt` equals `updatedAt`; `name`/`description` as submitted; `defaultWorkflow.id` is the id and `defaultWorkflow.name` `Standard Release`.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: twoWorkspacesMayShareOneDefaultWorkflow
- **Spec scenario:** Create a workspace / A workflow is shared by two workspaces
- **Arrange:** one workflow, one workspace `Payments team` on it.
- **Act:** POST `Search team` with the same `defaultWorkflowId`.
- **Assert:** 201; list returns both, each `defaultWorkflow` with the same id and name.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: createWithUnknownWorkflowStoresNothing
- **Spec scenario:** Create a workspace / A rejected create stores nothing
- **Arrange:** one existing workspace; capture `listWorkspaces()` body.
- **Act:** POST with a well-formed UUID of no workflow.
- **Assert:** 400 with `defaultWorkflowId`:`UNKNOWN_WORKFLOW`; the list body is equal to the captured body; `scalar("SELECT count(*) FROM workspaces")` unchanged.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: boundaryLengthsAndRepeatedSeparatorsAreStoredAsSent
- **Spec scenario:** Workspace name rules / Boundary lengths and repeated separators are accepted
- **Arrange:** names `Ab-cd` (5), `A` + 33 `b` + `Z` (35), `Dev  --  Prod`.
- **Act:** POST each.
- **Assert:** 201 each; response and a re-read return the name byte for byte (no trimming or collapsing); proves the Bean Validation pattern and `ck_workspaces_name` agree at both boundaries.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: descriptionOfMaximumLengthIsStoredAsSent
- **Spec scenario:** Workspace description rules / Maximum length is accepted
- **Arrange:** a 255-character description.
- **Act:** POST.
- **Assert:** 201; returned and re-read `description` equal the input exactly (fits `varchar(255)`).
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: supplementaryCharactersInDescriptionCountAsTwo
- **Spec scenario:** Workspace description rules / Supplementary characters count as two
- **Arrange:** 127 U+1F600 plus `a` (255 UTF-16 units, 128 code points); 128 U+1F600 (256 units).
- **Act:** POST each, in that order.
- **Assert:** first 201 and re-read equal; second 400 with an `errors` entry for `description`; row count is 1. Note: PostgreSQL `varchar(255)` counts code points, so the database alone would accept the second; the API rule is what this test pins.
- **Mocked / real:** [I]. **Teardown:** [I].

### 8.2 `WorkspaceReadIT`

### Test: retrieveReturnsBodyAndQuotedVersionEtag
- **Spec scenario:** Retrieve a workspace / Retrieve an existing workspace
- **Arrange:** create a workspace, update once (version 2).
- **Act:** GET it.
- **Assert:** 200; exactly `id,name,description,defaultWorkflow,createdAt,updatedAt`; `ETag` `"2"` (quoted decimal); `createdAt` earlier than or equal to `updatedAt`.
- **Mocked / real:** [I]. **Teardown:** [I].

### 8.3 `WorkspaceUpdateIT`

### Test: updateReplacesNameDescriptionAndDefaultWorkflow
- **Spec scenario:** Update a workspace / Update replaces all three fields
- **Arrange:** workspace at ETag `"1"` on workflow A; workflow `Release path` (B).
- **Act:** PUT name `Billing team`, description `Billing toggles`, `defaultWorkflowId` B.
- **Assert:** 200; values as sent; `defaultWorkflow` `{B, "Release path"}`; `ETag` `"2"`; `createdAt` equals the original; `updatedAt` not earlier than before; a GET returns the same.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: updateChangesTheDefaultWorkflow
- **Spec scenario:** Workspace default workflow rules / Update changes the default workflow
- **Arrange:** workspace on a workflow named `Standard Release`; a second workflow `Release path`.
- **Act:** PUT keeping name/description, new `defaultWorkflowId`.
- **Assert:** 200 with `defaultWorkflow.name` `Release path`; the first workflow still exists (GET 200).
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: updateWithUnknownDefaultWorkflowChangesNothing
- **Spec scenario:** Workspace default workflow rules / Update with an unknown default workflow changes nothing
- **Arrange:** workspace; capture GET body and ETag.
- **Act:** PUT same name/description with an unknown well-formed `defaultWorkflowId`.
- **Assert:** 400 with `defaultWorkflowId`:`UNKNOWN_WORKFLOW`; GET body and `ETag` equal the captured values.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: rejectedUpdateChangesNothing
- **Spec scenario:** Update a workspace / A rejected update changes nothing
- **Arrange:** workspace; capture GET body and ETag.
- **Act:** PUT with a *new* name, new description and an unknown `defaultWorkflowId`.
- **Assert:** 400; GET body (name, description, workflow) and `ETag` equal the captured values, including `updatedAt`.
- **Mocked / real:** [I]. **Teardown:** [I].

### 8.4 `WorkspaceDeleteIT`

### Test: deleteRemovesTheWorkspaceButNotItsWorkflow
- **Spec scenario:** Delete a workspace / Delete an existing workspace
- **Arrange:** workflow named `Standard Release`, workspace on it.
- **Act:** DELETE the workspace.
- **Assert:** 204 with an empty body; GET workspace 404 `application/problem+json`; GET workflow 200 (`Standard Release` still exists); `scalar("SELECT count(*) FROM workflow_steps")` unchanged.
- **Mocked / real:** [I]. **Teardown:** [I].

### 8.5 `WorkspaceUniquenessIT`

### Test: createWithNameDifferingOnlyInCaseReturns409
- **Spec scenario:** Workspace names are unique ignoring case / Name differing only in case is rejected on create
- **Arrange:** workspace `Payments team`.
- **Act:** POST `PAYMENTS TEAM` with another valid workflow.
- **Assert:** 409 `application/problem+json`, title `Workspace name conflict`, `detail` `A workspace with the same name already exists.`; list holds only `Payments team`.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: renameToAnotherWorkspacesNameReturns409AndKeepsEverything
- **Spec scenario:** Workspace names are unique ignoring case / Renaming to another workspace's name is rejected
- **Arrange:** `Payments team`, `Search team`; capture `Search team` GET body and ETag.
- **Act:** PUT `Search team` with name `payments team` and a changed description.
- **Assert:** 409; GET body and `ETag` equal the captured values.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: workspaceMayChangeTheCaseOfItsOwnName
- **Spec scenario:** Workspace names are unique ignoring case / A workspace can change the case of its own name
- **Arrange:** `Payments team`.
- **Act:** PUT name `Payments Team`.
- **Assert:** 200, `name` `Payments Team`, `ETag` `"2"` (the unique index does not conflict with the row's own previous value; neither name check in the service fires).
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: concurrentCreatesOfOneNameYieldOne201AndOne409
- **Spec scenario:** Workspace names are unique ignoring case / Concurrent creation of one name
- **Arrange:** one workflow; 20 rounds, each releasing two threads on a `CountDownLatch`.
- **Act:** concurrent POST `Canary team` and `canary TEAM`.
- **Assert:** per round the sorted statuses equal `[201, 409]` and the list has exactly one element; between rounds `clearAll()`. Probabilistic by nature: it can fail to catch a race, it cannot give a false failure (section 11).
- **Mocked / real:** [I]. **Teardown:** [I] plus `clearAll()` in the loop.

### 8.6 `WorkspaceConcurrencyIT`

### Test: matchingIfMatchUpdatesAndReturnsNextEtag
- **Spec scenario:** Workspace optimistic concurrency / Matching If-Match
- **Arrange:** workspace at `"1"`.
- **Act:** PUT with `If-Match: "1"`.
- **Assert:** 200, `ETag` `"2"`.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: staleIfMatchOnUpdateReturns412AndChangesNothing
- **Spec scenario:** Workspace optimistic concurrency / Stale If-Match on update
- **Arrange:** workspace updated once (`"2"`); capture body.
- **Act:** PUT with `If-Match: "1"` and a changed name/description.
- **Assert:** 412 `application/problem+json`; GET body and `ETag` `"2"` unchanged.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: staleIfMatchOnDeleteReturns412AndKeepsWorkspace
- **Spec scenario:** Workspace optimistic concurrency / Stale If-Match on delete
- **Arrange:** workspace at `"2"`.
- **Act:** DELETE with `If-Match: "1"`.
- **Assert:** 412; GET returns 200 with `ETag` `"2"`.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: workspaceDeletedDuringConditionalUpdateReturns404
- **Spec scenario:** Conditional update of a missing workspace / Workspace deleted during a conditional update
- **Arrange:** workspace at `"1"`. `beginHeldTransaction()`, then `DELETE FROM workspaces WHERE id = $1` inside it (uncommitted). Mirrors `WorkflowConcurrencyIT.workflowDeletedDuringConditionalUpdateReturns404`.
- **Act:** async PUT with `If-Match: "1"`; poll `pg_stat_activity` until a session waits on a lock for `UPDATE%workspaces%`; commit the holder.
- **Assert:** the PUT returns 404 `application/problem+json` (not 412, not 5xx); GET 404; `count(*) FROM workspaces` is 0. `finally` closes the holder connection.
- **Mocked / real:** [I]; the held transaction is a second real connection. **Teardown:** [I] plus connection close.

### 8.7 `WorkspaceWorkflowRenameIT`

### Test: retrievedWorkspaceShowsTheRenamedWorkflowName
- **Spec scenario:** Workspace response body / A renamed workflow shows its new name
- **Arrange:** workflow `Release path`, workspace on it.
- **Act:** PUT the workflow with name `Release route` (same steps), then GET the workspace.
- **Assert:** `defaultWorkflow.name` `Release route`; `defaultWorkflow.id` unchanged.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: workflowRenameKeepsWorkspaceEtagAndUpdatedAt
- **Spec scenario:** Workflow renames do not change workspace versions / Version and timestamp survive a workflow rename
- **Arrange:** workspace at `"1"` on `Release path`; capture `updatedAt`.
- **Act:** rename the workflow, GET the workspace.
- **Assert:** `defaultWorkflow.name` `Release route`; `ETag` still `"1"`; `updatedAt` equals the captured value; `scalar("SELECT version FROM workspaces")` still 1 (proves nothing was written to the row).
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: ifMatchTakenBeforeAWorkflowRenameStillSucceeds
- **Spec scenario:** Workflow renames do not change workspace versions / An If-Match taken before a workflow rename still succeeds
- **Arrange:** workspace at `"1"`; rename its workflow.
- **Act:** PUT the workspace with `If-Match: "1"`.
- **Assert:** 200, `ETag` `"2"`.
- **Mocked / real:** [I]. **Teardown:** [I].

### 8.8 `WorkspaceWorkflowCollisionIT`

Mirrors `EnvironmentDeleteCollisionIT`: one test per scenario that runs the forced orderings (held transactions, lock waits observed in `pg_stat_activity`, never sleeps) and then unforced rounds, with `clearAll()` between phases.

### Test: createCollidingWithDeleteOfItsDefaultWorkflowEndsIn201And409Or204And400
- **Spec scenario:** Workspace saves are safe against concurrent workflow deletion / Workspace create collides with deletion of its default workflow
- **Arrange:** (a) delete-first: workflow `Collide A` used by no workspace; a held transaction deletes its row (uncommitted). (b) save-first: workflow `Collide B`; a held transaction inserts a workspace named `Collide ws` (uncommitted), so the create's insert will wait after it has locked the workflow. (c) 20 unforced rounds with a start latch.
- **Act:** (a) async create naming A; `awaitLockWaiters(1)`; commit holder. (b) async create `Collide ws` naming B; `awaitLockWaiters(1)`; async `DELETE B`; `awaitLockWaiters(2)`; roll back holder. (c) release a create and a delete together.
- **Assert:** (a) create 400 with `defaultWorkflowId`:`UNKNOWN_WORKFLOW`, A is 404, no workspace stored. (b) create 201, delete 409 `application/problem+json` whose `detail` is `The workflow is the default workflow of these workspaces: Collide ws.`, B still 200. (c) every round is exactly (201, 409) or (204, 400); no status >= 500 anywhere.
- **Mocked / real:** [I], real PostgreSQL locks only. **Teardown:** holder closed in `finally`; `clearAll()` between phases.

### Test: updateCollidingWithDeleteOfItsNewDefaultWorkflowEndsIn200And409Or204And400
- **Spec scenario:** Workspace saves are safe ... / Workspace update collides with deletion of its new default workflow
- **Arrange:** a workspace on workflow A; workflow B used by no workspace. (a) a held transaction deletes B (uncommitted). (b) a held transaction runs `SELECT 1 FROM workspaces WHERE id = $1 FOR UPDATE`, so the update's `UPDATE` waits after it has locked B. (c) 20 unforced rounds.
- **Act:** (a) async PUT moving the workspace to B; `awaitLockWaiters(1)`; commit. (b) async PUT to B; `awaitLockWaiters(1)`; async `DELETE B`; `awaitLockWaiters(2)`; roll back the holder. (c) concurrent PUT and DELETE.
- **Assert:** (a) update 400 `defaultWorkflowId`:`UNKNOWN_WORKFLOW`, workspace still on A with unchanged ETag. (b) update 200 and delete 409 naming the workspace. (c) every round is (200, 409) or (400, 204); never 5xx.
- **Mocked / real:** [I]. **Teardown:** as above.

### Test: noWorkspaceIsLeftPointingAtAMissingWorkflowAfterCollisions
- **Spec scenario:** Workspace saves are safe ... / No workspace is left pointing at a missing workflow
- **Arrange:** after each phase of both tests above (shared private helper `assertNoDanglingDefaultWorkflows()`), plus a dedicated 20-round loop of create/update/delete races on three workflows.
- **Act:** `listWorkspaces()`; for each element GET `/api/v1/workflows/{defaultWorkflow.id}`.
- **Assert:** every GET is 200 and the workflow `name` equals `defaultWorkflow.name`; additionally `scalar("SELECT count(*) FROM workspaces w LEFT JOIN workflows f ON f.id = w.default_workflow_id WHERE f.id IS NULL")` is 0 (a query the API cannot answer, because the API read is an inner join and would hide a dangling row).
- **Mocked / real:** [I]. **Teardown:** [I].

### 8.9 `WorkspaceErrorIT`

### Test: oversizedRequestBodyIsA4xxAndStoresNothing
- **Spec scenario:** Workspace request size limit / Oversized request body is rejected
- **Arrange:** a create body larger than 256 KB (padded description of 300 000 characters).
- **Act:** POST.
- **Assert:** a 4xx `application/problem+json` and not 5xx; row count of `workspaces` unchanged. Integration-only because the limit is configured globally for the application, not in the controller (mirrors `WorkflowErrorIT.oversizedBodyIsA4xxAndStoresNothing`); a contract test would only exercise test-local codec settings.
- **Mocked / real:** [I]. **Teardown:** [I].

### 8.10 `WorkspaceAnonymousAccessIT`

### Test: listWithoutCredentialsReturns200
- **Spec scenario:** Unauthenticated access to the Workspace API / Read without credentials
- **Arrange:** none; no `Authorization` header.
- **Act:** GET `/api/v1/workspaces`.
- **Assert:** 200. This assertion can only fail once authentication is introduced; it is a regression guard for the stated contract, not a defect finder today.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: createWithoutCredentialsReturns201
- **Spec scenario:** Unauthenticated access / Write without credentials
- **Arrange:** a workflow; no `Authorization` header.
- **Act:** POST a valid workspace.
- **Assert:** 201 (same caveat).
- **Mocked / real:** [I]. **Teardown:** [I].

### 8.11 `WorkflowInUseIT` (workflows delta, shared fixture)

### Test: deleteOfWorkflowInUseReturns409NamingEveryWorkspace
- **Spec scenario:** workflows / Delete a workflow / Delete of a workflow in use is refused
- **Arrange:** workflow `Release path`; workspaces `Search team` and `Payments team` on it (created in that order, so a name sort must reorder them); capture both workspace bodies, ETags and the workflow body/ETag.
- **Act:** DELETE `Release path` without a tag, then with the matching `If-Match`.
- **Assert:** both 409 `application/problem+json`, type `https://featurix.io/problems/workflow-in-use`, title `Workflow in use`, `detail` exactly `The workflow is the default workflow of these workspaces: Payments team, Search team.`; the workflow and both workspaces (bodies and ETags) equal the captures.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: staleIfMatchOnWorkflowInUseReturns412
- **Spec scenario:** Delete a workflow / Stale If-Match on a workflow in use
- **Arrange:** workflow used as a workspace default; update the workflow once (`"2"`).
- **Act:** DELETE with `If-Match: "1"`.
- **Assert:** 412 (not 409); workflow GET 200 with `"2"`; workspace unchanged.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: releasedWorkflowCanBeDeleted
- **Spec scenario:** Delete a workflow / A released workflow can be deleted
- **Arrange:** workflows X and Y; one workspace on X; a second workspace on Y; a spare workflow Z.
- **Act:** (a) delete the workspace on X, then DELETE X. (b) PUT the workspace on Y to Z, then DELETE Y.
- **Assert:** both DELETEs 204; X and Y are 404; the surviving workspace shows Z; no workspace is deleted by a workflow delete.
- **Mocked / real:** [I]. **Teardown:** [I].

### 8.12 `SeededSystemIT` [F] (new)

Setup: `@SpringBootTest(RANDOM_PORT)`, `@Tag("integration")`, own `PostgresSupport.start()` container, `WebTestClient` per test, `@AfterAll POSTGRES.stop()`. Constants read from the real API at runtime, never copied into the test: seeded environment ids come from `GET /api/v1/environments`.

### Test: freshSystemListsOneWorkspaceGlobalWithStandardRelease
- **Spec scenario:** Global workspace exists from the start / A fresh system lists only Global
- **Arrange:** none.
- **Act:** GET `/api/v1/workspaces`.
- **Assert:** 200; array size 1; `name` `Global`; `defaultWorkflow.name` `Standard Release`; exactly the six properties.
- **Mocked / real:** [F]. **Teardown:** none.

### Test: freshSystemGlobalHasEtagOneAndStableId
- **Spec scenario:** Global workspace exists from the start / Retrieve Global
- **Arrange:** the id from the list.
- **Act:** GET Global twice.
- **Assert:** 200; `name` `Global`; `ETag` `"1"`; `description` non-blank and at most 255 characters; `createdAt`/`updatedAt` ISO-8601 UTC; the id parses as a UUID and is identical across both retrievals.
- **Mocked / real:** [F]. **Teardown:** none.

### Test: freshSystemListIsASingleGlobalElement
- **Spec scenario:** List workspaces / Global alone on a fresh system
- **Arrange:** none.
- **Act:** GET `/api/v1/workspaces`.
- **Assert:** 200, array of length exactly 1 whose only element is `Global`. (Distinct from W26 by asserting the exact-length array contract of "List workspaces", not the seeded default workflow.)
- **Mocked / real:** [F]. **Teardown:** none.

### Test: createGlobalReturns409AndLeavesOneGlobal
- **Spec scenario:** Global cannot be created / Create Global
- **Arrange:** the seeded workflow id from `GET /api/v1/workflows`.
- **Act:** POST name `Global`, valid description and workflow.
- **Assert:** 409 `application/problem+json`, type `workspace-name-reserved`; list still has exactly one workspace named `Global` and its body equals the pre-call body.
- **Mocked / real:** [F]. **Teardown:** none (the request is refused).

### Test: deleteOfGlobalReturns409AndGlobalRemains
- **Spec scenario:** Global cannot be deleted / Delete Global
- **Arrange:** capture Global's GET body and ETag.
- **Act:** DELETE Global with no `If-Match`.
- **Assert:** 409 `application/problem+json` (not 500: the trigger's 23001 would surface as 500, so a 409 proves the service decided first), type `global-workspace-undeletable`, `detail` `The Global workspace cannot be deleted.`; GET returns the captured body and `"1"`.
- **Mocked / real:** [F]. **Teardown:** none.

### Test: workspacesAreListedByNameIgnoringCase
- **Spec scenario:** List workspaces / Workspaces are listed by name
- **Arrange:** create `payments team` and `Alpha team` on the seeded workflow; delete both by id in `finally`.
- **Act:** GET `/api/v1/workspaces`.
- **Assert:** names in order `Alpha team`, `Global`, `payments team` (a binary sort would put `Global` first, and `payments team` last for a case-sensitive sort only by luck; the lowercase `p` vs uppercase `G` makes the case-insensitive order observable); each element has `defaultWorkflow` with id and name.
- **Mocked / real:** [F]. **Teardown:** delete the two created workspaces; seeded rows untouched.

### Test: freshSystemHasOnlyStandardReleaseWithFourOrderedSteps
- **Spec scenario:** workflows / Standard Release workflow exists from the start / A fresh system has Standard Release
- **Arrange:** none.
- **Act:** GET `/api/v1/workflows`, then GET the element by id.
- **Assert:** 200; array size 1; `name` `Standard Release`; description non-blank, at most 255; step names exactly `Dev, Test, Stage, Production` in that order; retrieval `ETag` `"1"`.
- **Mocked / real:** [F]. **Teardown:** none.

### Test: standardReleaseStepsReferenceTheSeededEnvironmentsById
- **Spec scenario:** Standard Release workflow exists from the start / Standard Release steps use the seeded environments
- **Arrange:** GET `Standard Release` and GET `/api/v1/environments`.
- **Act:** join step `environmentId` to environment `id`.
- **Assert:** for each step the environment with equal `id` has the same `name` as the step; four distinct ids.
- **Mocked / real:** [F]. **Teardown:** none.

### Test: workflowNamedStandardReleaseInOtherCaseReturns409
- **Spec scenario:** Standard Release workflow exists from the start / Standard Release reserves its name
- **Arrange:** two seeded environment ids; capture the workflow list.
- **Act:** POST workflow `STANDARD RELEASE` with those two ids.
- **Assert:** 409 `application/problem+json`; list equals the captured list (seeded workflow unchanged, still one element).
- **Mocked / real:** [F]. **Teardown:** none.

### Test: standardReleaseCannotBeDeletedWhileGlobalUsesIt
- **Spec scenario:** Standard Release workflow exists ... / Standard Release cannot be deleted while Global uses it
- **Arrange:** the seeded workflow id and its ETag.
- **Act:** DELETE it (no tag), then with the matching tag.
- **Assert:** both 409 `application/problem+json`, `detail` contains `Global` (exact text `The workflow is the default workflow of these workspaces: Global.`); GET still 200 with `"1"`; Global unchanged.
- **Mocked / real:** [F]. **Teardown:** none.

### Test: seededEnvironmentIsInUseByStandardRelease
- **Spec scenario:** Standard Release workflow exists ... / Seeded environments are in use
- **Arrange:** the id of `Dev`.
- **Act:** DELETE `Dev`.
- **Assert:** 409 `application/problem+json` whose `detail` contains `Standard Release`; GET `Dev` 200; no `EnvironmentService` change was needed (this pins the knock-on in `design.md`).
- **Mocked / real:** [F]. **Teardown:** none.

### Test: workflowsAreListedByNameAlongsideStandardRelease
- **Spec scenario:** workflows / List workflows / Workflows are listed by name
- **Arrange:** create `beta path` and `Alpha path` (two seeded environment ids each); delete both in `finally`.
- **Act:** GET `/api/v1/workflows`.
- **Assert:** 200 with `Alpha path`, `beta path`, `Standard Release` in that order, each with `steps`.
- **Mocked / real:** [F]. **Teardown:** delete the two created workflows (allowed: used by no workspace).

### Test: freshSystemWorkflowListIsOnlyStandardRelease
- **Spec scenario:** List workflows / No workflows exist
- **Arrange:** none.
- **Act:** GET `/api/v1/workflows`.
- **Assert:** 200, array of exactly one element, `Standard Release`.
- **Mocked / real:** [F]. **Teardown:** none.

### Test: deletingEveryClientWorkflowLeavesStandardRelease
- **Spec scenario:** List workflows / Deleting every other workflow leaves the seeded one
- **Arrange:** create two workflows; delete both through the API.
- **Act:** GET `/api/v1/workflows`.
- **Assert:** 200, one element `Standard Release` with ETag `"1"` retrieval (it was never touched).
- **Mocked / real:** [F]. **Teardown:** none beyond the test's own deletes.

### 8.13 `GlobalUpdateIT` [F] (new, one mutating test, own container)

### Test: globalKeepsItsNameWhileDescriptionAndWorkflowChange
- **Spec scenario:** Global's name is locked ... / Global keeps its name while other fields change
- **Arrange:** create workflow `Release path`; read Global's id and ETag `"1"`.
- **Act:** PUT Global with name `Global`, description `Shared by everyone`, `defaultWorkflowId` of `Release path`.
- **Assert:** 200; `name` `Global`; `description` `Shared by everyone`; `defaultWorkflow.name` `Release path`; `ETag` `"2"`. This is the only test that proves the guard trigger lets non-identity updates through on the seeded row and that `ck_workspaces_global_name` accepts the exact name.
- **Mocked / real:** [F]. **Teardown:** none; the class has no other test.

## 9. Design-derived pins (no spec scenario; each ties to a stated design decision)

These do not count toward the 86 and carry no scenario id. Each exists because the design makes a claim a scenario test cannot reach by itself. If implementation drops the design element, the pin is deleted with it.

| ID | Test | Level / file | Pins (design reference) |
| :-- | :-- | :-- | :-- |
| D01 | `globalIdIsTheFixedUuidAndOnlyThatIdIsGlobal` | unit / `WorkspaceRulesTest` | `GLOBAL_ID` equals the pinned literal; `isGlobal(random)` false; **the literal is a proposed value, update once implementation generates it** ("Global is a fixed UUID") |
| D02 | `reservedNameIsGlobalInAnyAsciiCaseOnly` | unit / `WorkspaceRulesTest` | `isReservedName`: `Global`, `GLOBAL`, `global` true; `Globals`, `Glo bal`, `Global ` , `null`-safe, and a Cyrillic-`о` lookalike false |
| D03 | `limitsAreFiveToThirtyFiveAndTwoHundredFiftyFive` | unit / `WorkspaceRulesTest` | five constants copied, deliberately independent of `WorkflowRules` |
| D04 | `namePatternAcceptsTheBoundaryExamples` and `namePatternRejectsTheBoundaryCounterexamples` | unit / `WorkspaceRulesTest` | parameterized, the regex alone, including `Dev  --  Prod` and trailing `\n` |
| D05 | `acceptsTheLimitsExactly` and the other `WorkspaceTest` rejection methods (no separate immutability test; the record holds no mutable collection) | unit / `WorkspaceTest` | mirrors `WorkflowTest` (limits accepted exactly, names/descriptions rejected, nulls, no leak of caller lists if any) |
| D06 | `versionIsNeverMappedToTheResponse` | unit-with-real-mapper / `WorkspaceMapperTest` | `unmappedTargetPolicy = ERROR`, version is a source-only property |
| D07 | `workflowInUseExceptionCopiesAndExposesTheNames` | unit / `WorkflowInUseExceptionTest` | immutable name list for the detail text |
| D08 | `foreignKeyRecogniserMatchesOnlyTheWorkspaceConstraint` | unit / `WorkspaceDefaultWorkflowForeignKeyTest` | true for SQLSTATE 23503 quoting `fk_workspaces_default_workflow`; false for 23503 on another constraint, 23505, 23001, null cause; `WorkflowStepForeignKey` still true/false as before (delegation to `ForeignKeyViolation`) |
| D09 | `deleteOfGlobalNeverIssuesADeleteStatement` | slice / `WorkspaceServiceSliceTest` | no `DELETE` for Global, with or without a matching tag (precedence table) |
| D10 | `workflowDeleteRepeatsWhenTheBlockingWorkspaceWentAway` | slice / `WorkflowDeleteSliceTest` | first delete fails with the FK, `namesUsingWorkflow` empty, second delete returns 1: 204 after exactly 2 attempts (`ReleasedDuringDelete`) |
| D11 | `otherIntegrityFailureOnWorkflowDeleteIsNotReportedAsInUse` | slice / `WorkflowDeleteSliceTest` | a different constraint gives 500 and never calls `namesUsingWorkflow` |
| D12 | `staleTagOnWorkflowDeleteNamesTheWorkflowResource` | slice / `WorkflowDeleteSliceTest` | mirrors the environment stale-tag detail |
| D13 | `joinedReadReturnsTheCurrentWorkflowName` | IT / `WorkspaceRepositoryIT` | `workspaces JOIN workflows` in one statement |
| D14 | `namesUsingWorkflowAreOrderedIgnoringCase` | IT / `WorkspaceRepositoryIT` | `ORDER BY lower(name COLLATE "C")` |
| D15 | `lockByIdReturnsNothingForAnUnknownWorkflowAndOneRowForAKnownOne` | IT / `WorkspaceRepositoryIT` | `FOR KEY SHARE` query |
| D16 | `freshMigrationSeedsGlobalPointingAtStandardRelease` (asserts the id) | IT / `WorkspaceMigrationIT` | the literal in core, SQL seed and CHECK agree |
| D17 | `databaseRefusesRowsThatBreakTheWorkspaceRules` | IT / `WorkspaceDatabaseRulesIT` | see 9.1 |
| D18 | `mixedWorkspaceAndWorkflowOperationsNeverReturnAServerError` | IT / `WorkspaceWorkflowCollisionIT` | smoke for the deadlock reasoning ("hundreds of mixed operations"); pending until run, proves no 5xx in the sampled interleavings only |

### 9.1 `WorkspaceDatabaseRulesIT` (D17) — raw SQL against the shared-fixture database

Separate test methods (not one blob), each asserting SQLSTATE **and** the constraint or trigger named in the message, as `WorkflowDatabaseRulesIT` does:

- `databaseRefusesNamesOutsideTheRules`: `abcd`, `Bad!name`, ` Release`, `Release ` -> 23514 `ck_workspaces_name`; a 36-character name -> 22001; a blank description -> 23514 `ck_workspaces_description`.
- `databaseRefusesAReservedNameOnAnotherRow`: `global`, `GLOBAL` with a random id -> 23514 `ck_workspaces_global_name`.
- `databaseRefusesGlobalUnderAnyOtherName`: insert with `GLOBAL_ID` and name `Everyone team`, and `global`, -> 23514.
- `databaseRefusesRenamingTheGlobalRow`: arrange inserts a Global row (test arranges its own, using `WorkspaceRules.GLOBAL_ID`, a workflow row and the exact name); `UPDATE ... SET name = 'Everyone team'` -> 23514.
- `triggerRefusesDeletingTheGlobalRow` and `triggerRefusesChangingTheGlobalId`: -> 23001, message naming the trigger function; `UPDATE description` on the same row **succeeds**.
- `databaseRefusesAMissingOrUnknownDefaultWorkflow`: NULL -> 23502; unknown id -> 23503 `fk_workspaces_default_workflow`.
- `databaseRefusesDeletingAWorkflowThatAWorkspaceUses`: `DELETE FROM workflows` -> 23503 `fk_workspaces_default_workflow` (NO ACTION, so 23503 and not 23001).
- `databaseRefusesTwoNamesEqualIgnoringCase`: -> 23505 `ux_workspaces_name_lower`.
- `truncateIsTheOnlyWayToResetAndBypassesTheTrigger`: `TRUNCATE workspaces, workflows, environments CASCADE` succeeds with a Global row present (the fixture's own precondition), and `DELETE FROM workspaces` of that row is refused.
- `databaseAcceptsARowThatMeetsTheRules`: positive control, as in the workflow IT.

Arrange/teardown: shared fixture; every test inserts the rows it needs (workflow, and Global where relevant) by SQL and relies on the fixture truncation.

## 10. Migration tests (`featurix-persistence`, `WorkspaceMigrationIT` — new)

Harness: real Liquibase on a Testcontainers `postgres:16-alpine`, via `LiquibaseTestSupport` extended with `migrateTo(container, changeSetCount)`, `rollback(container, count)` and `dropAll(container)`. One container per class; `@BeforeEach` runs `dropAll` so each test starts from an empty schema. No Spring context. Nothing mocked. `@Tag("integration")`. The first three changesets (001, 002, 003) are applied with `update(3)` to obtain the "pre-existing system" the precondition tests need; this count is inferred from the design's changeset table and must be re-checked against `db.changelog-master.yaml` when the change is built.

### Test: freshMigrationSeedsStandardReleaseWithFourOrderedSteps
- **Spec scenario:** none (supports workflows / Standard Release workflow exists from the start; the API-level proof is S01/S02)
- **Arrange:** full `update()` on an empty database.
- **Act:** read `workflows` and `workflow_steps` with JDBC.
- **Assert:** exactly one workflow named `Standard Release`, `version` 1, non-blank description of at most 255 characters, `created_at = updated_at` equal to the same fixed instant used for Global (never `now()`: pin the instant once chosen; **pending**); exactly four `workflow_steps` rows, positions 0 to 3, environment ids `01a2afa5-ac00-7000-9573-f3341b7b3b4e`, `...7001-a92d-4138eb8e064e`, `...7002-b05d-01cc00614e28`, `...7003-84c3-8b15867ab5b4` in that order. The workflow's own id is asserted to be a UUID of version 7 and is recorded as pinned forever once chosen.

### Test: freshMigrationSeedsGlobalPointingAtStandardRelease
- **Spec scenario:** none (supports workspaces / Global workspace exists from the start)
- **Arrange:** full `update()`.
- **Act:** read `workspaces`.
- **Assert:** exactly one row; `id` equals `WorkspaceRules.GLOBAL_ID` (D16); `name` is exactly `Global`; non-blank description, at most 255; `version` 1; `default_workflow_id` equals the seeded workflow's id; the same fixed timestamp.

### Test: workspacesTableHasTheDesignedShapeAndGuards
- **Spec scenario:** none (design "Table `workspaces`")
- **Arrange / Act:** query `information_schema.columns`, `pg_constraint`, `pg_indexes`, `pg_trigger`.
- **Assert:** columns, types, nullability and `version` default exactly as in the design's schema block; `fk_workspaces_default_workflow` is a foreign key to `workflows(id)` with `confdeltype = 'a'` (NO ACTION) and not deferrable; `ux_workspaces_name_lower`, `ix_workspaces_default_workflow`, `ck_workspaces_name`, `ck_workspaces_description`, `ck_workspaces_global_name` exist; `trg_workspaces_guard_global` is `BEFORE UPDATE OR DELETE FOR EACH ROW` and calls `guard_global_workspace()`.

### Test: changesetsRunInTheDocumentedOrderEachInItsOwnTransaction
- **Spec scenario:** none (design "Changelog `003-create-workspaces.yaml`")
- **Arrange / Act:** full `update()`; read `databasechangelog` ordered by `orderexecuted`.
- **Assert:** ids `004-create-workspaces`, `005-seed-standard-release-workflow`, `006-seed-global-workspace`, `007-guard-global-workspace` follow `003-create-workflows`, in that order (the trigger is last).

### Test: migrationHaltsWhenAWorkflowNamedStandardReleaseAlreadyExists
- **Spec scenario:** none (design "Pre-existing data")
- **Arrange:** `update(3)`; insert a user workflow whose name differs only by case (parameter rows `Standard Release`, `standard RELEASE`) with two steps.
- **Act:** run the remaining `update()`.
- **Assert:** a Liquibase exception (precondition failed with `onFail: HALT`) whose message tells the operator to rename the workflow; `databasechangelog` contains no `005`/`006`/`007` row; `workflows` still holds only the user's row, `workflow_steps` only its two steps, `workspaces` is empty (the migration changed nothing at or after 005); the user's workflow row is byte-identical.

### Test: migrationHaltsWhenASeededEnvironmentIsMissing
- **Spec scenario:** none (design "Pre-existing data")
- **Arrange:** `update(3)`; delete the `Production` environment by its fixed id.
- **Act:** run the remaining `update()`.
- **Assert:** halt with a message that says to restore the environment; no `Standard Release`, no steps, no Global, no `005+` rows.

### Test: migrationResumesAfterTheOperatorFixesTheData
- **Spec scenario:** none (design "Migration Plan" step 2)
- **Arrange:** the halted state from the first halt test; rename the conflicting workflow.
- **Act:** run `update()` again.
- **Assert:** completes; Global and the seeded `Standard Release` exist; the renamed user workflow survives.

### Test: renamedSeededEnvironmentDoesNotHaltTheMigration
- **Spec scenario:** none (design "A renamed environment is fine")
- **Arrange:** `update(3)`; rename `Dev` to `Development` by fixed id.
- **Act:** `update()`.
- **Assert:** completes; the seeded step 0 references `Dev`'s fixed id (the API would show the new name).

### Test: rollbackOfTheLastFourChangesetsRemovesOnlyWhatTheMigrationAdded
- **Spec scenario:** none (design "Rollback")
- **Arrange:** full `update()`; insert one user workflow (outside the seed).
- **Act:** `rollback(4)`.
- **Assert:** table `workspaces`, trigger `trg_workspaces_guard_global` and function `guard_global_workspace` no longer exist; `Standard Release` and its steps are gone; the four environments and the user workflow are untouched; no error from the trigger (006 is rolled back after 007 dropped it).

### Test: rollbackIsRefusedWhileAUserWorkspaceStillUsesStandardRelease
- **Spec scenario:** none (design "Rollback": "this fails if a user-created workspace still uses it")
- **Arrange:** full `update()`; insert a user workspace on `Standard Release`.
- **Act:** `rollback(4)`.
- **Assert:** a Liquibase exception caused by the FK (23503). Also assert the state reached: **expectation not verified, to confirm when run**: because each changeset is its own transaction, 007 and 006 (trigger dropped, Global deleted) are expected to be rolled back before 005 fails, leaving `workspaces` and `Standard Release` in place with the user workspace intact. The test records the state actually reached and fails if the user workspace or `Standard Release` is lost.

### Test: migrateAfterRollbackRestoresTheIdenticalSeed
- **Spec scenario:** none (idempotence of seed with fixed ids and timestamps)
- **Arrange:** full `update()`; snapshot seeded rows; `rollback(4)`.
- **Act:** `update()` again.
- **Assert:** the seeded workflow, steps and Global rows equal the snapshot field for field, including timestamps.

(`seededGlobalRowIdEqualsTheCoreConstant` is D16, asserted inside the Global seed test above.)

### 10.1 `WorkspaceRepositoryIT` (D13-D15)

Own container and migrated schema as `EnvironmentRepositoryIT` does, with `@SpringBootTest(classes = ...)` and `@BeforeEach` truncation through JDBC (section 12). Real repositories, real PostgreSQL, nothing mocked. Cases: the joined read returns `defaultWorkflow.name` as of the latest workflow rename; `namesUsingWorkflow` returns case-insensitive order; `lockById` returns empty for an unknown id.

## 11. Coverage-gap check

Every one of the 86 scenarios has an assertable test above; none was dropped. Limits of what the assertions can prove:

1. **Retry exhaustion (W61, S06) is asserted only against mocks.** Reproducing eleven consecutive lost races against real PostgreSQL is impractical; the test pins the count (11 attempts, each its own transaction) and the 409 shape, not that a real database would ever get there. The translation from a real 23503 to the names list is covered against real PostgreSQL by S13, S04, W64.
2. **Races (W14, W64, W65, W66, D18) are partly probabilistic.** The two forced orderings of W64/W65 and W53 are deterministic (held transactions, lock waits observed, no sleeps). The unforced rounds can miss an interleaving; they cannot prove deadlock freedom. D18 is a smoke test. The deadlock argument in `design.md` stays "reasoned, not measured" until these run.
3. **Startup halt is asserted at Liquibase level only.** "The application does not start while 005 halts" is not asserted through Spring Boot startup; the migration tests prove the halt and its message, not the process exit. Not made assertable without a startup-failure harness that does not exist in the repository.
4. **Rollback of a partially failing multi-changeset rollback** (`rollbackIsRefusedWhile...`) rests on an assumption about Liquibase per-changeset transactions that I could not verify without running it. Marked as such in the test.
5. **Unicode whitespace** (`isBlank()` vs `[:space:]`) is an accepted risk in `design.md` and deliberately not tested.
6. **Unauthenticated access (W69, W70)** asserts a status that is true today only because no authentication exists. It cannot fail until security is added; flagged as a regression guard.
7. **Rolling the application image back without the schema** (old code returning 500 on the seeded rows) is an operational note in the design; it has no scenario and no test.
8. **PostgreSQL `varchar` counts code points, Java counts UTF-16 units.** W19 pins the API rule; the database alone would accept the 128-emoji description. Not a gap in the scenario, recorded so nobody "fixes" the test.
9. **[F] class hygiene is a convention, not enforced.** A future test that mutates a seeded row in `SeededSystemIT` would break its siblings. Mitigated by Javadoc and by isolating the one mutating scenario (W33) in `GlobalUpdateIT`.
10. **e2e (Playwright) is not planned here.** The proposal includes an `e2e-test` artifact; I only listed `tests/e2e` (`workflows.spec.ts`, `environments.spec.ts`, `environments-in-use.spec.ts`, `support/featurix.ts`) and did not read them. They run against a running API that will now contain seeded `Standard Release` and `Global`; whether they assume an empty workflow list or deletable `Dev`/`Stage` is **unverified** and belongs to the e2e artifact.

No conflict with the existing specs was found, except the expected one the change itself declares: the workflows capability's starting state changes from "no workflows seeded" to "Standard Release seeded". The existing test `WorkflowCrudIT.listOnFreshSystemIsEmptyArray` still *passes* under the truncating fixture but its name now states the opposite of the modified spec (see section 12).

## 12. Knock-on changes to existing tests (exact files)

All under `server/`.

| File | Change | Why |
| :-- | :-- | :-- |
| `featurix-api/src/test/java/io/featurix/AbstractApiIT.java` | `clearAll()` becomes `TRUNCATE TABLE workspaces, workflows, environments CASCADE` run through a `ConnectionFactory` (move `execute(String)` up from `AbstractWorkflowIT`, or autowire `ConnectionFactory` here); drop the `workflowRepository.deleteAll()` / `repository.deleteAll()` calls; update the Javadoc ("an empty `environments` table" becomes "empty `workspaces`, `workflows`, `environments`; the seed is deliberately removed, see `SeededSystemIT`") | `deleteAll()` on `environments` now violates the FK from the seeded `Standard Release` steps, and `deleteAll()` on `workspaces` would be refused by the Global trigger; TRUNCATE bypasses the row trigger (design "Test fixtures") |
| `featurix-api/src/test/java/io/featurix/AbstractWorkflowIT.java` | lift/provide `execute`/`scalar` so `AbstractApiIT` can use them; no behavioural change | fixture ordering |
| `featurix-api/src/test/java/io/featurix/WorkflowUniquenessIT.java` (line 80 `workflowRepository.deleteAll().block()` inside the 20-round loop) | no change required (no workspaces exist there, so the delete is allowed); optional: replace by `clearAll()` for consistency | verified: it deletes only workflows it created |
| `featurix-api/src/test/java/io/featurix/EnvironmentDeleteCollisionIT.java` | none (calls `clearAll()` between phases, which now truncates) | confirm the held-transaction `finally` always closes, because TRUNCATE takes ACCESS EXCLUSIVE locks and would hang behind a leaked holder |
| `featurix-api/src/test/java/io/featurix/WorkflowCrudIT.java` | rename `listOnFreshSystemIsEmptyArray` to `listOfAnEmptyWorkflowsTableIsAnEmptyArray` with a comment that the seeded-system counterpart is `SeededSystemIT.freshSystemWorkflowListIsOnlyStandardRelease` | the modified spec scenario "No workflows exist" now says one element on a fresh system; the old name would assert the contrary of the spec |
| `featurix-api/src/test/java/io/featurix/WorkflowErrorIT.java` (line 35), `WorkflowUpdateIT.java` (line 80), `EnvironmentDeleteCollisionIT.java` (line 56) | none; these assert `[]` from `listWorkflows()` and stay valid **only because** `clearAll()` removes the seed | add a one-line comment in `AbstractApiIT.clearAll` recording this dependency |
| `featurix-api/src/test/java/io/featurix/EnvironmentDeleteIT.java` (line 40), `EnvironmentUpdateIT.java` (line 62), `EnvironmentReadIT`, `EnvironmentCreateConflictIT` | none for the same reason (environment list is empty after the TRUNCATE) | |
| `featurix-api/src/test/java/io/featurix/FreshSeedIT.java` | none; still asserts four environments. Leave it as the environment-seed test and do not merge it into `SeededSystemIT` | one more container per fresh class is the accepted cost |
| `featurix-api/src/test/java/io/featurix/workflow/WorkflowServiceSliceTest.java` | `setUp()`: add `@Mock WorkspaceService` and pass it to the new `WorkflowService` constructor; `malformedIfMatchOnDeleteOfUnknownWorkflowReturns412` adds `workspaceService` to `verifyNoInteractions` (S10) | `WorkflowService` now depends on `WorkspaceService.namesUsingWorkflow` |
| `featurix-api/src/test/java/io/featurix/environment/EnvironmentDeleteSliceTest.java`, `environment/service/EnvironmentServiceTest.java` | none (they mock `WorkflowService`, whose public API they use is unchanged) | confirm at compile time |
| `featurix-persistence/src/test/java/io/featurix/environment/EnvironmentRepositoryIT.java` (`cleanTable` calls `repository.deleteAll()`) | replace with a JDBC `TRUNCATE TABLE workspaces, workflows, environments CASCADE` helper in `LiquibaseTestSupport` | the migrated database now contains `Standard Release` whose steps reference the environments, so `deleteAll()` fails on the FK; its tests also count rows (`count()` equal to 1 or 2) and need the empty state |
| `featurix-persistence/src/test/java/io/featurix/environment/LiquibaseTestSupport.java` | make the class and methods `public`; add `migrateTo`, `rollback`, `dropAll`, `truncateAll` | new ITs live in `io.featurix.workspace`; it is currently package-private |
| `featurix-persistence/src/test/java/io/featurix/environment/PersistenceTestApplication.java` | verify whether `@EnableAutoConfiguration` in package `io.featurix.environment` scans repositories under `io.featurix.workspace`; if not, move it to `io.featurix` (or add `@EnableR2dbcRepositories`/`@EntityScan`) | I did not read how Spring Data scanning is configured in the module; **unverified** |
| `featurix-persistence/src/test/java/io/featurix/environment/LiquibaseMigrationIT.java` | none: its four environment assertions are unchanged by the new changesets | it must stay free of workspace assertions so the two classes cannot interfere (separate containers) |
| `featurix-core/src/test/java/io/featurix/core/environment/DomainExceptionsTest.java` | none; new exception coverage lives in the new core tests | I did not read its contents beyond its location |
| `tests/e2e/*.spec.ts` | out of scope for this artifact; see gap 10 | |

## 13. Self-check against the standards

- **Layering:** core tests import no Spring or persistence; persistence tests import no `featurix-api`; `WorkflowDeleteSliceTest` and `WorkspaceServiceSliceTest` sit in `featurix-api` and may use core and persistence (allowed direction). Packages are by feature (`workspace`, `workflow`), except the flat integration classes that follow the existing precedent.
- **No orphan test:** every case in sections 6-8 and 10 carries a scenario id (W01-W70, S01-S16); the pins D01-D18 and the migration tests are explicitly non-scenario and each cites its design decision. If a reviewer wants a strictly scenario-only suite, the pins and migration tests are the only candidates to drop, and the design's stated risks (schema migration with seeded data, a new cross-resource delete race) would then be unasserted.
- **No vacuous assertion:** the ones that could not fail today are named (W69, W70).
