package io.featurix.featureflag.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import io.featurix.core.exception.PreconditionFailedException;
import io.featurix.core.featureflag.ConcurrentFeatureFlagUpdateException;
import io.featurix.core.featureflag.DuplicateFeatureFlagNameException;
import io.featurix.core.featureflag.FeatureFlagNameClashException;
import io.featurix.core.featureflag.FeatureFlagNotFoundException;
import io.featurix.core.featureflag.FeatureFlagSharingException;
import io.featurix.core.featureflag.FeatureFlagValidationException;
import io.featurix.core.featureflag.UnknownFeatureFlagWorkspaceException;
import io.featurix.core.featureflag.UnknownWorkspaceNameException;
import io.featurix.core.workspace.WorkspaceRules;
import io.featurix.featureflag.repository.FeatureFlagEntity;
import io.featurix.featureflag.repository.FeatureFlagRepository;
import io.featurix.featureflag.repository.FeatureFlagRow;
import io.featurix.featureflag.repository.FeatureFlagShareWriter;
import io.featurix.featureflag.repository.VisibleFlag;
import io.featurix.workspace.entity.WorkspaceEntity;
import io.featurix.workspace.repository.WorkspaceRepository;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class FeatureFlagServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-28T10:00:00Z");
    private static final UUID OWNER = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID SEARCH = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID BILLING = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID UNKNOWN = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID DEFAULT_WORKFLOW = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final UUID GLOBAL = WorkspaceRules.GLOBAL_ID;
    private static final UUID ENV = UUID.fromString("66666666-6666-6666-6666-666666666666");
    private static final String NAME = "PAYMENTS-API";
    private static final Instant CREATED = Instant.parse("2026-12-01T09:00:00Z");
    private static final UUID FLAG_ID = UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff");
    private static final String BOOLEAN_TRUE = "{\"enabled\":true}";
    private static final String IF_MATCH_ONE = "\"1\"";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Mock
    private FeatureFlagRepository featureFlags;

    @Mock
    private WorkspaceRepository workspaces;

    @Mock
    private io.featurix.environment.repository.EnvironmentRepository environments;

    @Mock
    private FeatureFlagShareWriter shareWriter;

    private FeatureFlagService service;

    @BeforeEach
    void setUp() {
        // The transaction boundary passes its work straight through: atomicity is proven in integration tests.
        TransactionalOperator transactionalOperator = Mockito.mock(TransactionalOperator.class,
                invocation -> invocation.getArgument(0));
        lenient().when(environments.lockAllByIdIn(anyCollection())).thenAnswer(invocation -> Flux.fromIterable(
                ((Collection<UUID>) invocation.getArgument(0)).stream().distinct().map(id ->
                        new io.featurix.environment.entity.EnvironmentEntity(id, "Dev", "d", NOW, NOW, 1L)).toList()));
        service = new FeatureFlagService(featureFlags, workspaces, environments, shareWriter, transactionalOperator,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void createStoresVersionOneWithStatusFalseAndOneInstantForBothTimestamps() {
        knownWorkspaces(OWNER);
        noClash();
        stubWritesSucceed();

        StoredFeatureFlag stored = service.create(body(createJson(OWNER, null))).block();

        ArgumentCaptor<FeatureFlagEntity> entity = ArgumentCaptor.forClass(FeatureFlagEntity.class);
        verify(featureFlags).save(entity.capture());
        assertEquals(0L, entity.getValue().version());
        assertEquals(NAME, entity.getValue().name());
        assertFalse(entity.getValue().status());
        assertEquals(NOW, entity.getValue().createdAt());
        assertEquals(NOW, entity.getValue().updatedAt());
        assertEquals(1L, stored.version());
        assertFalse(stored.flag().status());
        assertEquals(stored.createdAt(), stored.updatedAt());
        verify(shareWriter, never()).replace(any(), anyList());
    }

    @Test
    void createWithUnknownOwnerIsRefusedBeforeAnySave() {
        knownWorkspaces();

        UnknownFeatureFlagWorkspaceException failure = assertThrows(UnknownFeatureFlagWorkspaceException.class,
                () -> service.create(body(createJson(OWNER, null))).block());

        assertEquals("workspaceId", failure.field());
        verify(featureFlags, never()).save(any());
    }

    @Test
    void unknownOwnerIsReportedBeforeTheGlobalSharingRule() {
        knownWorkspaces(GLOBAL);

        UnknownFeatureFlagWorkspaceException failure = assertThrows(UnknownFeatureFlagWorkspaceException.class,
                () -> service.create(body(createJson(OWNER, shares(GLOBAL)))).block());

        assertEquals("workspaceId", failure.field());
        verify(featureFlags, never()).save(any());
    }

    @Test
    void unknownShareIsReportedAtItsIndex() {
        knownWorkspaces(OWNER, SEARCH);

        UnknownFeatureFlagWorkspaceException failure = assertThrows(UnknownFeatureFlagWorkspaceException.class,
                () -> service.create(body(createJson(OWNER, shares(SEARCH, UNKNOWN)))).block());

        assertEquals("sharedWorkspaces", failure.field());
        assertEquals(1, failure.index().getAsInt());
        verify(featureFlags, never()).save(any());
    }

    @Test
    void shareEqualToOwnerIsRefusedWithSharedWithOwner() {
        knownWorkspaces(OWNER);

        FeatureFlagSharingException failure = assertThrows(FeatureFlagSharingException.class,
                () -> service.create(body(createJson(OWNER, shares(OWNER)))).block());

        assertEquals(0, failure.index());
        assertEquals(FeatureFlagSharingException.Code.SHARED_WITH_OWNER, failure.code());
        verify(featureFlags, never()).findVisibleNameHolders(anyString(), any(), any(), anyCollection());
        verify(featureFlags, never()).save(any());
    }

    @Test
    void sharingRuleIsReportedBeforeAnOwnedNameClash() {
        knownWorkspaces(OWNER);
        lenient().when(featureFlags.findVisibleNameHolders(anyString(), any(), any(), anyCollection()))
                .thenReturn(Flux.just(new VisibleFlag(UNKNOWN, OWNER, OWNER)));

        FeatureFlagSharingException failure = assertThrows(FeatureFlagSharingException.class,
                () -> service.create(body(createJson(OWNER, shares(OWNER)))).block());

        assertEquals(0, failure.index());
        assertEquals(FeatureFlagSharingException.Code.SHARED_WITH_OWNER, failure.code());
        verify(featureFlags, never()).findVisibleNameHolders(anyString(), any(), any(), anyCollection());
    }

    @Test
    void repeatedShareIsRefusedWithDuplicateAtTheLaterIndex() {
        knownWorkspaces(OWNER, SEARCH);

        FeatureFlagSharingException failure = assertThrows(FeatureFlagSharingException.class,
                () -> service.create(body(createJson(OWNER, shares(SEARCH, SEARCH)))).block());

        assertEquals(1, failure.index());
        assertEquals(FeatureFlagSharingException.Code.DUPLICATE, failure.code());
        verify(featureFlags, never()).findVisibleNameHolders(anyString(), any(), any(), anyCollection());
    }

    @Test
    void globalShareIsRefusedWithGlobalNotShareable() {
        knownWorkspaces(OWNER, GLOBAL);

        FeatureFlagSharingException failure = assertThrows(FeatureFlagSharingException.class,
                () -> service.create(body(createJson(OWNER, shares(GLOBAL)))).block());

        assertEquals(0, failure.index());
        assertEquals(FeatureFlagSharingException.Code.GLOBAL_NOT_SHAREABLE, failure.code());
    }

    @Test
    void ownerRuleIsAppliedBeforeGlobalWhenOwnerIsGlobal() {
        knownWorkspaces(GLOBAL);

        FeatureFlagSharingException failure = assertThrows(FeatureFlagSharingException.class,
                () -> service.create(body(createJson(GLOBAL, shares(GLOBAL)))).block());

        assertEquals(0, failure.index());
        assertEquals(FeatureFlagSharingException.Code.SHARED_WITH_OWNER, failure.code());
    }

    @Test
    void sharesArePersistedInSubmittedOrder() {
        knownWorkspaces(OWNER, SEARCH, BILLING);
        noClash();
        stubWritesSucceed();

        StoredFeatureFlag stored = service.create(body(createJson(OWNER, shares(SEARCH, BILLING)))).block();

        ArgumentCaptor<List<UUID>> written = listCaptor();
        verify(shareWriter).replace(org.mockito.ArgumentMatchers.eq(stored.id()), written.capture());
        assertEquals(List.of(SEARCH, BILLING), written.getValue());
        assertEquals(List.of(SEARCH, BILLING), stored.flag().sharedWorkspaces());
    }

    @Test
    void ownedNameClashIsRefusedAndNothingIsSaved() {
        knownWorkspaces(OWNER);
        when(featureFlags.findVisibleNameHolders(anyString(), any(), any(), anyCollection()))
                .thenReturn(Flux.just(new VisibleFlag(UNKNOWN, OWNER, OWNER)));

        FeatureFlagNameClashException failure = assertThrows(FeatureFlagNameClashException.class,
                () -> service.create(body(createJson(OWNER, null))).block());

        assertEquals(NAME, failure.name());
        assertEquals(OWNER, failure.workspaceId());
        ArgumentCaptor<UUID> excluded = uuidCaptor();
        ArgumentCaptor<Collection<UUID>> targets = collectionCaptor();
        verify(featureFlags).findVisibleNameHolders(org.mockito.ArgumentMatchers.eq(NAME), excluded.capture(), any(),
                targets.capture());
        assertNull(excluded.getValue());
        assertEquals(List.of(OWNER), List.copyOf(targets.getValue()));
        verify(featureFlags, never()).save(any());
    }

    @Test
    void sharedInNameClashIsRefusedAndNothingIsSaved() {
        knownWorkspaces(OWNER, SEARCH);
        when(featureFlags.findVisibleNameHolders(anyString(), any(), any(), anyCollection()))
                .thenReturn(Flux.just(new VisibleFlag(BILLING, SEARCH, SEARCH)));

        FeatureFlagNameClashException failure = assertThrows(FeatureFlagNameClashException.class,
                () -> service.create(body(createJson(OWNER, shares(SEARCH)))).block());

        assertEquals(SEARCH, failure.workspaceId());
        verify(featureFlags, never()).save(any());
        verify(shareWriter, never()).replace(any(), anyList());
    }

    @Test
    void validBodyWithAnOwnedNameIsRefusedAsTheLastCheck() {
        knownWorkspaces(OWNER, SEARCH);
        when(featureFlags.findVisibleNameHolders(anyString(), any(), any(), anyCollection()))
                .thenReturn(Flux.just(new VisibleFlag(UNKNOWN, OWNER, OWNER)));

        assertThrows(FeatureFlagNameClashException.class,
                () -> service.create(body(createJson(OWNER, shares(SEARCH)))).block());

        verify(workspaces).lockAllByIdIn(anyCollection());
        verify(featureFlags).findVisibleNameHolders(anyString(), any(), any(), anyCollection());
        verify(featureFlags, never()).save(any());
    }

    @Test
    void clashQueryTargetsOwnerAndSharesAndTheCreateExcludesNothing() {
        knownWorkspaces(OWNER, SEARCH);
        when(featureFlags.findVisibleNameHolders(anyString(), any(), any(), anyCollection())).thenReturn(Flux.empty());
        stubWritesSucceed();

        service.create(body(createJson(OWNER, shares(SEARCH)))).block();

        ArgumentCaptor<UUID> excluded = uuidCaptor();
        ArgumentCaptor<Collection<UUID>> targets = collectionCaptor();
        verify(featureFlags).findVisibleNameHolders(org.mockito.ArgumentMatchers.eq(NAME), excluded.capture(), any(),
                targets.capture());
        assertNull(excluded.getValue());
        assertEquals(Set.of(OWNER, SEARCH), new HashSet<>(targets.getValue()));
        assertFalse(targets.getValue().contains(BILLING));
    }

    @Test
    void duplicateKeyOnTheOwnedNameIsReportedAsDuplicateName() {
        knownWorkspaces(OWNER);
        noClash();
        when(featureFlags.save(any(FeatureFlagEntity.class)))
                .thenReturn(Mono.error(new DuplicateKeyException("ux_feature_flags_workspace_name")));

        DuplicateFeatureFlagNameException failure = assertThrows(DuplicateFeatureFlagNameException.class,
                () -> service.create(body(createJson(OWNER, null))).block());

        assertEquals(NAME, failure.name());
        verify(shareWriter, never()).replace(any(), anyList());
    }

    @Test
    void listWithNoFilterResolvesGlobalWithoutANameLookup() {
        when(featureFlags.findFlagsUsingWorkspace(GLOBAL)).thenReturn(Flux.empty());

        List<FeatureFlagRow> rows = service.list(null).block();

        assertEquals(List.of(), rows);
        verify(workspaces, never()).findByNameLower(anyString());
    }

    @Test
    void listWithAFilterPassesTheNameUnchangedToTheLookup() {
        when(workspaces.findByNameLower("Payments team")).thenReturn(Mono.just(workspace(OWNER, "Payments team")));
        when(featureFlags.findFlagsUsingWorkspace(OWNER)).thenReturn(Flux.empty());

        service.list("Payments team").block();

        verify(workspaces).findByNameLower("Payments team");
        verify(featureFlags).findFlagsUsingWorkspace(OWNER);
    }

    @Test
    void listWithAnUnknownNameIsRefusedAsUnknownWorkspace() {
        when(workspaces.findByNameLower("No such team")).thenReturn(Mono.empty());

        UnknownWorkspaceNameException failure = assertThrows(UnknownWorkspaceNameException.class,
                () -> service.list("No such team").block());

        assertEquals("No such team", failure.workspaceName());
        verify(featureFlags, never()).findFlagsUsingWorkspace(any());
    }

    @Test
    void listWithAUuidTextFilterLooksUpOnlyByName() {
        String identifier = OWNER.toString();
        when(workspaces.findByNameLower(identifier)).thenReturn(Mono.empty());

        UnknownWorkspaceNameException failure = assertThrows(UnknownWorkspaceNameException.class,
                () -> service.list(identifier).block());

        assertEquals(identifier, failure.workspaceName());
        verify(workspaces).findByNameLower(identifier);
        verify(workspaces, never()).findById(any(UUID.class));
    }

    @Test
    void listWithAnEmptyFilterIsRefusedOnWorkspaceName() {
        FeatureFlagValidationException failure = assertThrows(FeatureFlagValidationException.class,
                () -> service.list("").block());

        assertEquals("workspaceName", failure.violations().get(0).field());
        verifyNoInteractions(workspaces, featureFlags);
    }

    @Test
    void listWithNoFlagsReturnsAnEmptyList() {
        when(featureFlags.findFlagsUsingWorkspace(GLOBAL)).thenReturn(Flux.empty());

        assertEquals(List.of(), service.list(null).block());
    }

    @Test
    void getReturnsTheFlagRowsForAnExistingId() {
        when(featureFlags.findFlagRowsById(FLAG_ID)).thenReturn(Flux.fromIterable(
                rows(FLAG_ID, OWNER, NAME, false, 1L, SEARCH)));

        List<FeatureFlagRow> found = service.get(FLAG_ID).block();

        assertEquals(1, found.size());
        assertEquals(1L, found.get(0).version());
        assertEquals(SEARCH, found.get(0).sharedWorkspaceId());
    }

    @Test
    void getOfAnUnknownIdIsNotFound() {
        when(featureFlags.findFlagRowsById(FLAG_ID)).thenReturn(Flux.empty());

        FeatureFlagNotFoundException failure = assertThrows(FeatureFlagNotFoundException.class,
                () -> service.get(FLAG_ID).block());

        assertEquals(FLAG_ID, failure.featureFlagId());
    }

    @Test
    void updateReplacesFieldsKeepsCreatedAtAndBumpsTheVersion() {
        stubRows(rows(FLAG_ID, OWNER, NAME, false, 1L));
        noClash();
        stubWritesSucceed();

        StoredFeatureFlag stored = service.update(FLAG_ID, body(updateJson("payments-api", OWNER, null,
                "{\"enabled\":false}", "true")), null).block();

        ArgumentCaptor<FeatureFlagEntity> entity = ArgumentCaptor.forClass(FeatureFlagEntity.class);
        verify(featureFlags).save(entity.capture());
        assertEquals(1L, entity.getValue().version());
        assertEquals(CREATED, entity.getValue().createdAt());
        assertEquals(NOW, entity.getValue().updatedAt());
        assertTrue(entity.getValue().status());
        assertEquals(2L, stored.version());
        assertEquals(CREATED, stored.createdAt());
    }

    @Test
    void updateWithoutStatusKeepsTheStoredStatus() {
        stubRows(rows(FLAG_ID, OWNER, NAME, true, 1L));
        noClash();
        stubWritesSucceed();

        StoredFeatureFlag stored = service.update(FLAG_ID, body(updateJson("payments-api", OWNER, null,
                BOOLEAN_TRUE, null)), null).block();

        assertTrue(stored.flag().status());
    }

    @Test
    void matchingIfMatchProceedsToVersionTwo() {
        stubRows(rows(FLAG_ID, OWNER, NAME, false, 1L));
        noClash();
        stubWritesSucceed();

        StoredFeatureFlag stored = service.update(FLAG_ID, body(updateJson("payments-api", OWNER, null,
                BOOLEAN_TRUE, null)), IF_MATCH_ONE).block();

        assertEquals(2L, stored.version());
    }

    @Test
    void staleIfMatchIsRefusedWithoutASave() {
        stubRows(rows(FLAG_ID, OWNER, NAME, false, 2L));

        assertThrows(PreconditionFailedException.class, () -> service.update(FLAG_ID, body(updateJson(
                "payments-api", OWNER, null, BOOLEAN_TRUE, null)), IF_MATCH_ONE).block());

        verify(featureFlags, never()).save(any());
        verify(shareWriter, never()).replace(any(), anyList());
    }

    @Test
    void updateWithoutIfMatchRetriesAfterAStaleSaveAndSucceeds() {
        stubRows(rows(FLAG_ID, OWNER, NAME, false, 1L));
        noClash();
        AtomicInteger calls = new AtomicInteger();
        when(featureFlags.save(any(FeatureFlagEntity.class))).thenAnswer(invocation -> calls.incrementAndGet() == 1
                ? Mono.error(new OptimisticLockingFailureException("stale"))
                : Mono.just(saved(invocation.getArgument(0))));
        lenient().when(shareWriter.replace(any(UUID.class), anyList())).thenReturn(Mono.empty());

        StoredFeatureFlag stored = service.update(FLAG_ID, body(updateJson("payments-api", OWNER, null,
                BOOLEAN_TRUE, null)), null).block();

        verify(featureFlags, times(2)).save(any(FeatureFlagEntity.class));
        assertEquals(2L, stored.version());
    }

    @Test
    void updateWithoutIfMatchGivesUpAfterTenRetriesWithNothingApplied() {
        stubRows(rows(FLAG_ID, OWNER, NAME, false, 1L));
        noClash();
        when(featureFlags.save(any(FeatureFlagEntity.class)))
                .thenAnswer(invocation -> Mono.error(new OptimisticLockingFailureException("stale")));

        assertThrows(ConcurrentFeatureFlagUpdateException.class, () -> service.update(FLAG_ID, body(updateJson(
                "payments-api", OWNER, null, BOOLEAN_TRUE, null)), null).block());

        verify(featureFlags, times(11)).save(any(FeatureFlagEntity.class));
        verify(shareWriter, never()).replace(any(), anyList());
    }

    @Test
    void updateOfAnUnknownIdIsNotFoundWithoutALockCall() {
        when(featureFlags.findFlagRowsById(FLAG_ID)).thenReturn(Flux.empty());

        assertThrows(FeatureFlagNotFoundException.class, () -> service.update(FLAG_ID, body(updateJson(
                "payments-api", OWNER, null, BOOLEAN_TRUE, null)), null).block());

        verifyNoInteractions(workspaces);
    }

    @Test
    void malformedIfMatchOnAnUnknownIdIsReportedBeforeTheLookup() {
        assertThrows(PreconditionFailedException.class, () -> service.update(FLAG_ID, body(updateJson(
                "payments-api", OWNER, null, BOOLEAN_TRUE, null)), "abc").block());

        verify(featureFlags, never()).findFlagRowsById(any());
    }

    @Test
    void malformedIfMatchOnAnExistingFlagChangesNothing() {
        assertThrows(PreconditionFailedException.class, () -> service.update(FLAG_ID, body(updateJson(
                "payments-api", OWNER, null, BOOLEAN_TRUE, null)), "abc").block());

        verify(featureFlags, never()).save(any());
    }

    @Test
    void invalidBodyIsReportedBeforeAMalformedIfMatchAndTheLookup() {
        assertThrows(FeatureFlagValidationException.class, () -> service.update(FLAG_ID, body(updateJson(
                "ab", OWNER, null, BOOLEAN_TRUE, null)), "abc").block());

        verify(featureFlags, never()).findFlagRowsById(any());
    }

    @Test
    void ownerChangeChecksTheNewOwnerAndEverySubmittedShareAgainstTheLocks() {
        stubRows(rows(FLAG_ID, OWNER, NAME, false, 1L));
        knownWorkspaces(OWNER, BILLING, SEARCH);
        noClash();
        stubWritesSucceed();

        service.update(FLAG_ID, body(updateJson("payments-api", BILLING, shares(SEARCH), BOOLEAN_TRUE, null)),
                null).block();

        ArgumentCaptor<Collection<UUID>> locked = collectionCaptor();
        verify(workspaces).lockAllByIdIn(locked.capture());
        assertEquals(Set.of(OWNER, BILLING, SEARCH), new HashSet<>(locked.getValue()));
        ArgumentCaptor<Collection<UUID>> targets = collectionCaptor();
        ArgumentCaptor<UUID> excluded = uuidCaptor();
        verify(featureFlags).findVisibleNameHolders(org.mockito.ArgumentMatchers.eq(NAME), excluded.capture(), any(),
                targets.capture());
        assertEquals(FLAG_ID, excluded.getValue());
        assertEquals(Set.of(BILLING, SEARCH), new HashSet<>(targets.getValue()));
    }

    @Test
    void ownerChangeToAKeptShareIsRefusedBeforeTheClashCheck() {
        stubRows(rows(FLAG_ID, OWNER, NAME, false, 1L, SEARCH));
        knownWorkspaces(OWNER, SEARCH);

        FeatureFlagSharingException failure = assertThrows(FeatureFlagSharingException.class,
                () -> service.update(FLAG_ID, body(updateJson("payments-api", SEARCH, shares(SEARCH),
                        BOOLEAN_TRUE, null)), null).block());

        assertEquals(0, failure.index());
        assertEquals(FeatureFlagSharingException.Code.SHARED_WITH_OWNER, failure.code());
        verify(featureFlags, never()).findVisibleNameHolders(anyString(), any(), any(), anyCollection());
        verify(featureFlags, never()).save(any());
    }

    @Test
    void nameChangeIsCheckedAgainstAKeptShareTargetThatHoldsTheName() {
        stubRows(rows(FLAG_ID, OWNER, "ORDERS", false, 1L, BILLING));
        knownWorkspaces(OWNER, BILLING);
        when(featureFlags.findVisibleNameHolders(anyString(), any(), any(), anyCollection()))
                .thenReturn(Flux.just(new VisibleFlag(UNKNOWN, SEARCH, BILLING)));

        FeatureFlagNameClashException failure = assertThrows(FeatureFlagNameClashException.class,
                () -> service.update(FLAG_ID, body(updateJson("payments-api", OWNER, shares(BILLING),
                        BOOLEAN_TRUE, null)), null).block());

        assertEquals(NAME, failure.name());
        assertEquals(BILLING, failure.workspaceId());
        ArgumentCaptor<Collection<UUID>> targets = collectionCaptor();
        verify(featureFlags).findVisibleNameHolders(anyString(), any(), any(), targets.capture());
        assertTrue(targets.getValue().contains(BILLING));
        verify(featureFlags, never()).save(any());
    }

    @Test
    void sharedUnchangedUpdateChecksNothingAndLocksNothing() {
        stubRows(rows(FLAG_ID, OWNER, NAME, false, 1L, SEARCH));
        stubWritesSucceed();

        StoredFeatureFlag stored = service.update(FLAG_ID, body(updateJson("payments-api", OWNER, shares(SEARCH),
                BOOLEAN_TRUE, null)), null).block();

        assertEquals(2L, stored.version());
        verify(workspaces, never()).lockAllByIdIn(any());
        verify(featureFlags, never()).findVisibleNameHolders(anyString(), any(), any(), anyCollection());
    }

    @Test
    void addedShareIsCheckedAgainstTheWorkspaceThatOwnsTheName() {
        stubRows(rows(FLAG_ID, OWNER, NAME, false, 1L));
        knownWorkspaces(OWNER, BILLING);
        when(featureFlags.findVisibleNameHolders(anyString(), any(), any(), anyCollection()))
                .thenReturn(Flux.just(new VisibleFlag(UNKNOWN, BILLING, BILLING)));

        FeatureFlagNameClashException failure = assertThrows(FeatureFlagNameClashException.class,
                () -> service.update(FLAG_ID, body(updateJson("payments-api", OWNER, shares(BILLING),
                        BOOLEAN_TRUE, null)), null).block());

        assertEquals(BILLING, failure.workspaceId());
        verify(featureFlags).findVisibleNameHolders(anyString(), any(), any(), anyCollection());
        verify(featureFlags, never()).save(any());
    }

    @Test
    void addedShareIsCheckedAgainstTheWorkspaceThatAlreadySharesTheName() {
        stubRows(rows(FLAG_ID, OWNER, NAME, false, 1L));
        knownWorkspaces(OWNER, BILLING);
        when(featureFlags.findVisibleNameHolders(anyString(), any(), any(), anyCollection()))
                .thenReturn(Flux.just(new VisibleFlag(UNKNOWN, SEARCH, BILLING)));

        FeatureFlagNameClashException failure = assertThrows(FeatureFlagNameClashException.class,
                () -> service.update(FLAG_ID, body(updateJson("payments-api", OWNER, shares(BILLING),
                        BOOLEAN_TRUE, null)), null).block());

        assertEquals(BILLING, failure.workspaceId());
        verify(featureFlags, never()).save(any());
    }

    @Test
    void repeatedShareInAnUpdateIsRefusedBeforeTheClashCheck() {
        stubRows(rows(FLAG_ID, OWNER, NAME, false, 1L));
        knownWorkspaces(OWNER, SEARCH);

        FeatureFlagSharingException failure = assertThrows(FeatureFlagSharingException.class,
                () -> service.update(FLAG_ID, body(updateJson("payments-api", OWNER, shares(SEARCH, SEARCH),
                        BOOLEAN_TRUE, null)), null).block());

        assertEquals(1, failure.index());
        assertEquals(FeatureFlagSharingException.Code.DUPLICATE, failure.code());
        verify(featureFlags, never()).findVisibleNameHolders(anyString(), any(), any(), anyCollection());
    }

    @Test
    void statusAndValueOnlyChangeTakesNoWorkspaceLock() {
        stubRows(rows(FLAG_ID, OWNER, NAME, false, 1L));
        stubWritesSucceed();

        service.update(FLAG_ID, body(updateJson("payments-api", OWNER, null, "{\"enabled\":false}", "true")),
                null).block();

        verify(workspaces, never()).lockAllByIdIn(any());
    }

    @Test
    void typeChangeRevalidatesTheValueAgainstTheNewTypeOnly() {
        stubRows(rows(FLAG_ID, OWNER, NAME, false, 1L));

        assertThrows(FeatureFlagValidationException.class, () -> service.update(FLAG_ID, body(typedUpdateJson(
                "payments-api", OWNER, null, "SCHEDULED", BOOLEAN_TRUE, null)), null).block());

        verify(featureFlags, never()).save(any());
    }

    @Test
    void addedShareLockSetContainsOnlyTheAddedWorkspace() {
        stubRows(rows(FLAG_ID, OWNER, NAME, false, 1L, SEARCH));
        knownWorkspaces(SEARCH, BILLING);
        noClash();
        stubWritesSucceed();

        service.update(FLAG_ID, body(updateJson("payments-api", OWNER, shares(SEARCH, BILLING), BOOLEAN_TRUE, null)),
                null).block();

        ArgumentCaptor<Collection<UUID>> locked = collectionCaptor();
        verify(workspaces).lockAllByIdIn(locked.capture());
        assertEquals(List.of(BILLING), List.copyOf(locked.getValue()));
    }

    private void stubRows(List<FeatureFlagRow> rows) {
        lenient().when(featureFlags.findFlagRowsById(FLAG_ID)).thenReturn(Flux.fromIterable(rows));
    }

    /** One row per share, or one row with empty share columns for a flag with no shares. */
    private static List<FeatureFlagRow> rows(UUID id, UUID owner, String name, boolean status, long version,
            UUID... shares) {
        if (shares.length == 0) {
            return List.of(flagRow(id, owner, name, status, version, null, null));
        }
        List<FeatureFlagRow> rows = new ArrayList<>();
        for (int index = 0; index < shares.length; index++) {
            rows.add(flagRow(id, owner, name, status, version, shares[index], index));
        }
        return rows;
    }

    private static FeatureFlagRow flagRow(UUID id, UUID owner, String name, boolean status, long version,
            UUID share, Integer position) {
        return new FeatureFlagRow(id, owner, ENV, "Dev", name, "Stored description", "BOOLEAN", Json.of(BOOLEAN_TRUE), status,
                version, CREATED, CREATED, share, position);
    }

    /** An update body of type BOOLEAN. */
    private static String updateJson(String name, UUID owner, String sharedWorkspaces, String valueJson,
            String status) {
        return typedUpdateJson(name, owner, sharedWorkspaces, "BOOLEAN", valueJson, status);
    }

    private static String typedUpdateJson(String name, UUID owner, String sharedWorkspaces, String type,
            String valueJson, String status) {
        String shared = sharedWorkspaces == null ? "" : ",\"sharedWorkspaces\":" + sharedWorkspaces;
        String statusPart = status == null ? "" : ",\"status\":" + status;
        return "{\"name\":\"" + name + "\",\"description\":\"Updated description\",\"workspaceId\":\"" + owner
                + "\",\"environmentId\":\"" + ENV + "\",\"type\":\"" + type + "\",\"value\":" + valueJson + shared + statusPart + "}";
    }

    private void knownWorkspaces(UUID... ids) {
        Set<UUID> known = new HashSet<>(List.of(ids));
        lenient().when(workspaces.lockAllByIdIn(anyCollection())).thenAnswer(invocation -> {
            Collection<UUID> requested = invocation.getArgument(0);
            return Flux.fromStream(requested.stream().distinct().filter(known::contains)
                    .map(id -> workspace(id, "Workspace " + id)));
        });
    }

    private void noClash() {
        lenient().when(featureFlags.findVisibleNameHolders(anyString(), any(), any(), anyCollection()))
                .thenReturn(Flux.empty());
    }

    private void stubWritesSucceed() {
        lenient().when(featureFlags.save(any(FeatureFlagEntity.class)))
                .thenAnswer(invocation -> Mono.just(saved(invocation.getArgument(0))));
        lenient().when(shareWriter.replace(any(UUID.class), anyList())).thenReturn(Mono.empty());
    }

    private static FeatureFlagEntity saved(FeatureFlagEntity entity) {
        return new FeatureFlagEntity(entity.id(), entity.workspaceId(), entity.environmentId(), entity.name(), entity.description(),
                entity.type(), entity.value(), entity.status(), entity.createdAt(), entity.updatedAt(),
                entity.version() + 1);
    }

    private static WorkspaceEntity workspace(UUID id, String name) {
        return new WorkspaceEntity(id, name, "description", DEFAULT_WORKFLOW, NOW, NOW, 1L);
    }

    private static String shares(UUID... ids) {
        StringBuilder text = new StringBuilder("[");
        for (int index = 0; index < ids.length; index++) {
            if (index > 0) {
                text.append(',');
            }
            text.append('"').append(ids[index]).append('"');
        }
        return text.append(']').toString();
    }

    private static String createJson(UUID owner, String sharedWorkspaces) {
        String shared = sharedWorkspaces == null ? "" : ",\"sharedWorkspaces\":" + sharedWorkspaces;
        return "{\"name\":\"payments-api\",\"description\":\"Payments API toggle\",\"workspaceId\":\"" + owner
                + "\",\"environmentId\":\"" + ENV + "\",\"type\":\"BOOLEAN\",\"value\":{\"enabled\":true}" + shared + "}";
    }

    private static JsonNode body(String json) {
        return JSON.readTree(json);
    }

    @SuppressWarnings("unchecked")
    private static ArgumentCaptor<List<UUID>> listCaptor() {
        return (ArgumentCaptor<List<UUID>>) (ArgumentCaptor<?>) ArgumentCaptor.forClass(List.class);
    }

    @SuppressWarnings("unchecked")
    private static ArgumentCaptor<Collection<UUID>> collectionCaptor() {
        return (ArgumentCaptor<Collection<UUID>>) (ArgumentCaptor<?>) ArgumentCaptor.forClass(Collection.class);
    }

    private static ArgumentCaptor<UUID> uuidCaptor() {
        return ArgumentCaptor.forClass(UUID.class);
    }
}
