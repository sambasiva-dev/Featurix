# Test Plan

One test case per spec scenario, in dependency order. 101 scenarios (93 in `specs/roles/spec.md`, 8 in `specs/environments/spec.md`), 101 scenario tests, plus a short list of design-derived pins (section 10) that map to no scenario and are labelled as such.

## 0. Provenance and honesty notes

- I could not run `openspec instructions test-plan --change role-api --json`: this subagent has no shell tool. I followed `openspec/schemas/sdlc-workflow/templates/test-plan.md` (one block per test: Spec scenario, Arrange, Act, Assert, Mocked / real, Teardown) and the rules of the sdet role.
- Nothing role-related exists yet. Every class marked **new** is unbuilt; classes marked **existing** were found on disk. `RoleService`, `RoleController`, `ResponsibilityController`, `RoleGrantWriter`, `Responsibility`, `Role`, `RoleRules` are planned in `design.md`, so constructor signatures here are provisional.
- No figure is measured. Concurrency expectations (no 5xx, no lock cycle) are reasoned in `design.md` and stay **pending** until the collision ITs run. The 413/4xx status for an oversize body is **unverified** (design says so).
- Field-error codes (`REQUIRED`, `INVALID_LENGTH`, `MAX_LENGTH`, `INVALID_FORMAT`, `UNKNOWN_PROPERTY`) are taken from the archived workspace plan's use of `FieldErrors`. The role spec only requires non-empty `code` and `message`; confirm the exact strings when `RoleRequest` is built.
- Read of `openspec/standards.md`: `## Structure and layering` (core imports no Spring or persistence; persistence imports no api and holds no business rules; api may call both) and the Testing bullets (unit tests mock collaborators and touch no infrastructure; integration tests use Testcontainers + real PostgreSQL and `@Tag("integration")`; contract tests use `WebTestClient`).
- Rules confirmed for this plan: the role `ETag` moves whenever the stored explicit grants change, even when `effectiveGrants` is unchanged; an identical repeat add or remove is a no-op that leaves `ETag` and `updatedAt` unchanged; last-Admin protection is out of scope (no test, no scenario); the eight responsibilities are fixed.

## 1. Harness decisions (narrowest harness that can assert the risk)

| Level | Code | Harness | Used for | Mirrors (existing) |
| :-- | :-- | :-- | :-- | :-- |
| unit | **U** | JUnit 5, no Spring, no mocks, real instances | pure rules in `featurix-core` (effective grants) | `WorkspaceTest`, `WorkflowTest` |
| contract | **C** | `WebTestClient.bindToController` over the **real** controller, Bean Validation, strict JSON codecs, `ApiExceptionHandler`, mapper; **service mocked** | routing, status codes, field errors, serialization, 405; rejection tests assert `verifyNoInteractions(roleService)` | `WorkspaceControllerContractTest` |
| slice | **S** | same host; **real** `RoleService`; repositories, `RoleGrantWriter`, `TransactionalOperator` (pass-through) and `Clock` replaced | error precedence, "no write issued", retry count, exception-to-problem mapping | `WorkspaceServiceSliceTest` |
| integration, shared fixture | **I** | `@Tag("integration")` Spring Boot, random port, Testcontainers `postgres:16-alpine`, nothing mocked; tables emptied around every test | CHECKs, unique index, cascade, locking, races, ETag round trips, 256 KB limit | `AbstractApiIT`, `AbstractWorkspaceIT` |
| integration, fresh seed | **F** | own container started by `PostgresSupport.start()`, never truncated, tests read the seed or leave nothing behind | seeded matrix 32/17/18/20/28/20, Admin refusals | `SeededSystemIT` |
| integration, seed-mutating | **M** | own container; `@BeforeEach` restores the seed (section 2) | scenarios that change a seeded role or environment | new |

A scenario needing the database (seeded counts, case-insensitive unique index, FK cascade, Admin trigger, race, rollback, request limit) is I/F/M; none is attempted with mocks.

**Mock-isolation rules**

- `Responsibility`, `Role`, `RoleGrant`, `RoleRules`, the exception types, `RoleMapperImpl`, and `ResponsibilityController` (no service, no storage): **no collaborator exists to substitute**. They are tested with real instances. A mock of any of them is a smell, not coverage. In particular the responsibilities contract tests mock nothing.
- Contract tests mock only `RoleService`. Slice tests mock only `RoleRepository`, `RoleGrantWriter`, `EnvironmentRepository`, `TransactionalOperator` and `Clock`; they never mock the controller, validator, codec, handler, mapper or core types.
- The transaction in a slice is a pass-through (`Mockito.mock(TransactionalOperator.class, inv -> inv.getArgument(0))`). Atomicity, locking and cascade are asserted only by I/F/M tests.
- Network boundaries: none (no outbound calls). The only external system is PostgreSQL, real in every I/F/M test.

**Defaults** (a case lists only deviations):

- **[U]** Real objects, no Spring. Teardown: none.
- **[C]** Contract host: `new RoleController(roleService, new RoleMapperImpl())` with `ApiExceptionHandler`, `LocalValidatorFactoryBean`, strict JSON codecs. Mocked: `RoleService`. Teardown: `validator.close()`.
- **[S]** Slice host: real `RoleService`, mocked collaborators above, `Clock.fixed(2026-12-29T12:00Z)`. Fixtures: `ADMIN_ID` role (version 1), `DEVELOPER` role, `ENV_DEV`. Teardown: `validator.close()`.
- **[I]** Class extends **new** `AbstractRoleIT` (extends `AbstractApiIT`). Real: application, PostgreSQL, Liquibase. Mocked: nothing. The fixture empties `roles, role_grants, workspaces, workflows, environments` around every test (section 2), so each test starts empty and creates what it needs through the real APIs. Helpers create environments named `Dev`, `Test`, `Stage`, `Production` and roles by API.
- **[F]** Fresh-seed class, own container, never truncated, never edits a seeded row; anything it creates it deletes by id in `finally`. Environment ids and names are read from `GET /api/v1/environments` at run time, never copied into the test.
- **[M]** Seed-mutating class, own container, seed restored before each test (section 2).

## 2. Fixture strategy

- `AbstractApiIT.clearAll()` becomes `TRUNCATE TABLE roles, workspaces, workflows, environments CASCADE` (the existing statement plus `roles`). `TRUNCATE` bypasses the row trigger on `roles`, so the protected Admin row can be cleared (same reasoning as `workspaces`). `role_grants` is emptied by the cascade through its two foreign keys. The seed is not re-created, so existing ITs that assert empty lists stay valid (they already depend on this for `workflows`).
- `[F]` scenarios start from "a freshly initialized system" and are asserted in `SeededRolesIT` (read-only or self-cleaning), because the seed is the thing under test and a second copy of the UUIDs in test code would test the copy.
- `[M]` scenarios mutate a seeded role or environment (`Tester` rename, `Business-Owner` delete, `Dev` rename, the `Admin` description). `SeededMutationIT` base class: own container; `@BeforeEach` runs `SeedReset.restore()`, which uses the Liquibase API (as `LiquibaseTestSupport.dropAll` and `migrate` do in persistence) to `dropAll` then `update` against the container's JDBC URL, restoring the pinned ids and timestamps exactly. **Unverified:** whether the application's pooled R2DBC connections tolerate the schema being dropped and recreated under them. Verify with the first M test. **Fallback if not:** one mutating test per class with `@DirtiesContext`, at the cost of about 13 containers. Do not paper over this by copying seed SQL into a helper.
- Rule for F classes (class Javadoc): adding a test that mutates a seeded row there is a defect; use M.

## 3. Files (all paths under `server/`)

| Module / kind | File | Status |
| :-- | :-- | :-- |
| core unit | `featurix-core/src/test/java/io/featurix/core/role/RoleTest.java` (B02-B04, pins D01-D03), `ResponsibilityTest.java`, `RoleRulesTest.java` (pins) | new |
| api contract | `featurix-api/src/test/java/io/featurix/role/RoleControllerContractTest.java`, `ResponsibilityControllerContractTest.java` | new |
| api slice | `featurix-api/src/test/java/io/featurix/role/RoleServiceSliceTest.java` | new |
| api mapper | `featurix-api/src/test/java/io/featurix/role/RoleMapperTest.java` | new (mirrors `WorkspaceMapperTest`) |
| persistence IT | `featurix-persistence/src/test/java/io/featurix/role/RoleMigrationIT.java`, `RoleRepositoryIT.java` | new |
| persistence unit | `featurix-persistence/src/test/java/io/featurix/role/RoleGrantForeignKeyTest.java` | new |
| api IT (shared) | `featurix-api/src/test/java/io/featurix/`: `AbstractRoleIT`, `RoleCreateIT`, `RoleReadIT`, `RoleUpdateIT`, `RoleDeleteIT`, `RoleUniquenessIT`, `RoleGrantIT`, `RoleConcurrencyIT`, `RoleEnvironmentCollisionIT`, `RoleErrorIT`, `RoleAnonymousAccessIT`, `RoleDatabaseRulesIT`, `EnvironmentGrantCascadeIT` | new |
| api IT (existing, retained) | `EnvironmentDeleteIT` | existing |
| api IT [F] | `SeededRolesIT` | new |
| api IT [M] | `SeededMutationIT` (base, abstract), `SeededRoleMutationIT`, `SeededEnvironmentMutationIT`, `SeededAdminMutationIT` | new |

Existing ITs sit flat in `io.featurix` so they can reach package-private `AbstractApiIT` and `PostgresSupport`; new ITs follow that precedent.

## 4. Traceability

Level legend: U unit, C contract, S slice, I shared-fixture IT, F fresh-seed IT, M seed-mutating IT.

### 4.1 `specs/roles/spec.md` (93)

