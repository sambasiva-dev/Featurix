package io.featurix.environment.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import io.featurix.core.environment.ConcurrentEnvironmentUpdateException;
import io.featurix.core.environment.DuplicateEnvironmentNameException;
import io.featurix.core.environment.Environment;
import io.featurix.environment.EnvironmentMapperImpl;
import io.featurix.core.environment.EnvironmentNotFoundException;
import io.featurix.core.exception.PreconditionFailedException;
import io.featurix.environment.entity.EnvironmentEntity;
import io.featurix.environment.model.EnvironmentRequest;
import io.featurix.environment.model.EnvironmentResponse;
import io.featurix.environment.repository.EnvironmentRepository;
import io.featurix.workflow.service.WorkflowService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@ExtendWith(MockitoExtension.class)
class EnvironmentServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-26T12:00:00Z");
    private static final Instant CREATED_AT = Instant.parse("2026-12-26T00:00:00Z");
    private static final Instant UPDATED_AT = Instant.parse("2026-12-26T01:00:00Z");
    private static final UUID ENVIRONMENT_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");

    @Mock
    private EnvironmentRepository repository;

    @Mock
    private Clock clock;

    @Mock
    private WorkflowService workflowService;

    @Mock
    private io.featurix.featureflag.service.FeatureFlagService featureFlagService;

    private EnvironmentService service;

    @BeforeEach
    void setUp() {
        service = new EnvironmentService(repository, clock, new EnvironmentMapperImpl(), workflowService,
                featureFlagService);
        org.mockito.Mockito.lenient().when(featureFlagService.namesUsingEnvironment(any())).thenReturn(Mono.just(List.of()));
    }

    @Test
    void createGeneratesUuidUsesOneClockInstantAndStartsAtVersionOne() {
        org.mockito.Mockito.when(clock.instant()).thenReturn(NOW);
        org.mockito.Mockito.when(repository.save(org.mockito.ArgumentMatchers.any(EnvironmentEntity.class)))
                .thenAnswer(invocation -> stored(invocation.getArgument(0)));

        Environment created = service.create(new EnvironmentRequest("QA", "Quality assurance")).block();

        ArgumentCaptor<EnvironmentEntity> entityCaptor = ArgumentCaptor.forClass(EnvironmentEntity.class);
        org.mockito.Mockito.verify(repository).save(entityCaptor.capture());
        org.mockito.Mockito.verify(clock).instant();

        EnvironmentEntity saved = entityCaptor.getValue();
        assertEquals(7, saved.id().version());
        assertEquals(2, saved.id().variant());
        assertEquals("QA", saved.name());
        assertEquals("Quality assurance", saved.description());
        assertEquals(NOW, saved.createdAt());
        assertEquals(NOW, saved.updatedAt());
        assertEquals(0L, saved.version());

        assertNotNull(created);
        assertEquals(saved.id(), created.id());
        assertEquals("QA", created.name());
        assertEquals("Quality assurance", created.description());
        assertEquals(NOW, created.createdAt());
        assertEquals(NOW, created.updatedAt());
        assertEquals(1L, created.version());
    }

    @Test
    void createAssignsIncreasingTimeOrderedIds() {
        org.mockito.Mockito.when(clock.instant()).thenReturn(NOW);
        org.mockito.Mockito.when(repository.save(org.mockito.ArgumentMatchers.any(EnvironmentEntity.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        long before = System.currentTimeMillis();

        String first = service.create(new EnvironmentRequest("A", null)).block().id().toString();
        String second = service.create(new EnvironmentRequest("B", null)).block().id().toString();

        long embedded = UUID.fromString(first).getMostSignificantBits() >>> 16;
        org.junit.jupiter.api.Assertions.assertTrue(embedded >= before && embedded <= System.currentTimeMillis());
        org.junit.jupiter.api.Assertions.assertTrue(first.compareTo(second) < 0);
    }

    @Test
    void createPropagatesDuplicateNameException() {
        org.mockito.Mockito.when(clock.instant()).thenReturn(NOW);
        org.mockito.Mockito.when(repository.save(org.mockito.ArgumentMatchers.any(EnvironmentEntity.class)))
                .thenReturn(Mono.error(new DuplicateKeyException("ux_environments_name")));

        DuplicateEnvironmentNameException exception = assertThrows(DuplicateEnvironmentNameException.class,
                () -> service.create(new EnvironmentRequest("Dev", null)).block());

        assertEquals("Dev", exception.name());
    }

    @Test
    void listMapsRepositoryRowsInRepositoryOrder() {
        EnvironmentEntity stage = new EnvironmentEntity(ENVIRONMENT_ID, "Stage", "Staging", CREATED_AT, UPDATED_AT, 2L);
        EnvironmentEntity dev = new EnvironmentEntity(UUID.randomUUID(), "Dev", null, CREATED_AT, CREATED_AT, 1L);
        org.mockito.Mockito.when(repository.findAllByOrderByNameAsc())
                .thenReturn(Flux.just(stage, dev));

        List<EnvironmentResponse> responses = service.list().collectList().block();

        assertEquals(2, responses.size());
        EnvironmentResponse first = responses.get(0);
        assertEquals(ENVIRONMENT_ID, first.id());
        assertEquals("Stage", first.name());
        assertEquals("Staging", first.description());
        assertEquals(CREATED_AT, first.createdAt());
        assertEquals(UPDATED_AT, first.updatedAt());

        EnvironmentResponse second = responses.get(1);
        assertEquals("Dev", second.name());
        assertNull(second.description());
        org.mockito.Mockito.verify(repository).findAllByOrderByNameAsc();
    }

    @Test
    void getReturnsMappedEnvironmentIncludingVersion() {
        EnvironmentEntity entity = new EnvironmentEntity(
                ENVIRONMENT_ID, "Stage", "Staging", CREATED_AT, UPDATED_AT, 3L);
        org.mockito.Mockito.when(repository.findById(ENVIRONMENT_ID)).thenReturn(Mono.just(entity));

        Environment environment = service.get(ENVIRONMENT_ID).block();

        assertEquals(new Environment(ENVIRONMENT_ID, "Stage", "Staging", CREATED_AT, UPDATED_AT, 3L), environment);
    }

    @Test
    void getUnknownIdRaisesEnvironmentNotFound() {
        UUID unknownId = UUID.randomUUID();
        org.mockito.Mockito.when(repository.findById(unknownId)).thenReturn(Mono.empty());

        EnvironmentNotFoundException exception = assertThrows(EnvironmentNotFoundException.class,
                () -> service.get(unknownId).block());

        assertEquals(unknownId, exception.environmentId());
    }

    @Test
    void updateWithMatchingIfMatchSavesReadVersionAndKeepsCreationTime() {
        when(clock.instant()).thenReturn(NOW);
        when(repository.findById(ENVIRONMENT_ID)).thenReturn(Mono.just(row(1L)));
        when(repository.save(any(EnvironmentEntity.class))).thenAnswer(call -> stored(call.getArgument(0)));

        Environment result = service.update(ENVIRONMENT_ID, new EnvironmentRequest("Production", "Live"), "\"1\"")
                .block();

        assertEquals(new Environment(ENVIRONMENT_ID, "Production", "Live", CREATED_AT, NOW, 2L), result);
    }

    @Test
    void updateWithoutIfMatchRereadsAfterConcurrentChange() {
        when(clock.instant()).thenReturn(NOW);
        when(repository.findById(ENVIRONMENT_ID)).thenReturn(Mono.just(row(1L)), Mono.just(row(2L)));
        when(repository.save(any(EnvironmentEntity.class)))
                .thenReturn(Mono.error(new OptimisticLockingFailureException("changed")))
                .thenAnswer(call -> stored(call.getArgument(0)));

        Environment result = service.update(ENVIRONMENT_ID, new EnvironmentRequest("QA", null), null).block();

        assertEquals(3L, result.version());
        verify(repository, times(2)).findById(ENVIRONMENT_ID);
    }

    @Test
    void updateWithoutIfMatchGivesUpAfterTenRetries() {
        when(clock.instant()).thenReturn(NOW);
        when(repository.findById(ENVIRONMENT_ID)).thenReturn(Mono.just(row(1L)));
        when(repository.save(any(EnvironmentEntity.class)))
                .thenReturn(Mono.error(new OptimisticLockingFailureException("changed")));

        assertThrows(ConcurrentEnvironmentUpdateException.class,
                () -> service.update(ENVIRONMENT_ID, new EnvironmentRequest("QA", null), null).block());

        verify(repository, times(11)).save(any(EnvironmentEntity.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "1", "W/\"1\"", "\"abc\"", "\"1\", \"2\"", "*-", "\"-1\"", "\"01x\""})
    void updateWithMalformedIfMatchRaisesPreconditionFailed(String malformedIfMatch) {
        assertThrows(PreconditionFailedException.class, () -> service.update(
                ENVIRONMENT_ID, new EnvironmentRequest("QA", null), malformedIfMatch).block());

        verifyNoInteractions(repository);
    }

    @Test
    void updateWithStaleIfMatchRaisesPreconditionFailedWithoutSaving() {
        when(repository.findById(ENVIRONMENT_ID)).thenReturn(Mono.just(row(2L)));

        assertThrows(PreconditionFailedException.class, () -> service.update(
                ENVIRONMENT_ID, new EnvironmentRequest("QA", null), "\"1\"").block());

        verify(repository, never()).save(any(EnvironmentEntity.class));
    }

    @Test
    void updateThatLosesARaceWithIfMatchRaisesPreconditionFailed() {
        when(clock.instant()).thenReturn(NOW);
        when(repository.findById(ENVIRONMENT_ID)).thenReturn(Mono.just(row(1L)));
        when(repository.save(any(EnvironmentEntity.class)))
                .thenReturn(Mono.error(new OptimisticLockingFailureException("changed")));
        when(repository.existsById(ENVIRONMENT_ID)).thenReturn(Mono.just(true));

        assertThrows(PreconditionFailedException.class, () -> service.update(
                ENVIRONMENT_ID, new EnvironmentRequest("QA", null), "\"1\"").block());
    }

    @Test
    void updateOfUnknownIdRaisesEnvironmentNotFound() {
        when(repository.findById(ENVIRONMENT_ID)).thenReturn(Mono.empty());

        assertThrows(EnvironmentNotFoundException.class, () -> service.update(
                ENVIRONMENT_ID, new EnvironmentRequest("QA", null), "\"1\"").block());
    }

    @Test
    void updatePropagatesDuplicateNameException() {
        when(clock.instant()).thenReturn(NOW);
        when(repository.findById(ENVIRONMENT_ID)).thenReturn(Mono.just(row(1L)));
        when(repository.save(any(EnvironmentEntity.class)))
                .thenReturn(Mono.error(new DuplicateKeyException("ux_environments_name")));

        DuplicateEnvironmentNameException exception = assertThrows(DuplicateEnvironmentNameException.class,
                () -> service.update(ENVIRONMENT_ID, new EnvironmentRequest("Dev", null), "\"1\"").block());

        assertEquals("Dev", exception.name());
    }

    @Test
    void deleteWithMatchingIfMatchDeletesThatVersionOnly() {
        when(repository.deleteByIdAndVersion(ENVIRONMENT_ID, 1L)).thenReturn(Mono.just(1L));

        service.delete(ENVIRONMENT_ID, "\"1\"").block();

        verify(repository).deleteByIdAndVersion(ENVIRONMENT_ID, 1L);
        verify(repository, never()).existsById(ENVIRONMENT_ID);
    }

    @Test
    void deleteWithoutIfMatchIsUnconditional() {
        when(repository.removeById(ENVIRONMENT_ID)).thenReturn(Mono.just(1L));

        service.delete(ENVIRONMENT_ID, null).block();

        verify(repository).removeById(ENVIRONMENT_ID);
    }

    @Test
    void deleteOfUnknownIdRaisesEnvironmentNotFound() {
        when(repository.removeById(ENVIRONMENT_ID)).thenReturn(Mono.just(0L));
        when(repository.existsById(ENVIRONMENT_ID)).thenReturn(Mono.just(false));

        assertThrows(EnvironmentNotFoundException.class, () -> service.delete(ENVIRONMENT_ID, null).block());
    }

    @Test
    void deleteWithStaleVersionRaisesPreconditionFailedWhenRowExists() {
        when(repository.deleteByIdAndVersion(ENVIRONMENT_ID, 1L)).thenReturn(Mono.just(0L));
        when(repository.existsById(ENVIRONMENT_ID)).thenReturn(Mono.just(true));

        assertThrows(PreconditionFailedException.class, () -> service.delete(ENVIRONMENT_ID, "\"1\"").block());
    }

    @Test
    void deleteWithMalformedIfMatchRaisesPreconditionFailedWithoutCallingRepository() {
        assertThrows(PreconditionFailedException.class, () -> service.delete(ENVIRONMENT_ID, "1").block());

        verifyNoInteractions(repository);
    }

    private static EnvironmentEntity row(long version) {
        return new EnvironmentEntity(ENVIRONMENT_ID, "Stage", "Staging", CREATED_AT, CREATED_AT, version);
    }

    /** Mimics the repository: a saved entity comes back with the next version. */
    private static Mono<EnvironmentEntity> stored(EnvironmentEntity entity) {
        return Mono.just(new EnvironmentEntity(entity.id(), entity.name(), entity.description(),
                entity.createdAt(), entity.updatedAt(), entity.version() + 1));
    }
}
