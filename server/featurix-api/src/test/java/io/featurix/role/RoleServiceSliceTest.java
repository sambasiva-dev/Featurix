package io.featurix.role;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import io.featurix.config.WebJsonConfiguration;
import io.featurix.core.role.RoleRules;
import io.featurix.environment.entity.EnvironmentEntity;
import io.featurix.environment.repository.EnvironmentRepository;
import io.featurix.exception.ApiExceptionHandler;
import io.featurix.role.entity.RoleEntity;
import io.featurix.role.entity.RoleGrantRow;
import io.featurix.role.repository.RoleGrantInsert;
import io.featurix.role.repository.RoleGrantWriter;
import io.featurix.role.repository.RoleRepository;
import io.featurix.role.service.RoleService;
import io.r2dbc.spi.R2dbcDataIntegrityViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Slice tests for the role HTTP path: the real controller, exception handler, JSON codecs, service and mapper, with
 * the repositories, the grant writer, the transaction boundary and the clock replaced.
 */
@ExtendWith(MockitoExtension.class)
class RoleServiceSliceTest {

    private static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");
    private static final String COLLECTION_PATH = "/api/v1/roles";
    private static final UUID UNKNOWN_ID = UUID.fromString("99999999-9999-9999-9999-999999999999");
    private static final UUID DEVELOPER_ID = UUID.fromString("dddddddd-dddd-dddd-dddd-dddddddddddd");
    private static final UUID ENV_DEV = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID ENV_TEST = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final String VALID_BODY = "{\"name\":\"Auditor\",\"description\":\"Reads everything\"}";

    @Mock
    private RoleRepository roleRepository;

    @Mock
    private RoleGrantWriter roleGrantWriter;

    @Mock
    private EnvironmentRepository environmentRepository;

    @Mock
    private TransactionalOperator transactionalOperator;

    private JsonMapper jsonMapper;
    private WebTestClient client;