| ID | Scenario | Test name | Level | File |
| :-- | :-- | :-- | :-- | :-- |
| R01 | The eight responsibilities are listed | `listsExactlyEightResponsibilitiesInOrderEachWithOnlyNameAndImplies` | C | ResponsibilityControllerContractTest |
| R02 | Implications are reported | `manageFlagImpliesEditThenViewAndManageWorkspaceImpliesViewWorkspace` | C | ResponsibilityControllerContractTest |
| R03 | Responsibilities cannot be written | `postToResponsibilitiesIs405ProblemAndListStillHasEight` | C | ResponsibilityControllerContractTest |
| B01 | Body properties | `roleBodiesHaveExactlySevenPropertiesAndNoVersion` | C | RoleControllerContractTest |
| B02 | Effective grants include implied grants | `loneManageFlagOnDevEffectsEditManageAndViewOnDev` | U | RoleTest |
| B03 | Implied grants do not duplicate explicit ones | `explicitEditFlagIsNotDuplicatedByManageFlag` | U | RoleTest |
| B04 | Implication stays within one environment | `impliedGrantsNeverLeaveTheEnvironmentOfTheirSource` | U | RoleTest |
| C01 | Create a role | `createReturns201WithEtagOneLocationAndSixteenDefaultGrants` | I | RoleCreateIT |
| C02 | A new role's effective grants equal its default grants | `newRolesEffectiveGrantsEqualItsSixteenDefaultGrants` | I | RoleCreateIT |
| C03 | Grants cannot be supplied on create | `grantsPropertyOnCreateIsRejectedWithAGrantsError` | C | RoleControllerContractTest |
| N01 | Boundary lengths are accepted | `nameLengthsThreeAndThirtyFiveAreStoredAsSent` | I | RoleCreateIT |
| N02 | Hyphens and digits are accepted | `hyphensAndDigitsInNameAreAccepted` | I | RoleCreateIT |
| N03 | Name that is too short is rejected | `nameOfTwoCharactersIsRejected` | C | RoleControllerContractTest |
| N04 | Name that is too long is rejected | `nameOfThirtySixCharactersIsRejected` | C | RoleControllerContractTest |
| N05 | Missing, null, or blank name is rejected | `missingNullOrBlankNameIsRejected` | C | RoleControllerContractTest |
| N06 | Disallowed characters are rejected | `disallowedNameCharactersAreRejected` | C | RoleControllerContractTest |
| N07 | Name is stored as submitted | `mixedCaseNameIsStoredExactlyAsSubmitted` | I | RoleCreateIT |
| U01 | Name differing only in case is rejected on create | `createWithNameDifferingOnlyInCaseReturns409` | I | RoleUniquenessIT |
| U02 | Creating a role named Admin in any case is rejected | `creatingAdminInAnyCaseReturns409AndOnlySeededAdminExists` | F | SeededRolesIT |
| U03 | Renaming to another role's name is rejected | `renameToAnotherRolesNameReturns409AndKeepsEverything` | I | RoleUniquenessIT |
| U04 | A role can change the case of its own name | `roleMayChangeTheCaseOfItsOwnName` | I | RoleUniquenessIT |
| U05 | Concurrent creation of one name | `concurrentCreatesOfCanaryAndCanaryYieldOne201AndOne409` | I | RoleUniquenessIT |
| D01 | Maximum length is accepted | `descriptionOfTwoHundredFiftyFiveCharactersIsStoredAsSent` | I | RoleCreateIT |
| D02 | Over-long description is rejected | `descriptionOfTwoHundredFiftySixCharactersIsRejected` | C | RoleControllerContractTest |
| D03 | Missing, null, or blank description is rejected | `missingNullOrBlankDescriptionIsRejected` | C | RoleControllerContractTest |
| S01 | A fresh system lists the six roles | `freshSystemListsSixRolesInNameOrderEachWithEtagOne` | F | SeededRolesIT |
| S02 | Seeded roles are retrievable by identifier | `developerIsRetrievableByTheIdFromTheList` | F | SeededRolesIT |
| G01 | Admin holds everything | `adminHoldsAllEightResponsibilitiesOnAllFourEnvironments` | F | SeededRolesIT |
| G02 | Developer can manage flags only in Dev | `developerHasSeventeenGrantsAndEighteenEffectiveGrants` | F | SeededRolesIT |
| G03 | Tester edits and approves in Test only | `testerHasEighteenGrants` | F | SeededRolesIT |
| G04 | Team-Lead edits and approves in Test and Stage | `teamLeadHasTwentyGrants` | F | SeededRolesIT |
| G05 | Manager manages everywhere | `managerHasTwentyEightGrantsAndThirtyTwoEffectiveGrants` | F | SeededRolesIT |
| G06 | Business-Owner edits and approves in Stage and Production | `businessOwnerHasTwentyGrants` | F | SeededRolesIT |
| G07 | Every seeded role can view everything | `everySeededRoleHoldsTheFourViewsOnAllFourEnvironments` | F | SeededRolesIT |
| G08 | No seeded role holds more than listed | `testerHoldsNoManageNoEditOutsideTestAndNoApproveOutsideTest` | F | SeededRolesIT |
| L01 | Roles are listed by name | `rolesAreListedByNameIgnoringCaseWithGrantsAndEffectiveGrants` | F | SeededRolesIT |
| L02 | Roles list stays six after a rejected create | `rejectedCreateLeavesTheSixSeededRolesListed` | F | SeededRolesIT |
| V01 | Retrieve an existing role | `retrieveReturnsBodyAndQuotedVersionEtag` | I | RoleReadIT |
| V02 | Unknown role | `retrieveOfUnknownRoleReturns404` | S | RoleServiceSliceTest |
| P01 | Update replaces name and description | `updateReplacesNameAndDescriptionAndMovesEtagToTwo` | I | RoleUpdateIT |
| P02 | Update leaves grants unchanged | `updateLeavesTheSixteenGrantsUnchanged` | I | RoleUpdateIT |
| P03 | A seeded role other than Admin can be renamed | `testerCanBeRenamedAndKeepsItsEighteenGrants` | M | SeededRoleMutationIT |
| P04 | A rejected update changes nothing | `rejectedUpdateChangesNothing` | I | RoleUpdateIT |
| P05 | Update of an unknown role | `updateOfUnknownRoleReturns404` | S | RoleServiceSliceTest |
| X01 | Delete an existing role | `deleteRemovesTheRoleAndItsGrants` | I | RoleDeleteIT |
| X02 | A seeded role other than Admin can be deleted | `businessOwnerCanBeDeletedLeavingFiveRoles` | M | SeededRoleMutationIT |
| X03 | Delete of an unknown role | `deleteOfUnknownRoleReturns404` | S | RoleServiceSliceTest |
| A01 | Delete Admin | `deleteOfAdminReturns409AndAdminIsUnchanged` | F | SeededRolesIT |
| A02 | Rename Admin | `renamingAdminToAdministratorReturns409AndAdminIsUnchanged` | F | SeededRolesIT |
| A03 | Changing only the case of Admin's name is refused | `changingOnlyTheCaseOfAdminsNameIsRefused` | S | RoleServiceSliceTest |
| A04 | Admin's description can change | `adminDescriptionCanChangeWhileTheNameStaysAdmin` | M | SeededAdminMutationIT |
| AG01 | Remove a grant from Admin | `removingAGrantFromAdminReturns409AndAdminKeepsThirtyTwoGrants` | F | SeededRolesIT |
| AG02 | Remove a grant Admin does not hold | `removingAGrantAdminDoesNotHoldIsStill409` | F | SeededRolesIT |
| AD01 | Add a grant | `addingANewGrantAddsItAndMovesEtagFromOneToTwo` | M | SeededRoleMutationIT |
| AD02 | Adding the same grant twice is idempotent | `addingTheSameGrantTwiceChangesNothingTheSecondTime` | M | SeededRoleMutationIT |
| AD03 | Adding an implied grant records it explicitly | `addingAnImpliedGrantRecordsItExplicitlyAndEffectiveGrantsStayEqual` | M | SeededRoleMutationIT |
| AD04 | Add to an unknown role | `addToUnknownRoleReturns404` | S | RoleServiceSliceTest |
| AD05 | Add an unknown responsibility | `addUnknownResponsibilityReturns404AndChangesNothing` | I | RoleGrantIT |
| AD06 | Responsibility names are case-sensitive | `lowerCaseResponsibilityNameReturns404AndChangesNothing` | I | RoleGrantIT |
| AD07 | Add on an unknown environment | `addOnUnknownEnvironmentReturns404AndChangesNothing` | I | RoleGrantIT |
| AD08 | Malformed identifier in the path | `malformedUuidInGrantPathReturns400` | C | RoleControllerContractTest |
| AD09 | Add a grant to Admin is accepted | `addingAHeldGrantToAdminIsA200NoOp` | F | SeededRolesIT |
| RM01 | Remove a grant | `removingManageFlagFromDeveloperLeavesSixteenDefaultViews` | M | SeededRoleMutationIT |
| RM02 | Removing a default view is allowed | `removingAViewGrantFromTesterIsAllowed` | M | SeededRoleMutationIT |
| RM03 | Removing the same grant twice is idempotent | `removingTheSameGrantTwiceChangesNothingTheSecondTime` | M | SeededRoleMutationIT |
| RM04 | Removing a manage grant keeps explicit implied grants | `removingManageFlagKeepsExplicitEditFlag` | I | RoleGrantIT |
| RM05 | Remove from an unknown role | `removeFromUnknownRoleReturns404` | S | RoleServiceSliceTest |
| RM06 | Remove an unknown responsibility | `removeUnknownResponsibilityReturns404AndChangesNothing` | I | RoleGrantIT |
| RM07 | Remove on an unknown environment | `removeOnUnknownEnvironmentReturns404` | S | RoleServiceSliceTest |
| EB01 | Renaming an environment keeps grants | `renamingSeededDevKeepsDeveloperGrantsOnTheSameEnvironmentId` | M | SeededEnvironmentMutationIT |
| EB02 | A rename does not change the role's version | `environmentRenameKeepsRoleEtagAndUpdatedAt` | I | RoleConcurrencyIT |
| EB03 | A new environment named Dev gets no seeded grants | `newEnvironmentNamedDevHoldsNoGrantsAndDeveloperStaysOnDevelopment` | M | SeededEnvironmentMutationIT |
| CC01 | Grant addition collides with environment deletion | `grantAddCollidingWithEnvironmentDeleteEndsIn204And200Or404` | I | RoleEnvironmentCollisionIT |
| CC02 | No grant is left pointing at a missing environment | `noGrantPointsAtAMissingEnvironmentAfterCollisions` | I | RoleEnvironmentCollisionIT |
| O01 | Matching If-Match | `matchingIfMatchUpdatesAndReturnsEtagTwo` | I | RoleConcurrencyIT |
| O02 | Stale If-Match on update | `staleIfMatchOnUpdateReturns412AndChangesNothing` | I | RoleConcurrencyIT |
| O03 | Stale If-Match on delete | `staleIfMatchOnDeleteReturns412AndKeepsRole` | I | RoleConcurrencyIT |
| O04 | Stale If-Match on grant addition | `staleIfMatchOnGrantAddReturns412AndChangesNothing` | I | RoleConcurrencyIT |
| O05 | Stale If-Match on grant removal | `staleIfMatchOnGrantRemoveReturns412AndChangesNothing` | I | RoleConcurrencyIT |
| O06 | Stale If-Match on Admin | `staleIfMatchOnAdminDeleteReturns412AndAdminRemains` | M | SeededAdminMutationIT |
| O07 | Retries are exhausted | `exhaustedUpdateRetriesReturn409ConcurrentUpdateConflict` | S | RoleServiceSliceTest |
| PR01 | Invalid body is reported before an unknown role | `invalidBodyIsReportedBeforeAnUnknownRoleOnUpdate` | C | RoleControllerContractTest |
| PR02 | Stale tag is reported before a locked Admin name | `staleTagIsReportedBeforeALockedAdminName` | S | RoleServiceSliceTest |
| PR03 | Locked Admin name is reported before a duplicate name | `lockedAdminNameIsReportedBeforeADuplicateName` | S | RoleServiceSliceTest |
| PR04 | Unknown role is reported before a stale tag on delete | `unknownRoleIsReportedBeforeAStaleTagOnDelete` | S | RoleServiceSliceTest |
| PR05 | Stale tag is reported before Admin protection on grant removal | `staleTagIsReportedBeforeAdminProtectionOnGrantRemoval` | S | RoleServiceSliceTest |
| Z01 | Oversized request body is rejected | `oversizedCreateBodyIsA4xxProblemAndStoresNothing` | I | RoleErrorIT |
| H01 | Unknown property is rejected | `unknownPropertyOnCreateIsRejected` | C | RoleControllerContractTest |
| H02 | Unreadable request is rejected | `unreadableRequestsAre400Problems` | C | RoleControllerContractTest |
| H03 | Not-found error has no internals | `notFoundProblemHasNoInternals` | S | RoleServiceSliceTest |
| UA01 | Read without credentials | `listWithoutCredentialsReturns200` | I | RoleAnonymousAccessIT |
| UA02 | Write without credentials | `createWithoutCredentialsReturns201` | I | RoleAnonymousAccessIT |
| UA03 | Roles do not restrict other APIs | `roleWithoutManageFlagCanDeleteAnUnusedEnvironmentAnonymously` | I | RoleAnonymousAccessIT |

### 4.2 `specs/environments/spec.md` (6)

| ID | Scenario | Test name | Level | File |
| :-- | :-- | :-- | :-- | :-- |
| E01 | Delete an existing environment | `deleteExistingEnvironmentReturns204AndSubsequentGetIs404` | I | EnvironmentDeleteIT (existing, retained as the regression check) |
| E02 | Delete of an unknown environment returns not found | `deleteUnknownEnvironmentReturns404ProblemDetails` | I | EnvironmentDeleteIT (existing, retained) |
| E03 | Delete removes the grants that refer to the environment | `deletingSandboxRemovesTestersViewFlagGrantAndKeepsItsEighteen` | M | SeededEnvironmentMutationIT |
| E04 | Delete keeps grants on other environments and the roles | `deletingSandboxKeepsTesterAndDeveloperWithEighteenAndSeventeenGrants` | M | SeededEnvironmentMutationIT |
| E05 | Cascade does not change role versions | `cascadeLeavesTestersEtagTwoAndUpdatedAtUnchanged` | M | SeededEnvironmentMutationIT |
| E06 | Deleting a seeded environment used by Standard Release is refused and keeps grants | `deleteOfSeededTestIsRefusedNamingStandardReleaseAndKeepsSeededGrants` | F | SeededRolesIT |
| E07 | Delete of an environment in use by a workflow still keeps its grants | `deleteOfEnvironmentInUseReturns409AndKeepsEveryGrant` | I | EnvironmentGrantCascadeIT |
| E08 | Delete with a stale If-Match keeps its grants | `deleteWithStaleIfMatchReturns412AndKeepsEveryGrant` | I | EnvironmentGrantCascadeIT |

Counts: unit 3, contract 15, slice 13, shared-fixture IT 34 new + 2 existing retained, fresh-seed IT 19, seed-mutating IT 15 = **101** (93 roles + 8 environments). The environments delta grew from 6 to 8 scenarios after the specs changed; the "Optimistic concurrency" requirement text now also says cascade and rename do not change the version, but its seven scenarios are unchanged. No scenario is dropped. Existing E01/E02 already pass today and stay mapped, not rewritten (their only change is the fixture truncation in section 13).

## 5. Unit tests (`featurix-core`) [U]

Real instances only; **no collaborator exists**, so no mocks, and a fabricated mock here is a smell. Build `Role` with fixed `UUID` environment ids and names `Dev`, `Production`, `Stage`, `Test`.

### Role (`RoleTest`)

### Test: loneManageFlagOnDevEffectsEditManageAndViewOnDev
- **Spec scenario:** roles / Role response body / Effective grants include implied grants
- **Arrange:** `Role` whose only explicit grant is `(Manage-Flag, Dev)`.
- **Act:** `role.grants()` and `role.effectiveGrants()`.
- **Assert:** `grants()` has size 1 equal to `(Manage-Flag, Dev)`; `effectiveGrants()` equals exactly `[(Edit-Flag, Dev), (Manage-Flag, Dev), (View-Flag, Dev)]` in that order (responsibility name ignoring case).
- **Mocked / real:** all real. **Teardown:** none.

### Test: explicitEditFlagIsNotDuplicatedByManageFlag
- **Spec scenario:** Role response body / Implied grants do not duplicate explicit ones
- **Arrange:** explicit `(Manage-Flag, Dev)` and `(Edit-Flag, Dev)`.
- **Act:** `effectiveGrants()`.
- **Assert:** equals `[(Edit-Flag, Dev), (Manage-Flag, Dev), (View-Flag, Dev)]`; the count of `(Edit-Flag, Dev)` is exactly 1 and the list size is 3.
- **Mocked / real:** real. **Teardown:** none.

### Test: impliedGrantsNeverLeaveTheEnvironmentOfTheirSource
- **Spec scenario:** Role response body / Implication stays within one environment
- **Arrange:** explicit `(Manage-Flag, Dev)` only; second case adds `(View-Flag, Test)`.
- **Act:** `effectiveGrants()`.
- **Assert:** first case: every element's environment id is Dev's, none is Test, Stage or Production. Second case: `Test` appears exactly once, as `(View-Flag, Test)`, not as `Edit-Flag` or `Manage-Flag`.
- **Mocked / real:** real. **Teardown:** none.

## 6. Contract tests [C]

### 6.1 `ResponsibilityControllerContractTest` (new). **No mock**: `ResponsibilityController` has no collaborator; host is `bindToController(new ResponsibilityController())` with `ApiExceptionHandler`.

### Test: listsExactlyEightResponsibilitiesInOrderEachWithOnlyNameAndImplies
- **Spec scenario:** roles / Responsibilities are a fixed read-only list / The eight responsibilities are listed
- **Arrange:** none.
- **Act:** `GET /api/v1/responsibilities`.
- **Assert:** 200 `application/json`; array length 8; `name` values in order `Approve-Propagation, Edit-Flag, Manage-Flag, Manage-Workspace, View-Environment, View-Flag, View-Workflow, View-Workspace`; every element's property names equal exactly `{name, implies}`.
- **Mocked / real:** nothing mocked. **Teardown:** none.

### Test: manageFlagImpliesEditThenViewAndManageWorkspaceImpliesViewWorkspace
- **Spec scenario:** Responsibility implications / Implications are reported
- **Arrange / Act:** as above.
- **Assert:** `Manage-Flag.implies == ["Edit-Flag","View-Flag"]` (order significant); `Manage-Workspace.implies == ["View-Workspace"]`; the other six `implies` are `[]` (an empty array, not absent or null).
- **Mocked / real:** nothing mocked. **Teardown:** none.

### Test: postToResponsibilitiesIs405ProblemAndListStillHasEight
- **Spec scenario:** Responsibilities are a fixed read-only list / Responsibilities cannot be written
- **Arrange:** none.
- **Act:** `POST /api/v1/responsibilities` body `{"name":"Delete-Flag"}`; then `GET`.
- **Assert:** POST is 405 `application/problem+json` with `status` 405, `Allow` containing `GET`; the GET returns 8 elements with no `Delete-Flag`. Risk: `bindToController` proves the handler mapping and `ApiExceptionHandler` rendering but not application-level config; the pin D09 repeats the 405 over the running application.
- **Mocked / real:** nothing mocked. **Teardown:** none.

### 6.2 `RoleControllerContractTest` (new)

Setup: `@BeforeEach` builds the host as in section 1; valid body `{"name":"Auditor","description":"Reads everything"}`. Helpers `post`, `put`, `assertFieldError(result, status, field, code)`. Rejection cases assert `verifyNoInteractions(roleService)`, which is the "no role is stored" half.

### Test: roleBodiesHaveExactlySevenPropertiesAndNoVersion
- **Spec scenario:** Role grant elements / Body properties
- **Arrange:** `roleService.create(..)` and `get(..)` return a `Role` at version 7 with one explicit grant `(Manage-Flag, Dev)`.
- **Act:** `POST /api/v1/roles`, then `GET /api/v1/roles/{id}`.
- **Assert:** both bodies' property names equal exactly `{id, name, description, grants, effectiveGrants, createdAt, updatedAt}`; every `grants` and `effectiveGrants` element has exactly `{responsibility, environment}` and `environment` has exactly `{id, name}`; `createdAt` and `updatedAt` parse as ISO-8601 UTC (`Z`); GET `ETag` is `"7"`, POST `Location` ends `/api/v1/roles/{id}`; no property named `version`.
- **Mocked / real:** [C]. **Teardown:** [C].

### Test: grantsPropertyOnCreateIsRejectedWithAGrantsError
- **Spec scenario:** Create a role / Grants cannot be supplied on create
- **Arrange:** valid body plus `"grants":[]`; second row `"effectiveGrants":[]`.
- **Act:** `POST /api/v1/roles` each.
- **Assert:** 400 `application/problem+json`; `errors` contains an entry with `field` `grants` (second row `effectiveGrants`), `code` `UNKNOWN_PROPERTY`; service untouched.
- **Mocked / real:** [C]. **Teardown:** [C].

### Test: nameOfTwoCharactersIsRejected
- **Spec scenario:** Role name rules / Name that is too short is rejected
- **Arrange / Act:** `POST` with name `ab`; also `PUT` with `ab`.
- **Assert:** 400; entry `field` `name`, `code` `INVALID_LENGTH`, non-blank `message`; service untouched.
- **Mocked / real:** [C]. **Teardown:** [C].

### Test: nameOfThirtySixCharactersIsRejected
- **Spec scenario:** Role name rules / Name that is too long is rejected
- **Arrange / Act:** `POST` and `PUT` with 36 letters.
- **Assert:** 400; `name`:`INVALID_LENGTH`; `message` contains `35` and not `36`; service untouched.
- **Mocked / real:** [C]. **Teardown:** [C].

### Test: missingNullOrBlankNameIsRejected
- **Spec scenario:** Role name rules / Missing, null, or blank name is rejected
- **Arrange / Act:** four bodies: `name` absent, `null`, `""`, `"   "`; `POST` each.
- **Assert:** each 400 with `errors` containing `field` `name`, non-blank `code` and `message` (absent/null: `REQUIRED`); service untouched.
- **Mocked / real:** [C]. **Teardown:** [C].

### Test: disallowedNameCharactersAreRejected
- **Spec scenario:** Role name rules / Disallowed characters are rejected
- **Arrange / Act:** rows `Team_Lead`, `Team Lead`, `Team.Lead`, `Équipe`, plus `abc\n` (trailing newline) and `abc\t`; `POST` each.
- **Assert:** each 400, `name`:`INVALID_FORMAT`; service untouched. The newline row guards `$` versus `\z` in the pattern.
- **Mocked / real:** [C]. **Teardown:** [C].

### Test: descriptionOfTwoHundredFiftySixCharactersIsRejected
- **Spec scenario:** Role description rules / Over-long description is rejected
- **Arrange / Act:** 256 `x`; `POST` and `PUT`.
- **Assert:** 400; `description`:`MAX_LENGTH`; message contains `255`, not `500`; service untouched.
- **Mocked / real:** [C]. **Teardown:** [C].

### Test: missingNullOrBlankDescriptionIsRejected
- **Spec scenario:** Role description rules / Missing, null, or blank description is rejected
- **Arrange / Act:** `description` absent, `null`, `""`, `"   "`; `POST` each.
- **Assert:** each 400 with entry `field` `description`, `code` `REQUIRED`; service untouched.
- **Mocked / real:** [C]. **Teardown:** [C].

### Test: malformedUuidInGrantPathReturns400
- **Spec scenario:** Add a grant to a role / Malformed identifier in the path
- **Arrange:** none beyond the host.
- **Act:** `PUT /api/v1/roles/not-a-uuid/grants/Edit-Flag/environments/{validUuid}`; `PUT /api/v1/roles/{validUuid}/grants/Edit-Flag/environments/not-a-uuid`; `DELETE` of each.
- **Assert:** all four 400 `application/problem+json` with `status` 400, `instance` equal to the request path, no stack trace; `verifyNoInteractions(roleService)` (binding as `UUID` fails before any service code, which is the first item of the removal precedence).
- **Mocked / real:** [C]. **Teardown:** [C].

### Test: invalidBodyIsReportedBeforeAnUnknownRoleOnUpdate
- **Spec scenario:** Role error precedence / Invalid body is reported before an unknown role
- **Arrange:** `PUT /api/v1/roles/{randomUuid}` body name `ab`.
- **Act:** the PUT.
- **Assert:** 400 with an entry for `name` and none that is a 404; `verifyNoInteractions(roleService)` (a 404 needs the service).
- **Mocked / real:** [C]. **Teardown:** [C].

### Test: unknownPropertyOnCreateIsRejected
- **Spec scenario:** Role error and malformed request handling / Unknown property is rejected
- **Arrange / Act:** valid body plus `"color":"blue"`; `POST`.
- **Assert:** 400; entry `color`:`UNKNOWN_PROPERTY`; service untouched.
- **Mocked / real:** [C]. **Teardown:** [C].

### Test: unreadableRequestsAre400Problems
- **Spec scenario:** Role error and malformed request handling / Unreadable request is rejected
- **Arrange / Act:** `POST` `{"name":` (malformed JSON); `POST` with `text/plain` body; `GET /api/v1/roles/not-a-uuid`.
- **Assert:** each 400 `application/problem+json`, `status` 400, `instance` equal to the path, non-blank `title` and `detail`, no `trace`/`stackTrace`, `detail` containing no `Exception` or `io.featurix`; the path case has an entry `roleId`:`INVALID_UUID` whose message does not say "workspace", "workflow" or "environment" (guards a copy-paste of another handler); service untouched.
- **Mocked / real:** [C]. **Teardown:** [C].

## 7. Slice tests [S] — `RoleServiceSliceTest` (new)

Setup: `new RoleService(roleRepository, roleGrantWriter, environmentRepository, transactionalOperator, Clock.fixed(NOW, UTC))` (provisional). Fixtures: `ADMIN` (id `RoleRules.ADMIN_ID`, name `Admin`, version 1), `DEVELOPER`, `ENV_DEV`. All cases: mocked repositories, writer, pass-through transaction, fixed clock; real service, controller, validator, handler, mapper. Teardown `validator.close()`.

### Test: retrieveOfUnknownRoleReturns404
- **Spec scenario:** Retrieve a role / Unknown role
- **Arrange:** `roleRepository.findJoinedById(UNKNOWN)` returns `Flux.empty()`.
- **Act:** `GET /api/v1/roles/{UNKNOWN}`.
- **Assert:** 404 `application/problem+json`, `status` 404, `instance` equals the path.
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: updateOfUnknownRoleReturns404
- **Spec scenario:** Update a role / Update of an unknown role
- **Arrange:** `findById(UNKNOWN)` returns `Mono.empty()`.
- **Act:** valid `PUT`.
- **Assert:** 404 `application/problem+json`; `save` never called.
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: deleteOfUnknownRoleReturns404
- **Spec scenario:** Delete a role / Delete of an unknown role
- **Arrange:** `removeById` returns `Mono.just(0L)`; `existsById` false.
- **Act:** `DELETE` with no `If-Match`.
- **Assert:** 404 `application/problem+json`.
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: changingOnlyTheCaseOfAdminsNameIsRefused
- **Spec scenario:** Admin cannot be renamed or deleted / Changing only the case of Admin's name is refused
- **Arrange:** `findById(ADMIN_ID)` returns Admin (version 1).
- **Act:** `PUT` Admin with name `ADMIN`, valid description.
- **Assert:** 409 `application/problem+json`; `detail` states that the name of Admin cannot be changed; `save` never called (so name and version cannot have changed). Also row `administrator` is 409 (exact match on `Admin` only).
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: addToUnknownRoleReturns404
- **Spec scenario:** Add a grant to a role / Add to an unknown role
- **Arrange:** `roleRepository.lockById(UNKNOWN)` returns `Mono.empty()`.
- **Act:** `PUT /api/v1/roles/{UNKNOWN}/grants/Edit-Flag/environments/{ENV_DEV}`.
- **Assert:** 404 `application/problem+json`; `environmentRepository.lockAllByIdIn` and `roleGrantWriter.insert` never called.
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: removeFromUnknownRoleReturns404
- **Spec scenario:** Remove a grant from a role / Remove from an unknown role
- **Arrange:** `lockById(UNKNOWN)` empty.
- **Act:** `DELETE` the grant path.
- **Assert:** 404; `roleGrantWriter.delete` never called.
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: removeOnUnknownEnvironmentReturns404
- **Spec scenario:** Remove a grant from a role / Remove on an unknown environment
- **Arrange:** `lockById(DEVELOPER_ID)` returns the role; `environmentRepository.existsById(UNKNOWN_ENV)` false.
- **Act:** `DELETE /api/v1/roles/{DEVELOPER_ID}/grants/Edit-Flag/environments/{UNKNOWN_ENV}`.
- **Assert:** 404 `application/problem+json` naming the environment resource; `roleGrantWriter.delete` never called.
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: exhaustedUpdateRetriesReturn409ConcurrentUpdateConflict
- **Spec scenario:** Role update retries are bounded / Retries are exhausted
- **Arrange:** `findById` returns Developer; `save` is a `Mono.defer` answer that counts subscriptions and errors with `OptimisticLockingFailureException` every time.
- **Act:** valid `PUT` with no `If-Match`.
- **Assert:** 409 `application/problem+json`, `title` `Concurrent update conflict`; save subscriptions == 11 (initial plus 10); `transactionalOperator.transactional` called 11 times (each attempt its own transaction); the response is not 200. Real-database exhaustion needs eleven consecutive lost races and is not reproducible (section 12).
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: staleTagIsReportedBeforeALockedAdminName
- **Spec scenario:** Role error precedence / Stale tag is reported before a locked Admin name
- **Arrange:** `findById(ADMIN_ID)` returns Admin at version 2.
- **Act:** `PUT` Admin name `Administrator` with `If-Match: "1"`.
- **Assert:** 412 (not 409); `save` never called.
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: lockedAdminNameIsReportedBeforeADuplicateName
- **Spec scenario:** Role error precedence / Locked Admin name is reported before a duplicate name
- **Arrange:** `findById(ADMIN_ID)` returns Admin; `save` would throw `DuplicateKeyException` if reached.
- **Act:** `PUT` Admin with name `Developer`, no `If-Match`.
- **Assert:** 409 whose `detail` states that the name of Admin cannot be changed (not a duplicate-name message); `save` never called, so the duplicate path cannot be the source of the 409.
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: unknownRoleIsReportedBeforeAStaleTagOnDelete
- **Spec scenario:** Role error precedence / Unknown role is reported before a stale tag on delete
- **Arrange:** `findById(UNKNOWN)` empty; `deleteByIdAndVersion` returns 0; `existsById` false.
- **Act:** `DELETE` with `If-Match: "1"`.
- **Assert:** 404 (not 412, not 409).
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: staleTagIsReportedBeforeAdminProtectionOnGrantRemoval
- **Spec scenario:** Role grant removal error precedence / Stale tag is reported before Admin protection on grant removal
- **Arrange:** `lockById(ADMIN_ID)` returns Admin at version 1; `existsById(ENV_DEV)` true.
- **Act:** `DELETE` the Admin grant `Manage-Flag` on Dev with `If-Match: "2"`.
- **Assert:** 412 (not 409); `roleGrantWriter.delete` and `save` never called.
- **Mocked / real:** [S]. **Teardown:** [S].