    @BeforeEach
    void setUp() {
        lenient().when(transactionalOperator.transactional(any(Mono.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        RoleService service = new RoleService(roleRepository, roleGrantWriter, environmentRepository,
                transactionalOperator, Clock.fixed(NOW, ZoneOffset.UTC));
        jsonMapper = WebJsonConfiguration.createJsonMapper();
        client = WebTestClient
                .bindToController(new RoleController(service, new RoleMapperImpl()))
                .controllerAdvice(new ApiExceptionHandler())
                .httpMessageCodecs(configurer -> WebJsonConfiguration.configureCodecs(configurer, jsonMapper))
                .build();
    }

    @Test
    void retrieveOfUnknownRoleReturns404() {
        when(roleRepository.findJoinedById(UNKNOWN_ID)).thenReturn(Flux.empty());

        client.get().uri(COLLECTION_PATH + "/" + UNKNOWN_ID)
                .exchange()
                .expectStatus().isNotFound()
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .jsonPath("$.title").isEqualTo("Role not found")
                .jsonPath("$.status").isEqualTo(404)
                .jsonPath("$.instance").isEqualTo(COLLECTION_PATH + "/" + UNKNOWN_ID);
    }

    @Test
    void notFoundProblemHasNoInternals() {
        when(roleRepository.findJoinedById(UNKNOWN_ID)).thenReturn(Flux.empty());

        byte[] body = client.get().uri(COLLECTION_PATH + "/" + UNKNOWN_ID)
                .exchange()
                .expectStatus().isNotFound()
                .expectBody()
                .returnResult()
                .getResponseBody();

        JsonNode problem = jsonMapper.readTree(body);
        assertEquals(404, problem.path("status").asInt());
        assertEquals(COLLECTION_PATH + "/" + UNKNOWN_ID, problem.path("instance").asString());
        assertFalse(problem.has("stackTrace"));
        assertFalse(problem.has("trace"));
        String detail = problem.path("detail").asString();
        assertFalse(detail.isBlank());
        assertFalse(detail.contains("Exception"));
        assertFalse(detail.contains("io.featurix"));
    }

    @Test
    void lockOrderIsRoleThenEnvironmentThenInsertOnCreate() {
        when(roleRepository.save(any(RoleEntity.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(environmentRepository.lockAll()).thenReturn(Flux.just(environment(ENV_DEV), environment(ENV_TEST)));
        when(roleGrantWriter.insertAll(any(UUID.class), anyList())).thenReturn(Mono.just(8L));
        when(roleRepository.findJoinedById(any(UUID.class))).thenAnswer(invocation -> Flux.just(new RoleGrantRow(
                invocation.getArgument(0), "Auditor", "Reads everything", NOW, NOW, 1L, null, null, null)));

        client.post().uri(COLLECTION_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(VALID_BODY)
                .exchange()
                .expectStatus().isCreated()
                .expectHeader().valueEquals("ETag", "\"1\"");

        InOrder order = inOrder(roleRepository, environmentRepository, roleGrantWriter);
        order.verify(roleRepository).save(any(RoleEntity.class));
        order.verify(environmentRepository).lockAll();
        ArgumentCaptor<List<RoleGrantInsert>> inserted = ArgumentCaptor.forClass(List.class);
        order.verify(roleGrantWriter).insertAll(any(UUID.class), inserted.capture());
        assertEquals(8, inserted.getValue().size());
        assertEquals(List.of(ENV_DEV, ENV_DEV, ENV_DEV, ENV_DEV, ENV_TEST, ENV_TEST, ENV_TEST, ENV_TEST),
                inserted.getValue().stream().map(RoleGrantInsert::environmentId).toList());
        assertEquals(RoleRules.DEFAULT_RESPONSIBILITIES.stream().map(r -> r.wireName()).toList(),
                inserted.getValue().subList(0, 4).stream().map(RoleGrantInsert::responsibility).toList());
    }

    @Test
    void duplicateKeyOnCreateAndUpdateIsMappedTo409() {
        when(roleRepository.save(any(RoleEntity.class)))
                .thenReturn(Mono.error(new DuplicateKeyException("ux_roles_name_lower")));
        when(roleRepository.findById(DEVELOPER_ID)).thenReturn(Mono.just(developer(1L)));

        client.post().uri(COLLECTION_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(VALID_BODY)
                .exchange()
                .expectStatus().isEqualTo(409)
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .jsonPath("$.title").isEqualTo("Role name conflict");
        verify(environmentRepository, never()).lockAll();
        verify(roleGrantWriter, never()).insertAll(any(UUID.class), anyList());

        client.put().uri(COLLECTION_PATH + "/" + DEVELOPER_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(VALID_BODY)
                .exchange()
                .expectStatus().isEqualTo(409)
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .jsonPath("$.title").isEqualTo("Role name conflict");
    }

    @Test
    void updateOfUnknownRoleReturns404() {
        when(roleRepository.findById(UNKNOWN_ID)).thenReturn(Mono.empty());

        client.put().uri(COLLECTION_PATH + "/" + UNKNOWN_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(VALID_BODY)
                .exchange()
                .expectStatus().isNotFound()
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON);
        verify(roleRepository, never()).save(any(RoleEntity.class));
    }

    @Test
    void changingOnlyTheCaseOfAdminsNameIsRefused() {
        when(roleRepository.findById(RoleRules.ADMIN_ID)).thenReturn(Mono.just(admin(1L)));

        for (String name : List.of("ADMIN", "administrator")) {
            client.put().uri(COLLECTION_PATH + "/" + RoleRules.ADMIN_ID)
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue("{\"name\":\"" + name + "\",\"description\":\"Full access\"}")
                    .exchange()
                    .expectStatus().isEqualTo(409)
                    .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .expectBody()
                    .jsonPath("$.detail").value(detail -> assertTrue(
                            detail.toString().contains("name of Admin cannot be changed")));
        }
        verify(roleRepository, never()).save(any(RoleEntity.class));
    }

    @Test
    void exhaustedUpdateRetriesReturn409ConcurrentUpdateConflict() {
        AtomicInteger saves = new AtomicInteger();
        when(roleRepository.findById(DEVELOPER_ID)).thenReturn(Mono.just(developer(1L)));
        when(roleRepository.save(any(RoleEntity.class))).thenAnswer(invocation -> Mono.defer(() -> {
            saves.incrementAndGet();
            return Mono.error(new OptimisticLockingFailureException("stale"));
        }));

        client.put().uri(COLLECTION_PATH + "/" + DEVELOPER_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(VALID_BODY)
                .exchange()
                .expectStatus().isEqualTo(409)
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .jsonPath("$.title").isEqualTo("Concurrent update conflict");

        assertEquals(11, saves.get());
        verify(transactionalOperator, times(11)).transactional(any(Mono.class));
    }

    @Test
    void staleTagIsReportedBeforeALockedAdminName() {
        when(roleRepository.findById(RoleRules.ADMIN_ID)).thenReturn(Mono.just(admin(2L)));

        client.put().uri(COLLECTION_PATH + "/" + RoleRules.ADMIN_ID)
                .header("If-Match", "\"1\"")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"Administrator\",\"description\":\"Full access\"}")
                .exchange()
                .expectStatus().isEqualTo(412)
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON);
        verify(roleRepository, never()).save(any(RoleEntity.class));
    }

    @Test
    void lockedAdminNameIsReportedBeforeADuplicateName() {
        lenient().when(roleRepository.save(any(RoleEntity.class)))
                .thenReturn(Mono.error(new DuplicateKeyException("ux_roles_name_lower")));
        when(roleRepository.findById(RoleRules.ADMIN_ID)).thenReturn(Mono.just(admin(1L)));

        client.put().uri(COLLECTION_PATH + "/" + RoleRules.ADMIN_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"Developer\",\"description\":\"Full access\"}")
                .exchange()
                .expectStatus().isEqualTo(409)
                .expectBody()
                .jsonPath("$.title").isEqualTo("Role name locked")
                .jsonPath("$.detail").value(detail -> assertTrue(
                        detail.toString().contains("name of Admin cannot be changed")));
        verify(roleRepository, never()).save(any(RoleEntity.class));
    }

    @Test
    void deleteOfUnknownRoleReturns404() {
        when(roleRepository.removeById(UNKNOWN_ID)).thenReturn(Mono.just(0L));
        when(roleRepository.existsById(UNKNOWN_ID)).thenReturn(Mono.just(false));

        client.delete().uri(COLLECTION_PATH + "/" + UNKNOWN_ID)
                .exchange()
                .expectStatus().isNotFound()
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void unknownRoleIsReportedBeforeAStaleTagOnDelete() {
        when(roleRepository.deleteByIdAndVersion(UNKNOWN_ID, 1L)).thenReturn(Mono.just(0L));
        when(roleRepository.existsById(UNKNOWN_ID)).thenReturn(Mono.just(false));

        client.delete().uri(COLLECTION_PATH + "/" + UNKNOWN_ID)
                .header("If-Match", "\"1\"")
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void deleteOfAdminIsRefusedWithoutIssuingADelete() {
        when(roleRepository.findById(RoleRules.ADMIN_ID)).thenReturn(Mono.just(admin(1L)));

        client.delete().uri(COLLECTION_PATH + "/" + RoleRules.ADMIN_ID)
                .exchange()
                .expectStatus().isEqualTo(409)
                .expectBody()
                .jsonPath("$.detail").value(detail -> assertTrue(
                        detail.toString().contains("Admin cannot be deleted")));
        verify(roleRepository, never()).removeById(any(UUID.class));
        verify(roleRepository, never()).deleteByIdAndVersion(any(UUID.class), anyLong());
    }

    @Test
    void addToUnknownRoleReturns404() {
        when(roleRepository.lockById(UNKNOWN_ID)).thenReturn(Mono.empty());

        client.put().uri(grantPath(UNKNOWN_ID, "Edit-Flag", ENV_DEV))
                .exchange()
                .expectStatus().isNotFound()
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON);
        verify(environmentRepository, never()).lockAllByIdIn(any());
        verify(roleGrantWriter, never()).insert(any(UUID.class), any(), any(UUID.class));
    }

    @Test
    void foreignKeyViolationOnGrantInsertIsMappedToUnknownEnvironment() {
        grantAddArranged(Mono.error(violation("fk_role_grants_environment")));

        client.put().uri(grantPath(DEVELOPER_ID, "Edit-Flag", ENV_DEV))
                .exchange()
                .expectStatus().isNotFound()
                .expectBody()
                .jsonPath("$.title").isEqualTo("Environment not found");
    }

    @Test
    void foreignKeyViolationOfAnotherConstraintIsNotMappedToUnknownEnvironment() {
        grantAddArranged(Mono.error(violation("fk_role_grants_role")));

        client.put().uri(grantPath(DEVELOPER_ID, "Edit-Flag", ENV_DEV))
                .exchange()
                .expectStatus().isEqualTo(500)
                .expectBody()
                .jsonPath("$.title").isEqualTo("Internal Server Error");
    }

    @Test
    void lockOrderIsRoleThenEnvironmentThenInsert() {
        grantAddArranged(Mono.just(1L));
        when(roleRepository.save(any(RoleEntity.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        client.put().uri(grantPath(DEVELOPER_ID, "Edit-Flag", ENV_DEV))
                .exchange()
                .expectStatus().isOk();

        InOrder order = inOrder(roleRepository, environmentRepository, roleGrantWriter);
        order.verify(roleRepository).lockById(DEVELOPER_ID);
        order.verify(environmentRepository).lockAllByIdIn(List.of(ENV_DEV));
        order.verify(roleGrantWriter).insert(DEVELOPER_ID, "Edit-Flag", ENV_DEV);
    }

    @Test
    void repeatedGrantAddAndRemoveNeverSaveTheRole() {
        grantAddArranged(Mono.just(0L));

        client.put().uri(grantPath(DEVELOPER_ID, "Edit-Flag", ENV_DEV))
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("ETag", "\"1\"");
        verify(roleRepository, never()).save(any(RoleEntity.class));
    }

    @Test
    void newGrantAddSavesTheRoleOnceWithTheLockedVersion() {
        grantAddArranged(Mono.just(1L));
        when(roleRepository.save(any(RoleEntity.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        client.put().uri(grantPath(DEVELOPER_ID, "Edit-Flag", ENV_DEV))
                .exchange()
                .expectStatus().isOk();

        ArgumentCaptor<RoleEntity> saved = ArgumentCaptor.forClass(RoleEntity.class);
        verify(roleRepository, times(1)).save(saved.capture());
        assertEquals(1L, saved.getValue().version());
        assertEquals(NOW, saved.getValue().updatedAt());
    }

    @Test
    void repeatedGrantRemoveNeverSavesTheRoleAndARemovalSavesItOnce() {
        when(roleRepository.lockById(DEVELOPER_ID)).thenReturn(Mono.just(developer(1L)));
        when(environmentRepository.existsById(ENV_DEV)).thenReturn(Mono.just(true));
        when(roleGrantWriter.delete(DEVELOPER_ID, "Edit-Flag", ENV_DEV)).thenReturn(Mono.just(0L), Mono.just(1L));
        when(roleRepository.save(any(RoleEntity.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        lenient().when(roleRepository.findJoinedById(DEVELOPER_ID)).thenReturn(Flux.just(new RoleGrantRow(
                DEVELOPER_ID, "Developer", "Builds things", NOW, NOW, 1L, null, null, null)));

        client.delete().uri(grantPath(DEVELOPER_ID, "Edit-Flag", ENV_DEV)).exchange().expectStatus().isOk();
        verify(roleRepository, never()).save(any(RoleEntity.class));

        client.delete().uri(grantPath(DEVELOPER_ID, "Edit-Flag", ENV_DEV)).exchange().expectStatus().isOk();
        verify(roleRepository, times(1)).save(any(RoleEntity.class));
    }

    @Test
    void removeFromUnknownRoleReturns404() {
        when(roleRepository.lockById(UNKNOWN_ID)).thenReturn(Mono.empty());

        client.delete().uri(grantPath(UNKNOWN_ID, "Edit-Flag", ENV_DEV))
                .exchange()
                .expectStatus().isNotFound()
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON);
        verify(roleGrantWriter, never()).delete(any(UUID.class), any(), any(UUID.class));
    }

    @Test
    void removeOnUnknownEnvironmentReturns404() {
        when(roleRepository.lockById(DEVELOPER_ID)).thenReturn(Mono.just(developer(1L)));
        when(environmentRepository.existsById(UNKNOWN_ID)).thenReturn(Mono.just(false));

        client.delete().uri(grantPath(DEVELOPER_ID, "Edit-Flag", UNKNOWN_ID))
                .exchange()
                .expectStatus().isNotFound()
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .jsonPath("$.title").isEqualTo("Environment not found");
        verify(roleGrantWriter, never()).delete(any(UUID.class), any(), any(UUID.class));
    }

    @Test
    void staleTagIsReportedBeforeAdminProtectionOnGrantRemoval() {
        when(roleRepository.lockById(RoleRules.ADMIN_ID)).thenReturn(Mono.just(admin(1L)));
        when(environmentRepository.existsById(ENV_DEV)).thenReturn(Mono.just(true));

        client.delete().uri(grantPath(RoleRules.ADMIN_ID, "Manage-Flag", ENV_DEV))
                .header("If-Match", "\"2\"")
                .exchange()
                .expectStatus().isEqualTo(412);
        verify(roleGrantWriter, never()).delete(any(UUID.class), any(), any(UUID.class));
        verify(roleRepository, never()).save(any(RoleEntity.class));
    }

    @Test
    void removalPrecedenceFollowsThePublishedOrder() {
        when(roleRepository.lockById(DEVELOPER_ID)).thenReturn(Mono.just(developer(1L)));
        when(roleRepository.lockById(RoleRules.ADMIN_ID)).thenReturn(Mono.just(admin(1L)));
        when(environmentRepository.existsById(ENV_DEV)).thenReturn(Mono.just(true));
        when(environmentRepository.existsById(UNKNOWN_ID)).thenReturn(Mono.just(false));

        // unknown responsibility and unknown environment: the responsibility is reported
        removeExpecting(DEVELOPER_ID, "Delete-Flag", UNKNOWN_ID, null, 404, "Responsibility not found");
        // unknown environment and stale tag: the environment is reported
        removeExpecting(DEVELOPER_ID, "Edit-Flag", UNKNOWN_ID, "\"9\"", 404, "Environment not found");
        // stale tag and Admin: the stale tag is reported
        removeExpecting(RoleRules.ADMIN_ID, "Edit-Flag", ENV_DEV, "\"2\"", 412, "Precondition failed");
        // Admin with an unknown environment: the environment is reported
        removeExpecting(RoleRules.ADMIN_ID, "Edit-Flag", UNKNOWN_ID, null, 404, "Environment not found");
        // Admin alone: the refusal
        removeExpecting(RoleRules.ADMIN_ID, "Edit-Flag", ENV_DEV, null, 409, "Admin role grants locked");

        verify(roleGrantWriter, never()).delete(any(UUID.class), any(), any(UUID.class));
    }

    @Test
    void adminGrantRemovalNeverReachesTheWriter() {
        when(roleRepository.lockById(RoleRules.ADMIN_ID)).thenReturn(Mono.just(admin(1L)));
        when(environmentRepository.existsById(ENV_DEV)).thenReturn(Mono.just(true));
        when(environmentRepository.existsById(ENV_TEST)).thenReturn(Mono.just(true));

        for (UUID environment : List.of(ENV_DEV, ENV_TEST)) {
            client.delete().uri(grantPath(RoleRules.ADMIN_ID, "Manage-Flag", environment))
                    .exchange()
                    .expectStatus().isEqualTo(409)
                    .expectBody()
                    .jsonPath("$.detail").value(detail -> assertTrue(
                            detail.toString().contains("Admin cannot lose grants")));
        }
        verify(roleGrantWriter, never()).delete(any(UUID.class), any(), any(UUID.class));
        verify(roleRepository, never()).save(any(RoleEntity.class));
    }

    private void removeExpecting(UUID roleId, String responsibility, UUID environmentId, String ifMatch, int status,
            String title) {
        WebTestClient.RequestHeadersSpec<?> request = client.delete().uri(grantPath(roleId, responsibility,
                environmentId));
        if (ifMatch != null) {
            request = request.header("If-Match", ifMatch);
        }
        request.exchange()
                .expectStatus().isEqualTo(status)
                .expectBody()
                .jsonPath("$.title").isEqualTo(title);
    }

    private void grantAddArranged(Mono<Long> insertResult) {
        when(roleRepository.lockById(DEVELOPER_ID)).thenReturn(Mono.just(developer(1L)));
        when(environmentRepository.lockAllByIdIn(List.of(ENV_DEV))).thenReturn(Flux.just(environment(ENV_DEV)));
        when(roleGrantWriter.insert(DEVELOPER_ID, "Edit-Flag", ENV_DEV)).thenReturn(insertResult);
        lenient().when(roleRepository.findJoinedById(DEVELOPER_ID)).thenReturn(Flux.just(new RoleGrantRow(
                DEVELOPER_ID, "Developer", "Builds things", NOW, NOW, 1L, "Edit-Flag", ENV_DEV, "env-1")));
    }

    private static R2dbcDataIntegrityViolationException violation(String constraint) {
        return new R2dbcDataIntegrityViolationException("violates foreign key constraint \"" + constraint + "\"",
                "23503", 0);
    }

    private static String grantPath(UUID roleId, String responsibility, UUID environmentId) {
        return COLLECTION_PATH + "/" + roleId + "/grants/" + responsibility + "/environments/" + environmentId;
    }

    private static RoleEntity admin(long version) {
        return new RoleEntity(RoleRules.ADMIN_ID, "Admin", "Full access", NOW, NOW, version);
    }

    private static RoleEntity developer(long version) {
        return new RoleEntity(DEVELOPER_ID, "Developer", "Builds things", NOW, NOW, version);
    }

    private static EnvironmentEntity environment(UUID id) {
        return new EnvironmentEntity(id, "env-" + id.toString().charAt(0), null, NOW, NOW, 1L);
    }
}