### Test: notFoundProblemHasNoInternals
- **Spec scenario:** Role error and malformed request handling / Not-found error has no internals
- **Arrange:** `findJoinedById(UNKNOWN)` empty.
- **Act:** `GET /api/v1/roles/{UNKNOWN}`.
- **Assert:** `status` 404, `instance` equals the request path, body has no `stackTrace` or `trace` property, `detail` is non-blank and contains neither `Exception` nor `io.featurix`.
- **Mocked / real:** [S]. **Teardown:** [S].

## 8. Integration tests, shared fixture [I]

`AbstractRoleIT` (**new**, extends `AbstractApiIT`) provides: `ROLES = "/api/v1/roles"`; `createRole(name, description)`, `getRole(id)`, `listRoles()`, `putRole(id, body, ifMatch...)`, `deleteRole(id, ifMatch...)`, `addGrant(roleId, responsibility, envId, ifMatch...)`, `removeGrant(...)`; `fourEnvironments()` creating `Dev`, `Test`, `Stage`, `Production` through the real API and returning name-to-id; `grantsOf(body)` returning a set of `responsibility@environmentName`; `awaitLockWaiters(int)` lifted from the existing collision ITs; and `scalar`/`execute`/`beginHeldTransaction` reused.

### 8.1 `RoleCreateIT`

### Test: createReturns201WithEtagOneLocationAndSixteenDefaultGrants
- **Spec scenario:** Create a role / Create a role
- **Arrange:** `fourEnvironments()`.
- **Act:** `POST` `{"name":"Auditor","description":"Reads everything"}`.
- **Assert:** 201; `ETag` `"1"`; `Location` ends `/api/v1/roles/{id}` and a GET of it returns the same body; `createdAt` equals `updatedAt`; `name` and `description` as submitted; `grants` has exactly 16 elements in order: each of `View-Environment, View-Flag, View-Workflow, View-Workspace` on `Dev, Production, Stage, Test` (responsibility ignoring case, then environment name); `SELECT count(*) FROM role_grants WHERE role_id = $1` is 16.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: newRolesEffectiveGrantsEqualItsSixteenDefaultGrants
- **Spec scenario:** A new role starts with default grants / A new role's effective grants equal its default grants
- **Arrange:** `fourEnvironments()`.
- **Act:** create a role.
- **Assert:** `effectiveGrants` has 16 elements and equals `grants` element for element in order (the views imply nothing).
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: nameLengthsThreeAndThirtyFiveAreStoredAsSent
- **Spec scenario:** Role name rules / Boundary lengths are accepted
- **Arrange:** names `abc` and `A1-` repeated plus padding to exactly 35 characters of letters, digits and hyphens (`Ab1-Cd2-...` ending in a letter).
- **Act:** `POST` each.
- **Assert:** both 201; response and a re-read return the name byte for byte; `SELECT name FROM roles` equals it. Proves Bean Validation and `ck_roles_name` agree at both boundaries.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: hyphensAndDigitsInNameAreAccepted
- **Spec scenario:** Role name rules / Hyphens and digits are accepted
- **Arrange:** none.
- **Act:** `POST` name `QA-Lead-2`.
- **Assert:** 201, `name` `QA-Lead-2`.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: mixedCaseNameIsStoredExactlyAsSubmitted
- **Spec scenario:** Role name rules / Name is stored as submitted
- **Arrange:** none.
- **Act:** `POST` name `qa-LEAD`.
- **Assert:** 201, `name` exactly `qa-LEAD`; `SELECT name FROM roles` is `qa-LEAD` (no lowercasing in the unique index leaks into the column).
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: descriptionOfTwoHundredFiftyFiveCharactersIsStoredAsSent
- **Spec scenario:** Role description rules / Maximum length is accepted
- **Arrange:** 255-character description.
- **Act:** `POST`.
- **Assert:** 201; returned and re-read `description` equal the input exactly (fits `varchar(255)`).
- **Mocked / real:** [I]. **Teardown:** [I].

### 8.2 `RoleReadIT`

### Test: retrieveReturnsBodyAndQuotedVersionEtag
- **Spec scenario:** Retrieve a role / Retrieve an existing role
- **Arrange:** create a role, update it once (version 2).
- **Act:** `GET` it.
- **Assert:** 200; exactly the seven properties; `id` is a UUID; `ETag` `"2"` (quoted decimal); `createdAt` not after `updatedAt`.
- **Mocked / real:** [I]. **Teardown:** [I].

### 8.3 `RoleUpdateIT`

### Test: updateReplacesNameAndDescriptionAndMovesEtagToTwo
- **Spec scenario:** Update a role / Update replaces name and description
- **Arrange:** role `Auditor` at `"1"`; capture `createdAt` and `updatedAt`.
- **Act:** `PUT` name `Reviewer`, description `Reviews flags`.
- **Assert:** 200; those values; `ETag` `"2"`; `createdAt` equals the captured value; `updatedAt` not earlier than the captured one; a GET returns the same body.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: updateLeavesTheSixteenGrantsUnchanged
- **Spec scenario:** Update a role / Update leaves grants unchanged
- **Arrange:** `fourEnvironments()`; role with its 16 default grants; capture `grants`.
- **Act:** `PUT` new name and description.
- **Assert:** 200; `grants` equals the captured 16 elements; `SELECT count(*) FROM role_grants WHERE role_id = $1` is 16.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: rejectedUpdateChangesNothing
- **Spec scenario:** Update a role / A rejected update changes nothing
- **Arrange:** role with default grants; capture the GET body and `ETag`.
- **Act:** `PUT` with a new description and a 2-character name.
- **Assert:** 400 with an `errors` entry for `name`; GET body (name, description, grants, `updatedAt`) and `ETag` equal the captured values.
- **Mocked / real:** [I]. **Teardown:** [I].

### 8.4 `RoleDeleteIT`

### Test: deleteRemovesTheRoleAndItsGrants
- **Spec scenario:** Delete a role / Delete an existing role
- **Arrange:** `fourEnvironments()`; role `Auditor` with 16 grants; a second role that keeps its grants.
- **Act:** `DELETE` `Auditor`.
- **Assert:** 204 with an empty body; `GET` returns 404 `application/problem+json`; `SELECT count(*) FROM role_grants WHERE role_id = <Auditor>` is 0 (FK cascade); the other role still has its 16 grants and four environments exist.
- **Mocked / real:** [I]. **Teardown:** [I].

### 8.5 `RoleUniquenessIT`

### Test: createWithNameDifferingOnlyInCaseReturns409
- **Spec scenario:** Role names are unique ignoring case / Name differing only in case is rejected on create
- **Arrange:** role `Developer`.
- **Act:** `POST` `DEVELOPER`.
- **Assert:** 409 `application/problem+json` with non-blank `detail`; `listRoles()` holds only `Developer`; `SELECT count(*) FROM roles` is 1.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: renameToAnotherRolesNameReturns409AndKeepsEverything
- **Spec scenario:** Role names are unique ignoring case / Renaming to another role's name is rejected
- **Arrange:** roles `Auditor` and `Reviewer`; capture `Reviewer`'s body and `ETag`.
- **Act:** `PUT` `Reviewer` with name `auditor` and a new description.
- **Assert:** 409; `Reviewer` GET body (name, description, grants) and `ETag` equal the captured values.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: roleMayChangeTheCaseOfItsOwnName
- **Spec scenario:** Role names are unique ignoring case / A role can change the case of its own name
- **Arrange:** role `Auditor` at `"1"`.
- **Act:** `PUT` name `AUDITOR`.
- **Assert:** 200; `name` `AUDITOR`; `ETag` `"2"` (the unique index does not collide with the row's own previous value).
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: concurrentCreatesOfCanaryAndCanaryYieldOne201AndOne409
- **Spec scenario:** Role names are unique ignoring case / Concurrent creation of one name
- **Arrange:** 20 rounds, each releasing two threads on a `CountDownLatch`.
- **Act:** concurrent `POST` `Canary` and `canary`.
- **Assert:** per round the sorted statuses equal `[201, 409]` and `SELECT count(*) FROM roles WHERE lower(name) = 'canary'` is 1; no status is 5xx; between rounds `clearAll()`. Probabilistic: it can miss a race, it cannot fail falsely (section 12).
- **Mocked / real:** [I]. **Teardown:** `clearAll()` per round.

### 8.6 `RoleGrantIT`

### Test: addUnknownResponsibilityReturns404AndChangesNothing
- **Spec scenario:** Add a grant to a role / Add an unknown responsibility
- **Arrange:** `fourEnvironments()`; role; capture GET body and `ETag`.
- **Act:** `PUT /api/v1/roles/{id}/grants/Delete-Flag/environments/{devId}`.
- **Assert:** 404 `application/problem+json`; GET `grants` and `ETag` equal the captured values; `role_grants` count for the role still 16.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: lowerCaseResponsibilityNameReturns404AndChangesNothing
- **Spec scenario:** Add a grant to a role / Responsibility names are case-sensitive
- **Arrange:** as above.
- **Act:** `PUT .../grants/manage-flag/environments/{devId}`; and `.../MANAGE-FLAG/...`.
- **Assert:** both 404 (not 400, not 200); `grants` equal the captured set; `ETag` unchanged.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: addOnUnknownEnvironmentReturns404AndChangesNothing
- **Spec scenario:** Add a grant to a role / Add on an unknown environment
- **Arrange:** a role; capture body and `ETag`; a random well-formed UUID matching no environment.
- **Act:** `PUT .../grants/Edit-Flag/environments/{randomUuid}`.
- **Assert:** 404 `application/problem+json`; `grants` and `ETag` unchanged; `SELECT count(*) FROM role_grants WHERE environment_id = $1` is 0 (no grant to a missing environment).
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: removeUnknownResponsibilityReturns404AndChangesNothing
- **Spec scenario:** Remove a grant from a role / Remove an unknown responsibility
- **Arrange:** role with default grants; capture body and `ETag`.
- **Act:** `DELETE .../grants/Delete-Flag/environments/{devId}`.
- **Assert:** 404; `grants` and `ETag` equal the captured values.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: removingManageFlagKeepsExplicitEditFlag
- **Spec scenario:** Removing a grant is idempotent and isolated / Removing a manage grant keeps explicit implied grants
- **Arrange:** role; `addGrant(Manage-Flag, Dev)` then `addGrant(Edit-Flag, Dev)`; ETag now `"3"`.
- **Act:** `removeGrant(Manage-Flag, Dev)`.
- **Assert:** 200; `grants` still contains `Edit-Flag` on `Dev` and no `Manage-Flag` on `Dev`; `effectiveGrants` still contains `Edit-Flag` on `Dev` and no `View-Flag` loss (the default `View-Flag` on `Dev` remains); `ETag` `"4"`.
- **Mocked / real:** [I]. **Teardown:** [I].

### 8.7 `RoleConcurrencyIT`

### Test: matchingIfMatchUpdatesAndReturnsEtagTwo
- **Spec scenario:** Role optimistic concurrency / Matching If-Match
- **Arrange:** role at `"1"`.
- **Act:** `PUT` with `If-Match: "1"`.
- **Assert:** 200; `ETag` `"2"`.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: staleIfMatchOnUpdateReturns412AndChangesNothing
- **Spec scenario:** Role optimistic concurrency / Stale If-Match on update
- **Arrange:** role updated once (`"2"`); capture name, description, grants.
- **Act:** `PUT` changed values with `If-Match: "1"`.
- **Assert:** 412 `application/problem+json`; GET name, description, grants equal the captured values; `ETag` `"2"`.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: staleIfMatchOnDeleteReturns412AndKeepsRole
- **Spec scenario:** Role optimistic concurrency / Stale If-Match on delete
- **Arrange:** role at `"2"`.
- **Act:** `DELETE` with `If-Match: "1"`.
- **Assert:** 412; GET returns 200 with `ETag` `"2"`.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: staleIfMatchOnGrantAddReturns412AndChangesNothing
- **Spec scenario:** Role optimistic concurrency / Stale If-Match on grant addition
- **Arrange:** `fourEnvironments()`; role at `"2"`; capture `grants`.
- **Act:** `addGrant(Edit-Flag, Dev)` with `If-Match: "1"`.
- **Assert:** 412 (not 200, not 404); `grants` equal the captured set; `ETag` `"2"`; `role_grants` row count unchanged.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: staleIfMatchOnGrantRemoveReturns412AndChangesNothing
- **Spec scenario:** Role optimistic concurrency / Stale If-Match on grant removal
- **Arrange:** role at `"2"` holding `View-Flag` on `Dev`; capture `grants`.
- **Act:** `removeGrant(View-Flag, Dev)` with `If-Match: "1"`.
- **Assert:** 412; `grants` equal the captured set (the view is still present); `ETag` `"2"`.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: environmentRenameKeepsRoleEtagAndUpdatedAt
- **Spec scenario:** Grants are bound to the environment identifier / A rename does not change the role's version
- **Arrange:** `fourEnvironments()`; role at `"1"`; capture `updatedAt` and `grants`.
- **Act:** `PUT /api/v1/environments/{devId}` renaming `Dev` to `Development`; GET the role.
- **Assert:** `ETag` `"1"`; `updatedAt` equals the captured value; `SELECT version FROM roles` is 1 (nothing written to the role row); the four `Dev` grants now show `environment.name` `Development` with the unchanged `environment.id`.
- **Mocked / real:** [I]. **Teardown:** [I].

### 8.8 `RoleEnvironmentCollisionIT`

Mirrors `EnvironmentDeleteCollisionIT`: forced orderings with held transactions and lock waits observed in `pg_stat_activity` (never sleeps), then unforced rounds, with `clearAll()` between phases. A held transaction is a second real connection, closed in `finally` (a leaked holder would hang `TRUNCATE`).

### Test: grantAddCollidingWithEnvironmentDeleteEndsIn204And200Or404
- **Spec scenario:** Role changes are safe against concurrent environment deletion / Grant addition collides with environment deletion
- **Arrange:** (a) delete-first: environment `Collide A` used by no workflow, a role; a held transaction runs `DELETE FROM environments WHERE id = A` (uncommitted). (b) add-first: environment `Collide B`; a held transaction runs `SELECT 1 FROM environments WHERE id = B FOR KEY SHARE`, so a delete of B must wait but the add's own `KEY SHARE` does not. (c) 20 unforced rounds with a start latch, new environment and role per round.
- **Act:** (a) async `addGrant(Edit-Flag, A)`; `awaitLockWaiters(1)`; commit holder. (b) async `addGrant(Edit-Flag, B)`; wait for its response; async `DELETE B`; `awaitLockWaiters(1)`; roll back the holder. (c) release an add and a delete together.
- **Assert:** (a) add 404 `application/problem+json`, A is 404, `role_grants` has no row for A. (b) add returns 200 containing the grant, then the delete returns 204, `SELECT count(*) FROM role_grants WHERE environment_id = B` is 0. (c) every round is (add 200, delete 204) or (add 404, delete 204); no status >= 500 anywhere; the end state has zero grants on the deleted environment. Outcomes are reasoned in `design.md` and **pending** until run.
- **Mocked / real:** [I], real PostgreSQL locks only. **Teardown:** holder closed in `finally`; `clearAll()` between phases.

### Test: noGrantPointsAtAMissingEnvironmentAfterCollisions
- **Spec scenario:** Role changes are safe against concurrent environment deletion / No grant is left pointing at a missing environment
- **Arrange:** after each phase of the test above (shared helper `assertNoDanglingGrants()`), plus a dedicated 20-round loop of create-role, add-grant and delete-environment races on three environments.
- **Act:** `listRoles()`; collect every `environment.id` from every `grants` and `effectiveGrants`; `GET /api/v1/environments/{id}` for each.
- **Assert:** every GET is 200 and its `name` equals the `environment.name` shown in the role; additionally `scalar("SELECT count(*) FROM role_grants g LEFT JOIN environments e ON e.id = g.environment_id WHERE e.id IS NULL")` is 0 (a query the API cannot answer because its read is a join and could hide a dangling row).
- **Mocked / real:** [I]. **Teardown:** [I].

### 8.9 `RoleErrorIT`

### Test: oversizedCreateBodyIsA4xxProblemAndStoresNothing
- **Spec scenario:** Role request size limit / Oversized request body is rejected
- **Arrange:** create body with a 300 000-character description (larger than 256 KB); capture `SELECT count(*) FROM roles`.
- **Act:** `POST /api/v1/roles`.
- **Assert:** status is in 400-499 and `Content-Type` is `application/problem+json`, never 5xx; the row count is unchanged. Integration-only because the limit is the global codec setting `spring.codec.max-in-memory-size`, which a controller-bound host does not load. **Unverified:** the exact status (413 expected) and whether the framework's limit exception reaches the handler; if it returns 500 the task adds a 413 mapping and this test fails first, as intended.
- **Mocked / real:** [I]. **Teardown:** [I].

### 8.10 `RoleAnonymousAccessIT`

These three can only fail once authentication is introduced; they are regression guards for the stated contract, not defect finders today.

### Test: listWithoutCredentialsReturns200
- **Spec scenario:** Unauthenticated access to the Role API / Read without credentials
- **Arrange:** none; no `Authorization` header.
- **Act:** `GET /api/v1/roles`.
- **Assert:** 200, not 401 or 403.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: createWithoutCredentialsReturns201
- **Spec scenario:** Unauthenticated access / Write without credentials
- **Arrange:** none; no `Authorization` header.
- **Act:** `POST` a valid role.
- **Assert:** 201, not 401 or 403.
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: roleWithoutManageFlagCanDeleteAnUnusedEnvironmentAnonymously
- **Spec scenario:** Unauthenticated access / Roles do not restrict other APIs
- **Arrange:** an environment used by no workflow; a role `Reader` holding only default views (no `Manage-Flag`).
- **Act:** `DELETE` the environment with no `Authorization` header.
- **Assert:** 204, not 401 or 403; the role `Reader` still exists (the cascade removed only its grants on that environment).
- **Mocked / real:** [I]. **Teardown:** [I].

### 8.11 `EnvironmentGrantCascadeIT` (environments delta, shared fixture)

The cascade-success scenarios (E03-E05) name the seeded `Tester` and `Developer` and so live in `SeededEnvironmentMutationIT` (9.2.2). The refusal paths below need no seeded role and stay in the shared fixture.

### Test: deleteOfEnvironmentInUseReturns409AndKeepsEveryGrant
- **Spec scenario:** environments / Delete of an environment in use by a workflow still keeps its grants
- **Arrange:** environments `Dev`, `Stage`; workflow `Release path` with steps on both; two roles holding grants on `Stage`; capture every role body.
- **Act:** `DELETE` `Stage`.
- **Assert:** 409 `application/problem+json` whose `detail` contains `Release path`; every role body equals its captured body (grants on `Stage` intact, `ETag`s unchanged); `SELECT count(*) FROM role_grants WHERE environment_id = <Stage>` equals the captured count (the cascade did not fire because the statement aborted).
- **Mocked / real:** [I]. **Teardown:** [I].

### Test: deleteWithStaleIfMatchReturns412AndKeepsEveryGrant
- **Spec scenario:** environments / Delete with a stale If-Match keeps its grants
- **Arrange:** environment `Dev` renamed once (`ETag` `"2"`); two roles with grants on it; capture the grant count.
- **Act:** `DELETE` with `If-Match: "1"`.
- **Assert:** 412; the environment still exists with `"2"`; the grant count for it is unchanged; each role body equals its capture.
- **Mocked / real:** [I]. **Teardown:** [I].

### 8.12 Existing, retained: `EnvironmentDeleteIT`

E01 `deleteExistingEnvironmentReturns204AndSubsequentGetIs404` and E02 `deleteUnknownEnvironmentReturns404ProblemDetails` are existing tests, retained unchanged as the regression check the proposal demands. The existing `deleteWithMatchingIfMatchReturns204AndRemovesEnvironment` and `deleteWithStaleIfMatchReturns412AndKeepsRow` also stay; E08 adds the grants dimension to the stale case, and `EnvironmentInUseIT` (existing) already covers the workflow-in-use 409 without grants.

## 9. Integration tests, fresh seed and seed-mutating

### 9.1 `SeededRolesIT` [F] (new)

Setup: `@SpringBootTest(RANDOM_PORT)`, `@Tag("integration")`, own container via `PostgresSupport.start()`, `@AfterAll` stop, `WebTestClient` per test. Environment ids come from `GET /api/v1/environments` at run time. Helper `grantSet(role)` returns `responsibility@environmentName` pairs; helper `views` is the four default views. Class Javadoc states the F rule (section 2).

### Test: freshSystemListsSixRolesInNameOrderEachWithEtagOne
- **Spec scenario:** Seeded roles exist from the start / A fresh system lists the six roles
- **Arrange:** none.
- **Act:** `GET /api/v1/roles`; `GET` each element by id.
- **Assert:** 200; array length 6; names in order `Admin, Business-Owner, Developer, Manager, Team-Lead, Tester`; every retrieval has `ETag` `"1"`, non-blank `description` of at most 255 characters, `createdAt` and `updatedAt` ISO-8601 UTC; every element has exactly the seven properties.
- **Mocked / real:** [F]. **Teardown:** none.

### Test: developerIsRetrievableByTheIdFromTheList
- **Spec scenario:** Seeded roles exist from the start / Seeded roles are retrievable by identifier
- **Arrange:** the `Developer` id from the list.
- **Act:** `GET` it twice.
- **Assert:** 200; `name` `Developer`; non-blank `description`; the `id` is identical across both retrievals and across the list.
- **Mocked / real:** [F]. **Teardown:** none.

### Test: adminHoldsAllEightResponsibilitiesOnAllFourEnvironments
- **Spec scenario:** Seeded role grants / Admin holds everything
- **Arrange:** the four environments by name.
- **Act:** `GET` `Admin`.
- **Assert:** `grants` size exactly 32; the set of `responsibility@environment` equals the cross product of the eight names and `Dev, Test, Stage, Production`; `effectiveGrants` also 32 (all implications already explicit).
- **Mocked / real:** [F]. **Teardown:** none.

### Test: developerHasSeventeenGrantsAndEighteenEffectiveGrants
- **Spec scenario:** Seeded role grants / Developer can manage flags only in Dev
- **Arrange / Act:** `GET` `Developer`.
- **Assert:** `grants` size 17 and equals the 16 default views plus `Manage-Flag@Dev`; `effectiveGrants` size 18 equals those 17 plus `Edit-Flag@Dev`.
- **Mocked / real:** [F]. **Teardown:** none.

### Test: testerHasEighteenGrants
- **Spec scenario:** Seeded Tester and Team-Lead grants / Tester edits and approves in Test only
- **Arrange / Act:** `GET` `Tester`.
- **Assert:** `grants` size 18 and equals the 16 default views plus `Edit-Flag@Test` and `Approve-Propagation@Test`.
- **Mocked / real:** [F]. **Teardown:** none.

### Test: teamLeadHasTwentyGrants
- **Spec scenario:** Seeded Tester and Team-Lead grants / Team-Lead edits and approves in Test and Stage
- **Arrange / Act:** `GET` `Team-Lead`.
- **Assert:** `grants` size 20 equals the 16 views plus `Edit-Flag` and `Approve-Propagation` on each of `Test` and `Stage`.
- **Mocked / real:** [F]. **Teardown:** none.

### Test: managerHasTwentyEightGrantsAndThirtyTwoEffectiveGrants
- **Spec scenario:** Seeded Manager and Business-Owner grants / Manager manages everywhere
- **Arrange / Act:** `GET` `Manager`.
- **Assert:** `grants` size 28 equals the 16 views plus `Manage-Flag`, `Manage-Workspace`, `Approve-Propagation` on all four environments; `effectiveGrants` size 32 equals those 28 plus `Edit-Flag` on all four.
- **Mocked / real:** [F]. **Teardown:** none.

### Test: businessOwnerHasTwentyGrants
- **Spec scenario:** Seeded Manager and Business-Owner grants / Business-Owner edits and approves in Stage and Production
- **Arrange / Act:** `GET` `Business-Owner`.
- **Assert:** `grants` size 20 equals the 16 views plus `Edit-Flag` and `Approve-Propagation` on each of `Stage` and `Production`.
- **Mocked / real:** [F]. **Teardown:** none.

### Test: everySeededRoleHoldsTheFourViewsOnAllFourEnvironments
- **Spec scenario:** Seeded role grants / Every seeded role can view everything
- **Arrange / Act:** `GET` each of the six roles.
- **Assert:** for each, `grants` contains all 16 `{View-Environment, View-Flag, View-Workflow, View-Workspace}@{Dev, Test, Stage, Production}`; the sum of `grants` sizes across the six roles is 32+17+18+20+28+20 = 135.
- **Mocked / real:** [F]. **Teardown:** none.

### Test: testerHoldsNoManageNoEditOutsideTestAndNoApproveOutsideTest
- **Spec scenario:** Seeded role grants / No seeded role holds more than listed
- **Arrange / Act:** `GET` `Tester`.
- **Assert:** `grants` contains no `Manage-Flag`, no `Manage-Workspace`, no `Edit-Flag` on `Dev`, `Stage` or `Production`, and no `Approve-Propagation` outside `Test`. Overlaps G03's exact-set check by design: this states the negatives the spec names, and would only add information if G03 were weakened to a size check.
- **Mocked / real:** [F]. **Teardown:** none.

### Test: rolesAreListedByNameIgnoringCaseWithGrantsAndEffectiveGrants
- **Spec scenario:** List roles / Roles are listed by name
- **Arrange:** create `auditor`.
- **Act:** `GET /api/v1/roles`.
- **Assert:** 200; names in order `Admin, auditor, Business-Owner, Developer, Manager, Team-Lead, Tester` (a binary sort would put `auditor` last); every element has non-empty `grants` and `effectiveGrants`; `auditor` has 16 of each.
- **Mocked / real:** [F]. **Teardown:** `DELETE` `auditor` by id in `finally`; seeded rows untouched.

### Test: rejectedCreateLeavesTheSixSeededRolesListed
- **Spec scenario:** List roles / Roles list stays six after a rejected create
- **Arrange:** capture the list body.
- **Act:** `POST` name `ab`; list again.
- **Assert:** POST 400; list body equals the captured body (six roles).
- **Mocked / real:** [F]. **Teardown:** none.

### Test: creatingAdminInAnyCaseReturns409AndOnlySeededAdminExists
- **Spec scenario:** Role names are unique ignoring case / Creating a role named Admin in any case is rejected
- **Arrange:** capture the list body.
- **Act:** `POST` names `admin`, `ADMIN`, `aDmIn`.
- **Assert:** each 409 `application/problem+json`; the list equals the captured body (one `Admin`, six roles).
- **Mocked / real:** [F]. **Teardown:** none (all refused).

### Test: deleteOfAdminReturns409AndAdminIsUnchanged
- **Spec scenario:** Admin cannot be renamed or deleted / Delete Admin
- **Arrange:** capture Admin's body and `ETag`.
- **Act:** `DELETE` Admin with no `If-Match`.
- **Assert:** 409 `application/problem+json` (not 500: the trigger's 23001 would surface as 500, so 409 proves the service decided first); `detail` states Admin cannot be deleted; GET equals the captured body and `"1"`; 32 grants.
- **Mocked / real:** [F]. **Teardown:** none.

### Test: renamingAdminToAdministratorReturns409AndAdminIsUnchanged
- **Spec scenario:** Admin cannot be renamed or deleted / Rename Admin
- **Arrange:** capture Admin's body and `ETag`.
- **Act:** `PUT` name `Administrator`, description `Changed`.
- **Assert:** 409; `detail` states the name of Admin cannot be changed; GET equals the captured body (name, description, grants) and `"1"`.
- **Mocked / real:** [F]. **Teardown:** none.

### Test: removingAGrantFromAdminReturns409AndAdminKeepsThirtyTwoGrants
- **Spec scenario:** Admin cannot lose grants / Remove a grant from Admin
- **Arrange:** capture Admin's body and `ETag`; `Dev` id.
- **Act:** `DELETE .../grants/Manage-Flag/environments/{devId}` on Admin.
- **Assert:** 409 `application/problem+json`, `detail` states Admin cannot lose grants; GET `grants` size 32 equal to the capture; `ETag` `"1"`.
- **Mocked / real:** [F]. **Teardown:** none.

### Test: removingAGrantAdminDoesNotHoldIsStill409
- **Spec scenario:** Admin cannot lose grants / Remove a grant Admin does not hold
- **Arrange:** create environment `Sandbox` (Admin holds nothing on it).
- **Act:** `DELETE .../grants/View-Flag/environments/{sandboxId}` on Admin.
- **Assert:** 409 (not 200); Admin's `ETag` still `"1"`.
- **Mocked / real:** [F]. **Teardown:** `DELETE` `Sandbox` in `finally`.

### Test: addingAHeldGrantToAdminIsA200NoOp
- **Spec scenario:** Adding an existing grant is idempotent / Add a grant to Admin is accepted
- **Arrange:** capture Admin's body, `ETag`, `updatedAt`.
- **Act:** `PUT .../grants/Manage-Flag/environments/{devId}` on Admin.
- **Assert:** 200; the body equals the capture; `ETag` `"1"`; `updatedAt` unchanged (a no-op, so the F class stays unmutated).
- **Mocked / real:** [F]. **Teardown:** none.

### Test: deleteOfSeededTestIsRefusedNamingStandardReleaseAndKeepsSeededGrants
- **Spec scenario:** environments / Deleting a seeded environment used by Standard Release is refused and keeps grants
- **Arrange:** `Test` id from `GET /api/v1/environments`; capture all six role bodies and `ETag`s, and `SELECT count(*) FROM role_grants` (135).
- **Act:** `DELETE /api/v1/environments/{testId}` with no `If-Match`.
- **Assert:** 409 `application/problem+json` whose `detail` contains `Standard Release`; `GET` `Test` is 200; every role body equals its capture (`Tester` still 18 grants including `Edit-Flag@Test`); every `ETag` is `"1"`; `role_grants` count is still 135 (the cascade did not fire because the whole statement aborted on `fk_workflow_steps_environment`). Non-mutating, so it belongs in the F class.
- **Mocked / real:** [F]. **Teardown:** none.

### 9.2 `SeededMutationIT` (abstract base) and its three subclasses [M]

Base: `@SpringBootTest`, `@Tag("integration")`, own container, `@BeforeEach SeedReset.restore()` (section 2), same helpers as `SeededRolesIT`. Each test starts on a freshly restored seed, so tests are independent and order does not matter.

### 9.2.1 `SeededRoleMutationIT`

### Test: testerCanBeRenamedAndKeepsItsEighteenGrants
- **Spec scenario:** Update a role / A seeded role other than Admin can be renamed
- **Arrange:** `Tester` id; capture its 18 grants.
- **Act:** `PUT` name `QA-Engineer`, description `Quality assurance`.
- **Assert:** 200; `name` `QA-Engineer`; `grants` equal the captured 18; `ETag` `"2"`.
- **Mocked / real:** [M]. **Teardown:** seed restored by the next `@BeforeEach`.

### Test: businessOwnerCanBeDeletedLeavingFiveRoles
- **Spec scenario:** Delete a role / A seeded role other than Admin can be deleted
- **Arrange:** `Business-Owner` id.
- **Act:** `DELETE` it; list roles.
- **Assert:** 204 with empty body; list has 5 roles, none named `Business-Owner`; `SELECT count(*) FROM role_grants` equals 135 less 20 = 115.
- **Mocked / real:** [M]. **Teardown:** restore.

### Test: addingANewGrantAddsItAndMovesEtagFromOneToTwo
- **Spec scenario:** Add a grant to a role / Add a grant
- **Arrange:** `Tester` at `"1"` with 18 grants; `Dev` id.
- **Act:** `PUT .../grants/Edit-Flag/environments/{devId}`.
- **Assert:** 200; `grants` has 19 elements: the previous 18 plus `Edit-Flag@Dev`; `ETag` `"2"`; `updatedAt` not earlier than before.
- **Mocked / real:** [M]. **Teardown:** restore.

### Test: addingTheSameGrantTwiceChangesNothingTheSecondTime
- **Spec scenario:** Adding an existing grant is idempotent / Adding the same grant twice is idempotent
- **Arrange:** `Tester`; `Dev` id.
- **Act:** the same `PUT` twice; capture the response of each.
- **Assert:** both 200; `grants` contains `Edit-Flag@Dev` exactly once; `ETag` after the second equals the first (`"2"`); `updatedAt` after the second equals the first; `SELECT count(*) FROM role_grants WHERE role_id = <Tester> AND responsibility = 'Edit-Flag'` is 2 (Test and Dev), not 3.
- **Mocked / real:** [M]. **Teardown:** restore.

### Test: addingAnImpliedGrantRecordsItExplicitlyAndEffectiveGrantsStayEqual
- **Spec scenario:** Adding an existing grant is idempotent / Adding an implied grant records it explicitly
- **Arrange:** `Developer` (17 grants, `Manage-Flag@Dev`); capture `effectiveGrants` (18) and `ETag` `"1"`.
- **Act:** `PUT .../grants/Edit-Flag/environments/{devId}`.
- **Assert:** 200; `grants` has 18 elements and contains `Edit-Flag@Dev`; `effectiveGrants` equals the captured 18 element for element; `ETag` is `"2"` (the stored explicit grants changed even though the effective set did not: confirmed rule).
- **Mocked / real:** [M]. **Teardown:** restore.

### Test: removingManageFlagFromDeveloperLeavesSixteenDefaultViews
- **Spec scenario:** Remove a grant from a role / Remove a grant
- **Arrange:** `Developer` at `"1"`.
- **Act:** `DELETE .../grants/Manage-Flag/environments/{devId}`.
- **Assert:** 200; `grants` holds exactly the 16 default views; `effectiveGrants` holds the same 16; `ETag` `"2"`.
- **Mocked / real:** [M]. **Teardown:** restore.

### Test: removingAViewGrantFromTesterIsAllowed
- **Spec scenario:** Remove a grant from a role / Removing a default view is allowed
- **Arrange:** `Tester`; `Production` id.
- **Act:** `DELETE .../grants/View-Workflow/environments/{productionId}`.
- **Assert:** 200; `grants` has 17 elements and no `View-Workflow@Production`; the other three views on `Production` remain.
- **Mocked / real:** [M]. **Teardown:** restore.

### Test: removingTheSameGrantTwiceChangesNothingTheSecondTime
- **Spec scenario:** Removing a grant is idempotent and isolated / Removing the same grant twice is idempotent
- **Arrange:** `Developer`.
- **Act:** `DELETE .../grants/Manage-Flag/environments/{devId}` twice.
- **Assert:** both 200; `ETag` after the first `"2"` and after the second `"2"`; `updatedAt` equal across both; `grants` holds the 16 views after each.
- **Mocked / real:** [M]. **Teardown:** restore.

### 9.2.2 `SeededEnvironmentMutationIT`

### Test: renamingSeededDevKeepsDeveloperGrantsOnTheSameEnvironmentId
- **Spec scenario:** Grants are bound to the environment identifier / Renaming an environment keeps grants
- **Arrange:** `Dev` id; capture Developer's `grants`.
- **Act:** `PUT /api/v1/environments/{devId}` name `Development`; `GET` Developer.
- **Assert:** `grants` size 17; `Manage-Flag` is on the environment whose `id` equals `Dev`'s unchanged id and whose `name` is `Development`; no element of `grants` or `effectiveGrants` has `environment.name` `Dev`; the set of `(responsibility, environment.id)` equals the captured set.
- **Mocked / real:** [M]. **Teardown:** restore.

### Test: newEnvironmentNamedDevHoldsNoGrantsAndDeveloperStaysOnDevelopment
- **Spec scenario:** Grants are bound to the environment identifier / A new environment named Dev gets no seeded grants
- **Arrange:** rename seeded `Dev` to `Development`.
- **Act:** `POST /api/v1/environments` name `Dev`; `GET` all six roles.
- **Assert:** environment create 201; `Developer`'s `Manage-Flag` is on `Development`; no role has any grant whose `environment.id` is the new `Dev`'s id; `SELECT count(*) FROM role_grants WHERE environment_id = <new Dev>` is 0.
- **Mocked / real:** [M]. **Teardown:** restore.

The three cascade tests below share one arrange helper `sandboxGrantedToTester()`: `POST /api/v1/environments` name `Sandbox` (used by no workflow, so no seeded workflow is touched and nothing about `Standard Release` has to be edited), then `PUT .../roles/{testerId}/grants/View-Flag/environments/{sandboxId}`. Tester then has 19 grants and `ETag` `"2"`.

### Test: deletingSandboxRemovesTestersViewFlagGrantAndKeepsItsEighteen
- **Spec scenario:** environments / Delete removes the grants that refer to the environment
- **Arrange:** `sandboxGrantedToTester()`; capture Tester's 18 seeded grants (before the Sandbox grant) as `(responsibility, environment.id)` pairs.
- **Act:** `DELETE /api/v1/environments/{sandboxId}`; `GET` Tester.
- **Assert:** delete 204 with an empty body; `grants` size exactly 18, equal to the captured pairs on `Dev`, `Test`, `Stage`, `Production` (the 16 views plus `Edit-Flag` and `Approve-Propagation` on `Test`); no element refers to `Sandbox`'s id or name; `SELECT count(*) FROM role_grants WHERE environment_id = <sandboxId>` is 0; `GET` of Sandbox is 404.
- **Mocked / real:** [M]. **Teardown:** restore.

### Test: deletingSandboxKeepsTesterAndDeveloperWithEighteenAndSeventeenGrants
- **Spec scenario:** environments / Delete keeps grants on other environments and the roles
- **Arrange:** `Sandbox` created; `Tester` and `Developer` each granted `View-Flag` on it; capture both roles' `name`, `description` and grants on the four seeded environments.
- **Act:** `DELETE` Sandbox; `GET` all six roles.
- **Assert:** 204; `Tester` and `Developer` still exist with unchanged `name` and `description`; `Tester.grants` size 18 and `Developer.grants` size 17, equal to the captured sets; no role's `grants` or `effectiveGrants` contains `Sandbox`; the six roles still exist; `SELECT count(*) FROM role_grants` equals 135.
- **Mocked / real:** [M]. **Teardown:** restore.

### Test: cascadeLeavesTestersEtagTwoAndUpdatedAtUnchanged
- **Spec scenario:** environments / Cascade does not change role versions
- **Arrange:** `sandboxGrantedToTester()`; `GET` Tester: assert `ETag` `"2"` and capture `updatedAt`; `SELECT version, updated_at FROM roles WHERE name = 'Tester'`.
- **Act:** `DELETE` Sandbox; `GET` Tester.
- **Assert:** delete 204; `ETag` is still `"2"` (not `"3"`); `updatedAt` equals the captured value; the SQL `version` is still 2 and `updated_at` is identical (a query the API read cannot fake, so a cascade that silently saved the role would fail here).
- **Mocked / real:** [M]. **Teardown:** restore.

### 9.2.3 `SeededAdminMutationIT`

### Test: adminDescriptionCanChangeWhileTheNameStaysAdmin
- **Spec scenario:** Admin cannot be renamed or deleted / Admin's description can change
- **Arrange:** Admin at `"1"` with 32 grants.
- **Act:** `PUT` Admin name `Admin`, description `Full access`.
- **Assert:** 200; `description` `Full access`; `ETag` `"2"`; `grants` size 32 unchanged. Also proves the `trg_roles_guard_admin` trigger lets a description change through.
- **Mocked / real:** [M]. **Teardown:** restore.

### Test: staleIfMatchOnAdminDeleteReturns412AndAdminRemains
- **Spec scenario:** Role optimistic concurrency / Stale If-Match on Admin
- **Arrange:** `PUT` Admin description `Full access` so the `ETag` is `"2"`.
- **Act:** `DELETE` Admin with `If-Match: "1"`.
- **Assert:** 412 `application/problem+json` (not 409); GET Admin returns 200 with `ETag` `"2"`.
- **Mocked / real:** [M]. **Teardown:** restore.

## 10. Design-derived pins (no spec scenario; each ties to a stated design decision)

These do not count toward the 101 and carry no scenario id. If implementation drops the design element, the pin is deleted with it.

| ID | Test | Level / file | Pins (design reference) |
| :-- | :-- | :-- | :-- |
| D01 | `implicationTableIsFlatAndPinned` | U / ResponsibilityTest | `Manage-Flag` -> `[Edit-Flag, View-Flag]`, `Manage-Workspace` -> `[View-Workspace]`, others empty; no responsibility implies one that itself implies (flat) so a nested change cannot pass unnoticed |
| D02 | `fromNameMatchesExactlyAndCaseSensitively` | U / ResponsibilityTest | `fromName("Manage-Flag")` present; `manage-flag`, `MANAGE-FLAG`, ` Manage-Flag`, `Manage-Flags`, `Manage-Falg`, null, empty all empty |
| D03 | `declarationOrderEqualsAscendingOrderIgnoringCase` and `effectiveGrantsOrderIsATotalOrder` | U / ResponsibilityTest, RoleTest | enum order equals the spec list; ties broken by environment name then id |
| D04 | `limitsAreThreeToThirtyFiveAnd255` and `adminIdIsTheFixedUuid` and `defaultResponsibilitiesAreTheFourViews` | U / RoleRulesTest | constants; `ADMIN_ID` literal is a proposed value to update once implementation generates it |
| D05 | `namePatternAcceptsBoundariesAndRejectsCounterexamples` | U / RoleRulesTest | `abc`, `QA-Lead-2`, `-abc`, `abc-` accepted (hyphen allowed anywhere); `ab`, `Team Lead`, `Équipe`, `abc\n` rejected |
| D06 | `versionIsNeverMappedToTheResponse` | U-with-real-mapper / RoleMapperTest | version is source-only; `unmappedTargetPolicy = ERROR` |
| D07 | `nulCharacterInDescriptionIsRejected` | C / RoleControllerContractTest | design: "NUL exclusion for `description`"; 400 `description`:`INVALID_FORMAT`, service untouched (not a spec scenario) |
| D08 | `requestRejectsEffectiveGrantsAndGrantsOnUpdateToo` | C / RoleControllerContractTest | spec text "update SHALL NOT accept `grants`"; 400 with `grants` entry on `PUT` |
| D09 | `anyWriteMethodOnResponsibilitiesIs405OverTheRunningApplication` | I / RoleErrorIT | `POST`, `PUT`, `DELETE`, `PATCH` on `/api/v1/responsibilities` and `DELETE /api/v1/responsibilities/Edit-Flag` give 405 (or 404 for the sub-path) as `application/problem+json`; list still 8 (the eight are fixed) |
| D10 | `removalPrecedenceFollowsThePublishedOrder` | S / RoleServiceSliceTest | parameterised: unknown responsibility + unknown environment -> 404 responsibility; unknown environment + stale tag -> 404 environment; stale tag + Admin -> 412; Admin with unknown environment -> 404 |
| D11 | `repeatedGrantAddAndRemoveNeverSaveTheRole` | S / RoleServiceSliceTest | writer returns 0 rows -> `save` never called, current body returned; 1 row -> `save` once |
| D12 | `adminGrantRemovalNeverReachesTheWriter` | S / RoleServiceSliceTest | for a held and a not-held grant, `roleGrantWriter.delete` never called |
| D13 | `foreignKeyViolationOnGrantInsertIsMappedToUnknownEnvironment` | S / RoleServiceSliceTest | writer errors with 23503 on `fk_role_grants_environment` -> 404 environment; other 23503 constraint -> 500 |
| D14 | `lockOrderIsRoleThenEnvironmentThenInsert` | S / RoleServiceSliceTest | `InOrder`: `lockById`, `lockAllByIdIn`, `insert`; create takes `lockAll` before `insertAll` |
| D15 | `duplicateKeyOnCreateAndUpdateIsMappedTo409` | S / RoleServiceSliceTest | `DuplicateKeyException` from `save` -> 409 `DuplicateRoleNameException` for both paths |
| D16 | `foreignKeyRecogniserMatchesOnlyTheRoleGrantConstraints` | unit / RoleGrantForeignKeyTest | true for 23503 quoting `fk_role_grants_environment`; false for another constraint, 23505, null cause; `WorkflowStepForeignKey` still true only for its own constraint |
| D17 | `explicitImpliedGrantRemovalMovesEtagEvenWhenEffectiveGrantsDoNotChange` | I / RoleGrantIT | role with `Manage-Flag` and `Edit-Flag` on `Dev`; remove `Edit-Flag`: `ETag` increments, `effectiveGrants` equal before and after (confirmed rule) |
| D18 | `repeatedAddOrRemoveLeavesEtagAndUpdatedAtUnchangedInTheDatabase` | I / RoleGrantIT | `SELECT version, updated_at FROM roles` identical before and after the repeat (the API read could hide a write) |
| D19 | `ifMatchOnGrantAddAndRemoveComparesAgainstTheLockedRow` | I / RoleConcurrencyIT | matching `If-Match "1"` add gives 200 and `"2"`; the same stale tag on remove gives 412 |
| D20 | `concurrentRoleUpdateAndGrantAddNeverLoseTheGrant` | I / RoleConcurrencyIT | 20 rounds of `PUT` and grant add on one role; no 5xx; the grant exists after every round with a 200; pending (probabilistic) |
| D21 | `grantAddRacingRoleDeleteEndsIn200Then204Or404` | I / RoleEnvironmentCollisionIT | design "role delete cascades"; outcomes `(add 200, delete 204)` or `(add 404, delete 204)`; no grant row for a missing role |
| D22 | `createRoleRacingEnvironmentDeleteLeavesNoGrantOnTheDeletedEnvironment` | I / RoleEnvironmentCollisionIT | create takes `KEY SHARE` on all environments; every round ends 201 and 204 with zero grants on the deleted environment, no 5xx |
| D23 | `databaseRefusesRowsThatBreakTheRoleRules` | I / RoleDatabaseRulesIT | see 10.1 |
| D24 | `rolesTableAndGrantsTableHaveTheDesignedShape` etc. | I / RoleMigrationIT | see section 11 |
| D25 | `roleRepositoryJoinedReadIsOneSnapshotAndOrderedIgnoringCase` | I / RoleRepositoryIT | `findAllJoined` ordered by `lower(name COLLATE "C"), id`; role with no grants appears once with null grant columns; `lockById` empty for unknown; writer `insert` returns 1 then 0 (`ON CONFLICT DO NOTHING`), `delete` returns 1 then 0 |

### 10.1 `RoleDatabaseRulesIT` (D23) — raw SQL against the shared-fixture database

Separate methods, each asserting SQLSTATE **and** the named constraint or trigger in the message, as `WorkspaceDatabaseRulesIT` does:

- `databaseRefusesNamesOutsideTheRules`: `ab`, `Bad!name`, `Team Lead`, `Équipe` -> 23514 `ck_roles_name`; a 36-character name -> 22001 or 23514 (assert the one PostgreSQL returns and record it).
- `databaseRefusesABlankDescription`: `''` and `'   '` -> 23514 `ck_roles_description`; NULL -> 23502.
- `databaseRefusesTwoNamesEqualIgnoringCase`: `Canary` then `canary` -> 23505 `ux_roles_name_lower`.
- `databaseRefusesAnUnknownResponsibilityAndAnUnknownEnvironment`: `Delete-Flag` -> 23514 `ck_role_grants_responsibility`; unknown environment id -> 23503 `fk_role_grants_environment`; unknown role id -> 23503 `fk_role_grants_role`.
- `databaseRefusesADuplicateGrantRow`: the same `(role, responsibility, environment)` twice -> 23505 `pk_role_grants`.
- `triggerRefusesDeletingTheAdminRow`, `triggerRefusesChangingTheAdminIdAndName`: arrange inserts a row with `RoleRules.ADMIN_ID` and name `Admin`; `DELETE`, `UPDATE id`, `UPDATE name = 'ADMIN'` -> 23001 naming the trigger function; `UPDATE description` **succeeds**.
- `deletingARoleCascadesItsGrantsAndAnEnvironmentCascadesItsGrants`: the two cascades by raw SQL, counts before and after.
- `databaseAllowsDeletingAnAdminGrant`: `DELETE FROM role_grants` on the Admin row succeeds. This pins the **known gap** recorded in `design.md` (grant removal protection is service-only, because a grant trigger would block the environment cascade); if a future change adds a guard this test is revised, not silently deleted.
- `truncateBypassesTheTriggerAndEmptiesGrants`: `TRUNCATE roles, workspaces, workflows, environments CASCADE` succeeds with an Admin row present (the fixture's own precondition), and `DELETE FROM roles` of that row is refused.
- `databaseAcceptsARowThatMeetsTheRules`: positive control.

## 11. Migration tests (`featurix-persistence`, `RoleMigrationIT` — new)

Harness: real Liquibase on a Testcontainers `postgres:16-alpine` via the existing public `LiquibaseTestSupport` (`migrate`, `migrateTo`, `rollback`, `dropAll`, `truncateAll` already exist); `truncateAll` must add `roles` (section 13). One container per class; `@BeforeEach` `dropAll`. No Spring context, nothing mocked, `@Tag("integration")`. Changeset counts to reach "before this change" (`migrateTo(9)`) are inferred from the design ("last id `009-create-feature-flag-shares`") and must be re-checked against `db.changelog-master.yaml`.

### Test: freshMigrationSeedsSixRolesAndOneHundredThirtyFiveGrants
- **Spec scenario:** none (supports the seed scenarios G01-G08; their API-level proof is `SeededRolesIT`)
- **Arrange:** full `update()` on an empty database.
- **Act:** read `roles` and `role_grants` with JDBC.
- **Assert:** exactly 6 roles with `version` 1 and the fixed `created_at = updated_at = 2026-12-29T00:00:00Z`; total `role_grants` rows 135 (96 default views + 39 extra); per-role counts `Admin` 32, `Developer` 17, `Tester` 18, `Team-Lead` 20, `Manager` 28, `Business-Owner` 20; each of the four environment ids has 8 Admin grants.
- **Mocked / real:** real Liquibase and PostgreSQL. **Teardown:** `dropAll`.

### Test: adminIdIsTheSameInCoreSeedAndTrigger
- **Spec scenario:** none (design: "Admin id is written in four places that must stay equal")
- **Arrange:** full `update()`.
- **Act:** read the Admin row by `RoleRules.ADMIN_ID` (core is a test-scope dependency of persistence); read the trigger function source and the `013` Admin grants.
- **Assert:** a role named `Admin` exists with exactly `ADMIN_ID`; its grants number 32 under that id; `pg_get_functiondef('guard_admin_role'::regproc)` contains the same literal.

### Test: responsibilityCheckConstraintEqualsTheCoreEnum
- **Spec scenario:** none (design: eight names in core and in `ck_role_grants_responsibility`)
- **Arrange:** full `update()`.
- **Act:** read `pg_get_constraintdef` of `ck_role_grants_responsibility`; list `Responsibility.values()`.
- **Assert:** the set of quoted names in the constraint equals the set of enum names (8 each, exact spelling).

### Test: tablesHaveTheDesignedShapeAndCascades
- **Spec scenario:** none (design "Data & Contracts")
- **Arrange / Act:** `information_schema.columns`, `pg_constraint`, `pg_indexes`, `pg_trigger`.
- **Assert:** columns, types, nullability and `version` default as in the design; `pk_role_grants` over `(role_id, responsibility, environment_id)`; `fk_role_grants_role` and `fk_role_grants_environment` have `confdeltype = 'c'` (CASCADE) and are not deferrable; `ux_roles_name_lower`, `ix_role_grants_environment`, `ck_roles_name`, `ck_roles_description` exist; `trg_roles_guard_admin` is `BEFORE UPDATE OR DELETE FOR EACH ROW`; **no** trigger exists on `role_grants`.

### Test: changesetsRunInTheDocumentedOrderEachInItsOwnTransaction
- **Spec scenario:** none (design changeset table)
- **Arrange / Act:** full `update()`; read `databasechangelog` by `orderexecuted`.
- **Assert:** ids `010-create-roles`, `011-create-role-grants`, `012-seed-roles`, `013-seed-role-grants`, `014-guard-admin-role` follow `009-create-feature-flag-shares`, in that order (trigger last).

### Test: migrationHaltsWhenASeededEnvironmentIsMissing
- **Spec scenario:** none (design "Migration Plan")
- **Arrange:** `migrateTo(9)`; delete the `Production` environment by its pinned id `01a2afa5-ac00-7003-84c3-8b15867ab5b4`... if a workflow step references it, delete that step's workflow first (the seeded `Standard Release` uses it; record the arrangement actually needed).
- **Act:** run `update()`.
- **Assert:** a Liquibase exception from the `HALT` precondition whose message says to restore the missing environment; `databasechangelog` has no `012`, `013`, `014` row; `roles` holds no row; `role_grants` is empty.

### Test: migrationResumesAfterTheOperatorRestoresTheEnvironment
- **Spec scenario:** none (design "Migration Plan": fix and restart)
- **Arrange:** the halted state above; re-insert the environment with its pinned id.
- **Act:** `update()`.
- **Assert:** completes; 6 roles and 135 grants exist.

### Test: renamedSeededEnvironmentDoesNotHaltOrMisdirectTheSeed
- **Spec scenario:** none (design: seeding by pinned id, never by name)
- **Arrange:** `migrateTo(9)`; rename `Dev` to `Development` by its pinned id.
- **Act:** `update()`.
- **Assert:** completes; `Developer`'s `Manage-Flag` row references `Dev`'s pinned id; no role has a grant on any environment other than the four pinned ids.

### Test: rollbackRemovesOnlyWhatTheMigrationAdded
- **Spec scenario:** none (design "Rollback")
- **Arrange:** full `update()`; add a user role `Auditor` with one grant, rename seeded `Tester` to `QA-Engineer`.
- **Act:** `rollback(5)`.
- **Assert:** `role_grants`, `roles`, `trg_roles_guard_admin` and function `guard_admin_role` no longer exist; the four environments, `Standard Release` and the other earlier tables are untouched; no error from the trigger (`014` rolled back first, so `012`'s rollback may delete Admin); the rollback of `012/013` worked although `Tester` was renamed (by pinned id).

### Test: migrateAfterRollbackRestoresTheIdenticalSeed
- **Spec scenario:** none (fixed ids and timestamps)
- **Arrange:** full `update()`; snapshot all `roles` and `role_grants` rows; `rollback(5)`.
- **Act:** `update()`.
- **Assert:** rows equal the snapshot field for field, including timestamps and version.

### 11.1 `RoleRepositoryIT` (D25)

Own container and migrated schema as `EnvironmentRepositoryIT` does, with `@BeforeEach` JDBC `truncateAll`. Real repositories, real PostgreSQL, nothing mocked. Cases: `findAllJoined` returns roles ordered by `lower(name COLLATE "C"), id` with a grantless role present once; the joined environment name reflects a rename without any role write; `lockById` returns empty for an unknown id; `RoleGrantWriter.insert` returns 1 then 0 and `delete` returns 1 then 0.

## 12. Coverage-gap check

Every one of the 101 scenarios has an assertable test above; none was dropped. Limits of what the assertions can prove, and what could not be made fully assertable:

1. **Resolved by the spec change:** the earlier conflict (seeded `Test` is used by `Standard Release`, so a fresh-system delete of it is 409) is gone. The cascade scenarios now use a created `Sandbox`, and the seeded-`Test` case is the refusal scenario E06. No test edits `Standard Release`, so no assumption about the workflow update rules remains.
2. **Oversize body (Z01) status is unverified.** The design says the exact status is not confirmed by code. The test asserts 4xx `application/problem+json` and not 5xx; it cannot assert 413 until the framework behaviour is observed. Not made fully assertable.
3. **Retry exhaustion (O07) is asserted only against mocks.** Eleven consecutive lost races are not reproducible against PostgreSQL; the test pins the count (11 attempts, each its own transaction) and the 409 shape. D19 and D20 give partial real-database coverage of the same version check.
4. **Races (U05, CC01, CC02, D20-D22) are partly probabilistic.** The forced orderings in CC01 (a) and (b) are deterministic (held transactions, observed lock waits, no sleeps). Unforced rounds can miss an interleaving and cannot prove deadlock freedom; the lock-order argument stays "reasoned, not measured" until these run. Outcomes for CC01 (c) are **pending**.
5. **The M reset mechanism is unverified** (section 2): whether pooled R2DBC connections survive `dropAll` + `update`. Fallback is one mutating test per class with its own container.
6. **Unauthenticated access (UA01-UA03) cannot fail today**: they pass only because no authentication exists, so they are regression guards, not defect finders.
7. **The Admin grant gap is service-only.** The trigger guards only the `roles` row; removal of an Admin grant by raw SQL is allowed (pinned by `databaseAllowsDeletingAnAdminGrant`). Scenarios AG01 and AG02 therefore prove the API refusal, not a database guarantee. Recorded in `design.md` as known.
8. **ETag after an environment cascade (E05)** is now stated by the spec (in "Environment deletion leaves roles unchanged" and in "Grants are bound to the environment identifier") and is asserted at the API and with a direct SQL read of `roles.version` and `updated_at`. It rests on the design choice that the cascade writes no role row; if the implementation ever saves roles on cascade, E05 fails.
9. **Startup halt** (the `012` precondition) is asserted at Liquibase level only, not through Spring Boot startup failure; no startup-failure harness exists in the repository.
10. **Field-error code strings** (`INVALID_LENGTH` etc.) are inherited from the workspace plan and must be confirmed against the role `FieldErrors` usage when built.
11. **Overlap is deliberate in G08**: it cannot fail unless G03's exact-set check is weakened; kept because the spec names it as a scenario.
12. **Last-Admin protection:** out of scope (deferred to the user-assignment change, awaiting the owner's confirmation); no test exists and none should be inferred. **Responsibility management** beyond grant add/remove (interview Q22 phrase) is unresolved in the interview; the plan asserts only that the eight are fixed and unwritable (R03, D09).
13. **e2e (Playwright) is not planned here.** The proposal includes an `e2e-test` artifact; existing `tests/e2e` files were not read and whether they assume `Dev`/`Stage` are deletable on the seeded system is **unverified** and belongs to the e2e artifact. `performance-test` is excluded by the proposal.

No conflict with the existing specs was found after the spec change.

## 13. Knock-on changes to existing tests (exact files)

All under `server/`.

| File | Change | Why |
| :-- | :-- | :-- |
| `featurix-api/src/test/java/io/featurix/AbstractApiIT.java` | `clearAll()`: `TRUNCATE TABLE roles, workspaces, workflows, environments CASCADE` (add `roles`); update the Javadoc to list roles | roles are not reached by the existing truncation, and the Admin row trigger blocks a row delete; `TRUNCATE` bypasses it. `role_grants` is cleared through its foreign keys |
| `featurix-persistence/src/test/java/io/featurix/environment/LiquibaseTestSupport.java` | `truncateAll`: add `roles` to the statement | the migrated database now contains seeded roles |
| `featurix-persistence/src/test/java/io/featurix/environment/EnvironmentRepositoryIT.java` | none expected (`truncateAll` is used); verify its `count()` assertions still see an empty `environments` table | environment delete now also cascades grants |
| `featurix-persistence/src/test/java/io/featurix/PersistenceTestApplication.java` | verify repository scanning covers `io.featurix.role`; the workspace plan flagged the same risk, **unverified** | new repositories live in `io.featurix.role.repository` |
| `featurix-api/src/test/java/io/featurix/FreshSeedIT.java`, `SeededSystemIT.java` | none; keep them separate from `SeededRolesIT` (one more container is the accepted cost) | they assert environments, workflow and workspace seeds only |
| `featurix-api/src/test/java/io/featurix/EnvironmentDeleteCollisionIT.java` | none; confirm its holder connections always close in `finally` | `clearAll()` now also truncates `roles`, which takes ACCESS EXCLUSIVE locks and would hang behind a leaked holder |
| `featurix-api/src/test/java/io/featurix/EnvironmentDeleteIT.java`, `EnvironmentInUseIT.java` | none; mapped as E01/E02 and referenced by E07 | regression checks required by the proposal |
| `featurix-api/src/test/java/io/featurix/environment/service/EnvironmentServiceTest.java`, `environment/EnvironmentDeleteSliceTest.java` | none (`EnvironmentService.delete` is unchanged by design); confirm at compile time | design: the cascade lives in the foreign key |
| `featurix-api/src/test/java/io/featurix/workspace/*`, `workflow/*`, `featureflag/*` tests | none | no role dependency |
| `docs/api/featurix.openapi.yaml` | not a test file; listed so the contract test fixtures (field names, 405 on responsibilities) are checked against it | `proposal.md` Impact |
| `tests/e2e/*.spec.ts` | out of scope here; see gap 13 | |

## 14. Self-check against the standards

- **Layering:** core tests import no Spring or persistence; persistence tests import no `featurix-api` (core only as a test-scope constant source); api tests sit in `featurix-api` and use core and persistence (allowed direction). Packages are by feature (`io.featurix.core.role`, `io.featurix.role`); flat IT classes follow the existing precedent.
- **No orphan test:** every case in sections 5-9 carries a scenario id (R01-UA03, E01-E08); pins D01-D25 and the migration tests are explicitly non-scenario and each cites a design decision.
- **No vacuous assertion:** the ones that cannot fail today are named (UA01-UA03); G08's overlap is disclosed.
- **No fabricated mock:** `ResponsibilityController`, `Role`, `Responsibility`, `RoleRules`, mappers and exceptions are never mocked; the only mocks are `RoleService` (contract) and repositories, writer, transaction and clock (slice).
