package io.featurix.featureflag.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import io.featurix.config.WebJsonConfiguration;
import io.featurix.core.workspace.WorkspaceRules;
import io.featurix.exception.ApiExceptionHandler;
import io.featurix.featureflag.mapper.FeatureFlagMapperImpl;
import io.featurix.featureflag.repository.FeatureFlagEntity;
import io.featurix.featureflag.repository.FeatureFlagRepository;
import io.featurix.featureflag.repository.FeatureFlagRow;
import io.featurix.featureflag.repository.FeatureFlagShareWriter;
import io.featurix.featureflag.repository.VisibleFlag;
import io.featurix.featureflag.service.FeatureFlagService;
import io.featurix.workspace.entity.WorkspaceEntity;
import io.featurix.workspace.repository.WorkspaceRepository;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Contract tests for the feature flag endpoints over the real controller, the production JSON codecs, the validator and
 * the exception handler, with the real service and core. The repositories and the share writer are mocked, so each
 * rejected write also proves that nothing reached the save. The test identifiers in the comments are those of
 * {@code test-plan.md}.
 */
@ExtendWith(MockitoExtension.class)
class FeatureFlagControllerContractTest {

    private static final Instant NOW = Instant.parse("2026-12-28T12:00:00Z");
    private static final Instant CREATED = Instant.parse("2026-12-01T09:00:00Z");
    private static final String PATH = "/api/v1/features";
    private static final UUID ENV = UUID.fromString("66666666-6666-6666-6666-666666666666");
    private static final UUID PAYMENTS = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID SEARCH = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID BILLING = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID UNKNOWN = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID DEFAULT_WORKFLOW = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final UUID GLOBAL = WorkspaceRules.GLOBAL_ID;
    private static final UUID FLAG_ID = UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff");
    private static final UUID PAY_API = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000001");
    private static final UUID SHARED_TOGGLE = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000002");
    private static final UUID CORE_TOGGLE = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000003");
    private static final String DESCRIPTION = description("Payments API toggle");
    private static final String BOOLEAN = type("BOOLEAN", "{\"enabled\":true}");

    @Mock
    private FeatureFlagRepository featureFlags;

    @Mock
    private WorkspaceRepository workspaces;

    @Mock
    private io.featurix.environment.repository.EnvironmentRepository environments;

    @Mock
    private FeatureFlagShareWriter shareWriter;

    private JsonMapper jsonMapper;
    private LocalValidatorFactoryBean validator;
    private WebTestClient client;

    @BeforeEach
    void setUp() {
        // The transaction boundary passes its work straight through, as in the service unit test.
        TransactionalOperator transactionalOperator = Mockito.mock(TransactionalOperator.class,
                invocation -> invocation.getArgument(0));
        FeatureFlagService service = new FeatureFlagService(featureFlags, workspaces, environments, shareWriter,
                transactionalOperator, Clock.fixed(NOW, ZoneOffset.UTC));
        lenient().when(environments.lockAllByIdIn(anyCollection())).thenAnswer(invocation -> Flux.fromIterable(
                ((Collection<UUID>) invocation.getArgument(0)).stream().distinct().map(id ->
                        new io.featurix.environment.entity.EnvironmentEntity(id, "Dev", "d", NOW, NOW, 1L)).toList()));
        jsonMapper = WebJsonConfiguration.createJsonMapper();
        validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        client = WebTestClient
                .bindToController(new FeatureFlagController(service, new FeatureFlagMapperImpl()))
                .controllerAdvice(new ApiExceptionHandler())
                .validator(validator)
                .httpMessageCodecs(configurer -> WebJsonConfiguration.configureCodecs(configurer, jsonMapper))
                .build();
    }

    @AfterEach
    void tearDown() {
        validator.close();
    }

    // HTTP-01
    @Test
    void createSucceedsWithLocationEtagOneAndExactlyTheElevenProperties() {
        acceptWrites(PAYMENTS);

        EntityExchangeResult<byte[]> result = exchange(post(flag(name("payments-api"), DESCRIPTION,
                owner(PAYMENTS), BOOLEAN)), 201);

        JsonNode json = json(result);
        assertEquals("\"1\"", result.getResponseHeaders().getETag());
        assertEquals(PATH + "/" + json.path("id").asString(), result.getResponseHeaders().getLocation().getPath());
        assertEquals(Set.of("id", "name", "description", "workspaceId", "environment", "sharedWorkspaces", "type", "value",
                "status", "createdAt", "updatedAt"), propertyNames(json));
        assertEquals("PAYMENTS-API", json.path("name").asString());
        assertEquals(0, json.path("sharedWorkspaces").size());
        assertEquals(json.path("createdAt").asString(), json.path("updatedAt").asString());
    }

    // HTTP-02
    @Test
    void createWithoutWorkspaceIsRejectedBeforeAnyWorkspaceRead() {
        JsonNode problem = rejected(post(flag(name("payments-api"), DESCRIPTION, BOOLEAN)), 400);

        assertError(problem, "workspaceId", "REQUIRED");
        assertNothingStored();
        verifyNoInteractions(workspaces);
    }

    // HTTP-03
    @Test
    void createWithUnknownOwnerIsRejectedWithUnknownWorkspace() {
        knownWorkspaces();

        JsonNode problem = rejected(post(flag(name("payments-api"), DESCRIPTION, owner(UNKNOWN), BOOLEAN)), 400);

        assertError(problem, "workspaceId", "UNKNOWN_WORKSPACE");
        assertNothingStored();
    }

    // HTTP-04
    @Test
    void createWithMalformedOwnerIsRejected() {
        JsonNode problem = rejected(post(flag(name("payments-api"), DESCRIPTION, owner("not-a-uuid"), BOOLEAN)), 400);

        assertErrorOn(problem, "workspaceId");
        assertNothingStored();
        verifyNoInteractions(workspaces);
    }

    // HTTP-05
    @Test
    void createWithWorkspaceNameInsteadOfIdentifierIsRejected() {
        JsonNode problem = rejected(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS), BOOLEAN,
                "\"workspaceName\":\"Payments team\"")), 400);

        assertErrorOn(problem, "workspaceName");
        assertNothingStored();
    }

    // HTTP-06
    @Test
    void createOwnedByGlobalSucceedsWithGlobalAsOwner() {
        acceptWrites(GLOBAL);

        JsonNode json = json(exchange(post(flag(name("core-toggle"), DESCRIPTION, owner(GLOBAL), BOOLEAN)), 201));

        assertEquals(GLOBAL.toString(), json.path("workspaceId").asString());
    }

    // HTTP-07
    @Test
    void createSharedWithTwoWorkspacesReturnsThemInSubmittedOrder() {
        acceptWrites(PAYMENTS, SEARCH, BILLING);

        JsonNode json = json(exchange(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS), BOOLEAN,
                shares(SEARCH, BILLING))), 201));

        assertEquals(List.of(SEARCH.toString(), BILLING.toString()), texts(json.path("sharedWorkspaces")));
        verify(shareWriter).replace(any(UUID.class), eq(List.of(SEARCH, BILLING)));
    }

    // HTTP-08
    @Test
    void shareNamingTheOwnerIsRejectedOnItsEntry() {
        acceptWrites(PAYMENTS);

        JsonNode problem = rejected(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS), BOOLEAN,
                shares(PAYMENTS))), 400);

        assertError(problem, "sharedWorkspaces[0]", "SHARED_WITH_OWNER");
        assertNothingStored();
    }

    // HTTP-09
    @Test
    void repeatedShareIsRejectedOnTheRepeatedEntry() {
        acceptWrites(PAYMENTS, SEARCH);

        JsonNode problem = rejected(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS), BOOLEAN,
                shares(SEARCH, SEARCH))), 400);

        assertError(problem, "sharedWorkspaces[1]", "DUPLICATE");
        assertNothingStored();
    }

    // HTTP-10
    @Test
    void globalAsShareIsRejectedAsNotShareable() {
        acceptWrites(PAYMENTS, GLOBAL);

        JsonNode problem = rejected(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS), BOOLEAN,
                shares(GLOBAL))), 400);

        assertError(problem, "sharedWorkspaces[0]", "GLOBAL_NOT_SHAREABLE");
        assertNothingStored();
    }

    // HTTP-11
    @Test
    void unknownShareIsRejectedOnItsEntry() {
        acceptWrites(PAYMENTS, SEARCH);

        JsonNode problem = rejected(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS), BOOLEAN,
                shares(SEARCH, UNKNOWN))), 400);

        assertError(problem, "sharedWorkspaces[1]", "UNKNOWN_WORKSPACE");
        assertNothingStored();
    }

    // HTTP-12
    @Test
    void malformedShareIsRejectedOnItsEntry() {
        JsonNode problem = rejected(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS), BOOLEAN,
                shares("not-a-uuid"))), 400);

        assertErrorOn(problem, "sharedWorkspaces[0]");
        assertNothingStored();
        verifyNoInteractions(workspaces);
    }

    // HTTP-13
    @Test
    void fiftyOneSharesAreRejectedAsInvalidLength() {
        JsonNode problem = rejected(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS), BOOLEAN,
                shares((Object[]) ids(51)))), 400);

        assertError(problem, "sharedWorkspaces", "INVALID_LENGTH");
        assertNothingStored();
        verifyNoInteractions(workspaces);
    }

    // HTTP-14
    @Test
    void fiftySharesAreAcceptedInSubmittedOrder() {
        UUID[] shared = ids(50);
        UUID[] known = Arrays.copyOf(shared, 51);
        known[50] = PAYMENTS;
        acceptWrites(known);

        JsonNode json = json(exchange(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS), BOOLEAN,
                shares((Object[]) shared))), 201));

        assertEquals(toStrings(shared), texts(json.path("sharedWorkspaces")));
    }

    // HTTP-15
    @Test
    void boundaryNamesAreAcceptedAndReturnedInUppercase() {
        acceptWrites(PAYMENTS);

        assertEquals("A-B", json(exchange(post(flag(name("a-b"), DESCRIPTION, owner(PAYMENTS), BOOLEAN)), 201))
                .path("name").asString());
        String longName = "a".repeat(64);
        assertEquals("A".repeat(64), json(exchange(post(flag(name(longName), DESCRIPTION, owner(PAYMENTS), BOOLEAN)),
                201)).path("name").asString());
    }

    // HTTP-16
    @Test
    void invalidNamesAreRejectedOnTheNameField() {
        for (String candidate : List.of("ab", "a".repeat(65), "payments_api", "payments.api", "payments api",
                "paymént-api", "-payments", "payments-")) {
            JsonNode problem = rejected(post(flag(name(candidate), DESCRIPTION, owner(PAYMENTS), BOOLEAN)), 400);
            assertErrorOn(problem, "name");
        }
        verifyNoInteractions(workspaces, featureFlags, shareWriter);
    }

    // HTTP-17
    @Test
    void maximumLengthDescriptionIsStoredExactly() {
        acceptWrites(PAYMENTS);
        String description = "d".repeat(255);

        JsonNode json = json(exchange(post(flag(name("payments-api"), description(description), owner(PAYMENTS),
                BOOLEAN)), 201));

        assertEquals(description, json.path("description").asString());
    }

    // HTTP-18
    @Test
    void missingBlankOverLongAndNulDescriptionsAreRejectedOnTheDescriptionField() {
        List<String> bodies = List.of(
                flag(name("payments-api"), owner(PAYMENTS), BOOLEAN),
                flag(name("payments-api"), description(""), owner(PAYMENTS), BOOLEAN),
                flag(name("payments-api"), description("   "), owner(PAYMENTS), BOOLEAN),
                flag(name("payments-api"), description("d".repeat(256)), owner(PAYMENTS), BOOLEAN),
                flag(name("payments-api"), description("bad\\u0000text"), owner(PAYMENTS), BOOLEAN));
        for (String body : bodies) {
            assertErrorOn(rejected(post(body), 400), "description");
        }
        verifyNoInteractions(workspaces, featureFlags, shareWriter);
    }

    // HTTP-19
    @Test
    void ownedNameClashIsA409ProblemNamingTheClash() {
        knownWorkspaces(PAYMENTS);
        clash();

        JsonNode problem = rejected(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS), BOOLEAN)), 409);

        assertTrue(problem.path("detail").asString().contains("PAYMENTS-API"),
                "detail must name the clash: " + problem);
        assertNothingStored();
    }

    // HTTP-43
    @Test
    void invalidBodyIsReportedBeforeAnUnknownOwner() {
        knownWorkspaces();

        JsonNode problem = rejected(post(flag(name("ab"), DESCRIPTION, owner(UNKNOWN), BOOLEAN)), 400);

        assertErrorOn(problem, "name");
        assertNoErrorOn(problem, "workspaceId");
        verifyNoInteractions(workspaces);
    }

    // HTTP-44
    @Test
    void unknownOwnerIsReportedBeforeASharingRule() {
        knownWorkspaces();

        JsonNode problem = rejected(post(flag(name("payments-api"), DESCRIPTION, owner(UNKNOWN), BOOLEAN,
                shares(GLOBAL))), 400);

        assertError(problem, "workspaceId", "UNKNOWN_WORKSPACE");
        assertNoErrorOn(problem, "sharedWorkspaces[0]");
        assertNothingStored();
    }

    // HTTP-45
    @Test
    void sharingRuleIsReportedBeforeANameClash() {
        knownWorkspaces(PAYMENTS);
        clash();

        JsonNode problem = rejected(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS), BOOLEAN,
                shares(PAYMENTS))), 400);

        assertError(problem, "sharedWorkspaces[0]", "SHARED_WITH_OWNER");
        verify(featureFlags, never()).findVisibleNameHolders(any(), any(), any(), any());
        assertNothingStored();
    }

    // HTTP-46
    @Test
    void nameClashIsReportedLastAs409() {
        knownWorkspaces(PAYMENTS);
        clash();

        JsonNode problem = rejected(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS), BOOLEAN)), 409);

        assertEquals("Feature flag name clash", problem.path("title").asString());
        assertNothingStored();
    }

    // HTTP-20
    @Test
    void booleanValuesAcceptTheExactShapeOnly() {
        acceptWrites(PAYMENTS);

        JsonNode json = json(exchange(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS), BOOLEAN)), 201));
        assertEquals(json("{\"enabled\":true}"), json.path("value"));
        assertErrorOn(rejected(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS),
                type("BOOLEAN", "{\"enabled\":\"yes\"}"))), 400), "value");
        assertErrorOn(rejected(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS),
                type("BOOLEAN", "{\"enabled\":true,\"percent\":10}"))), 400), "value");
        verify(featureFlags, times(1)).save(any());
    }

    // HTTP-21 (accepted rows)
    @Test
    void valueShapesAreAcceptedAndNormalisedWhereTheSpecSaysSo() {
        acceptWrites(PAYMENTS);

        assertValueAccepted("ROLE-BASED", "{\"roles\":[\"ADMIN\",\"BETA_TESTER\",\"ADMIN\"]}",
                "{\"roles\":[\"ADMIN\",\"BETA_TESTER\"]}");
        assertValueAccepted("JWT-CLAIM", "{\"claims\":[{\"name\":\"tier\",\"value\":\"gold\"}]}",
                "{\"claims\":[{\"name\":\"tier\",\"value\":\"gold\"}]}");
        assertValueAccepted("HTTP-HEADER", "{\"name\":\"X-Region\",\"value\":\"eu\"}",
                "{\"name\":\"X-Region\",\"value\":\"eu\"}");
        assertValueAccepted("REQUEST-BODY", "{\"expression\":\"$.plan == 'pro'\"}",
                "{\"expression\":\"$.plan == 'pro'\"}");
        assertValueAccepted("REQUEST-BODY", "{\"expression\":\"(((\"}", "{\"expression\":\"(((\"}");
        verify(featureFlags, times(5)).save(any());
    }

    // HTTP-21 (rejected rows)
    @Test
    void valueShapesThatBreakTheirTypeAreRejectedOnTheValueField() {
        acceptWrites(PAYMENTS);

        assertErrorOn(rejected(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS),
                type("ROLE-BASED", "{\"roles\":[]}"))), 400), "value");
        assertErrorOn(rejected(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS),
                type("USER-BASED", "{\"users\":[\"alice\",\" \"]}"))), 400), "value");
        assertErrorOn(rejected(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS),
                type("JWT-CLAIM", "{\"claims\":[{\"name\":\"tier\"}]}"))), 400), "value");
        assertErrorOn(rejected(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS),
                type("HTTP-HEADER", "{\"name\":\"X-Region\"}"))), 400), "value");
        assertErrorOn(rejected(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS),
                type("REQUEST-BODY", "{\"expression\":\"\"}"))), 400), "value");
        assertErrorOn(rejected(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS),
                type("REQUEST-BODY", "{\"attribute\":\"plan\"}"))), 400), "value");
        assertNothingStored();
    }

    // HTTP-22
    @Test
    void unknownTypeAndMissingValueAreRejected() {
        assertErrorOn(rejected(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS),
                type("PERCENTAGE", "{\"enabled\":true}"))), 400), "type");
        assertErrorOn(rejected(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS),
                type("boolean", "{\"enabled\":true}"))), 400), "type");
        assertErrorOn(rejected(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS),
                "\"type\":\"BOOLEAN\"")), 400), "value");
        assertNothingStored();
    }

    // HTTP-23
    @Test
    void cronTableAcceptsTheListedFormsAndRejectsTheRest() {
        acceptWrites(PAYMENTS);

        for (String cron : List.of("0 9 * * 1-5", "0 9-17/2 * * *")) {
            JsonNode json = json(exchange(scheduled(cron), 201));
            assertEquals(json("{\"cron\":\"" + cron + "\"}"), json.path("value"));
        }
        for (String cron : List.of("0 0 9 * * 1", "60 * * * *", "0 9 * * MON", "0 9-5 * * *", "*/0 * * * *")) {
            assertErrorOn(rejected(scheduled(cron), 400), "value");
        }
        verify(featureFlags, times(2)).save(any());
    }

    // HTTP-24
    @Test
    void timezoneAndUnknownPropertiesAreRejectedOnTheirOwnField() {
        assertErrorOn(rejected(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS),
                type("SCHEDULED", "{\"cron\":\"0 9 * * 1-5\"}"), "\"timezone\":\"Europe/Berlin\"")), 400), "timezone");
        assertErrorOn(rejected(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS), BOOLEAN,
                "\"color\":\"red\"")), 400), "color");
        assertNothingStored();
    }

    // HTTP-25
    @Test
    void statusDefaultsToFalseAcceptsBooleansAndRejectsOtherTypes() {
        acceptWrites(PAYMENTS);

        assertFalse(json(exchange(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS), BOOLEAN)), 201))
                .path("status").asBoolean());
        assertTrue(json(exchange(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS), BOOLEAN,
                "\"status\":true")), 201)).path("status").asBoolean());
        assertErrorOn(rejected(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS), BOOLEAN,
                "\"status\":\"yes\"")), 400), "status");
        verify(featureFlags, times(2)).save(any());
    }

    // HTTP-52
    @Test
    void startWithStepCronIsAccepted() {
        acceptWrites(PAYMENTS);

        JsonNode json = json(exchange(scheduled("5/15 * * * *"), 201));

        assertEquals(json("{\"cron\":\"5/15 * * * *\"}"), json.path("value"));
    }

    // HTTP-26
    @Test
    void getReturnsTheFlagWithItsEtag() {
        stub(row(FLAG_ID, PAYMENTS, "PAYMENTS-API", 1L, null, null));

        EntityExchangeResult<byte[]> result = exchange(client.get().uri(PATH + "/" + FLAG_ID), 200);

        assertEquals("\"1\"", result.getResponseHeaders().getETag());
        assertEquals("PAYMENTS-API", json(result).path("name").asString());
    }

    // HTTP-26
    @Test
    void getOfAnUnknownFlagIsA404Problem() {
        stub();

        JsonNode problem = rejected(client.get().uri(PATH + "/" + FLAG_ID), 404);

        assertEquals(404, problem.path("status").asInt());
    }

    // HTTP-41
    @Test
    void getWithAnInvalidPathIdentifierIsA400Problem() {
        JsonNode problem = rejected(client.get().uri(PATH + "/not-a-uuid"), 400);

        assertErrorOn(problem, "featureId");
        verifyNoInteractions(featureFlags);
    }

    // HTTP-47
    @Test
    void listOnAFreshSystemReturnsAnEmptyArray() {
        lenient().when(featureFlags.findFlagsUsingWorkspace(GLOBAL)).thenReturn(Flux.empty());

        JsonNode json = json(exchange(client.get().uri(PATH), 200));

        assertTrue(json.isArray());
        assertEquals(0, json.size());
    }

    // HTTP-48
    @Test
    void unknownWorkspaceNameAndAWorkspaceIdentifierAreRejectedAsUnknownWorkspace() {
        lenient().when(workspaces.findByNameLower(anyString())).thenReturn(Mono.empty());

        assertError(rejected(client.get().uri(b -> b.path(PATH).queryParam("workspaceName", "No such team").build()),
                404), "workspaceName", "UNKNOWN_WORKSPACE");
        assertError(rejected(client.get().uri(b -> b.path(PATH).queryParam("workspaceName", PAYMENTS).build()),
                404), "workspaceName", "UNKNOWN_WORKSPACE");
    }

    // HTTP-49
    @Test
    void emptyWorkspaceNameIsRejectedOnItsField() {
        JsonNode problem = rejected(client.get().uri(b -> b.path(PATH).queryParam("workspaceName", "").build()),
                400);

        assertErrorOn(problem, "workspaceName");
        verify(workspaces, never()).findByNameLower(anyString());
    }

    // HTTP-50
    @Test
    void listByWorkspaceNameReturnsTheRepositoryOrderAndSharesByPosition() {
        lenient().when(workspaces.findByNameLower("Payments team"))
                .thenReturn(Mono.just(workspace(PAYMENTS, "Payments team")));
        lenient().when(featureFlags.findFlagsUsingWorkspace(PAYMENTS)).thenReturn(Flux.just(
                row(PAY_API, PAYMENTS, "PAY-API", 1L, null, null),
                row(SHARED_TOGGLE, SEARCH, "SHARED-TOGGLE", 1L, PAYMENTS, 0)));

        JsonNode json = json(exchange(client.get().uri(b -> b.path(PATH)
                .queryParam("workspaceName", "Payments team").build()), 200));

        assertEquals(2, json.size());
        assertEquals("PAY-API", json.get(0).path("name").asString());
        assertEquals("SHARED-TOGGLE", json.get(1).path("name").asString());
        assertEquals(List.of(PAYMENTS.toString()), texts(json.get(1).path("sharedWorkspaces")));
    }

    // HTTP-51
    @Test
    void listWithoutFilterDefaultsToGlobal() {
        lenient().when(featureFlags.findFlagsUsingWorkspace(GLOBAL)).thenReturn(Flux.just(
                row(CORE_TOGGLE, GLOBAL, "CORE-TOGGLE", 1L, null, null)));

        JsonNode json = json(exchange(client.get().uri(PATH), 200));

        assertEquals(List.of("CORE-TOGGLE"), names(json));
        verify(workspaces, never()).findByNameLower(anyString());
        verify(featureFlags).findFlagsUsingWorkspace(GLOBAL);
    }

    // HTTP-27
    @Test
    void putWithoutIfMatchReplacesTheFlagKeepsCreatedAtAndReturnsEtagTwo() {
        stub(row(FLAG_ID, PAYMENTS, "PAYMENTS-API", 1L, null, null));
        acceptWrites(PAYMENTS);

        EntityExchangeResult<byte[]> result = exchange(put(FLAG_ID, flag(name("payments-api"),
                description("Updated description"), owner(PAYMENTS), BOOLEAN), null), 200);

        JsonNode json = json(result);
        assertEquals("\"2\"", result.getResponseHeaders().getETag());
        assertEquals(CREATED, Instant.parse(json.path("createdAt").asString()));
        assertEquals(NOW, Instant.parse(json.path("updatedAt").asString()));
        assertEquals("Updated description", json.path("description").asString());
    }

    // HTTP-28
    @Test
    void matchingIfMatchProceedsToEtagTwo() {
        stub(row(FLAG_ID, PAYMENTS, "PAYMENTS-API", 1L, null, null));
        acceptWrites(PAYMENTS);

        EntityExchangeResult<byte[]> result = exchange(put(FLAG_ID, flag(name("payments-api"), DESCRIPTION,
                owner(PAYMENTS), BOOLEAN), "\"1\""), 200);

        assertEquals("\"2\"", result.getResponseHeaders().getETag());
    }

    // HTTP-29
    @Test
    void staleIfMatchIs412AndNothingIsSaved() {
        stub(row(FLAG_ID, PAYMENTS, "PAYMENTS-API", 2L, null, null));
        acceptWrites(PAYMENTS);

        JsonNode problem = rejected(put(FLAG_ID, flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS), BOOLEAN),
                "\"1\""), 412);

        assertEquals(412, problem.path("status").asInt());
        assertNothingStored();
    }

    // HTTP-30
    @Test
    void putWithoutIfMatchProceedsAndReturnsEtagTwo() {
        stub(row(FLAG_ID, PAYMENTS, "PAYMENTS-API", 1L, null, null));
        acceptWrites(PAYMENTS);

        EntityExchangeResult<byte[]> result = exchange(put(FLAG_ID, flag(name("payments-api"), DESCRIPTION,
                owner(PAYMENTS), type("BOOLEAN", "{\"enabled\":false}"), "\"status\":true"), null), 200);

        assertEquals("\"2\"", result.getResponseHeaders().getETag());
        assertTrue(json(result).path("status").asBoolean());
    }

    // HTTP-31
    @Test
    void putToAnUnknownFlagIsA404Problem() {
        stub();

        JsonNode problem = rejected(put(FLAG_ID, flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS), BOOLEAN),
                null), 404);

        assertEquals(404, problem.path("status").asInt());
        assertNothingStored();
    }

    // HTTP-32
    @Test
    void updateThatKeepsLosingWithoutIfMatchIs409ConcurrentUpdateConflict() {
        stub(row(FLAG_ID, PAYMENTS, "PAYMENTS-API", 1L, null, null));
        acceptWrites(PAYMENTS);
        lenient().when(featureFlags.save(any(FeatureFlagEntity.class)))
                .thenReturn(Mono.error(new OptimisticLockingFailureException("stale")));

        JsonNode problem = rejected(put(FLAG_ID, flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS), BOOLEAN),
                null), 409);

        assertEquals("Concurrent update conflict", problem.path("title").asString());
        verify(featureFlags, times(11)).save(any());
        verifyNoInteractions(shareWriter);
    }

    // HTTP-33
    @Test
    void ownerChangeIsRefusedWhenAKeptShareIsTheNewOwner() {
        stub(row(FLAG_ID, PAYMENTS, "PAYMENTS-API", 1L, SEARCH, 0));
        knownWorkspaces(PAYMENTS, SEARCH);

        JsonNode problem = rejected(put(FLAG_ID, flag(name("payments-api"), DESCRIPTION, owner(SEARCH), BOOLEAN,
                shares(SEARCH)), "\"1\""), 400);

        assertError(problem, "sharedWorkspaces[0]", "SHARED_WITH_OWNER");
        assertNothingStored();
    }

    // HTTP-34
    @Test
    void malformedIfMatchOnAnUnknownFlagIs412BeforeTheLookup() {
        stub();

        JsonNode problem = rejected(put(FLAG_ID, flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS), BOOLEAN),
                "abc"), 412);

        assertEquals(412, problem.path("status").asInt());
        verify(featureFlags, never()).findFlagRowsById(any());
        assertNothingStored();
    }

    // HTTP-35
    @Test
    void malformedIfMatchOnAnExistingFlagChangesNothing() {
        stub(row(FLAG_ID, PAYMENTS, "PAYMENTS-API", 1L, null, null));

        JsonNode problem = rejected(put(FLAG_ID, flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS), BOOLEAN),
                "abc"), 412);

        assertEquals(412, problem.path("status").asInt());
        assertNothingStored();
    }

    // HTTP-36
    @Test
    void typeChangeWithAMatchingValueIsAccepted() {
        stub(row(FLAG_ID, PAYMENTS, "PAYMENTS-API", 1L, null, null));
        acceptWrites(PAYMENTS);

        JsonNode json = json(exchange(put(FLAG_ID, flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS),
                type("HTTP-HEADER", "{\"name\":\"X-Region\",\"value\":\"eu\"}")), "\"1\""), 200));

        assertEquals("HTTP-HEADER", json.path("type").asString());
        assertEquals(json("{\"name\":\"X-Region\",\"value\":\"eu\"}"), json.path("value"));
    }

    // HTTP-37
    @Test
    void typeChangeWithTheOldValueIsRejectedOnTheValueField() {
        stub(row(FLAG_ID, PAYMENTS, "PAYMENTS-API", 1L, null, null));
        acceptWrites(PAYMENTS);

        JsonNode problem = rejected(put(FLAG_ID, flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS),
                type("SCHEDULED", "{\"enabled\":true}")), "\"1\""), 400);

        assertErrorOn(problem, "value");
        assertNothingStored();
    }

    // HTTP-38
    @Test
    void deleteIsAnsweredWith405AndChangesNothing() {
        client.delete().uri(PATH + "/" + FLAG_ID).exchange().expectStatus().isEqualTo(405);

        verifyNoInteractions(featureFlags, workspaces, shareWriter);
    }

    // HTTP-39
    @Test
    void malformedJsonIsA400ProblemWithoutStackTrace() {
        JsonNode problem = rejected(post("{"), 400);

        assertEquals(400, problem.path("status").asInt());
        assertFalse(problem.toString().contains("Exception"), "no exception name may leak: " + problem);
        assertFalse(problem.toString().contains("stackTrace"), "no stack trace may leak: " + problem);
        verifyNoInteractions(featureFlags, workspaces, shareWriter);
    }

    // HTTP-40
    @Test
    void textPlainBodyIsA400Problem() {
        rejected(client.post().uri(PATH).contentType(MediaType.TEXT_PLAIN).bodyValue("name=payments-api"), 400);

        verifyNoInteractions(featureFlags, workspaces, shareWriter);
    }

    // HTTP-42
    @Test
    void oversizedBodyIsA4xxProblemAndNothingIsStored() {
        acceptWrites(PAYMENTS);
        String padded = "{" + " ".repeat(300 * 1024) + "\"name\":\"payments-api\",\"description\":\"Payments API toggle\","
                + "\"workspaceId\":\"" + PAYMENTS + "\",\"environmentId\":\"" + ENV + "\",\"type\":\"BOOLEAN\",\"value\":{\"enabled\":true}}";

        EntityExchangeResult<byte[]> result = post(padded).exchange().expectBody().returnResult();

        assertTrue(result.getStatus().is4xxClientError(), "expected a 4xx but was " + result.getStatus());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, result.getResponseHeaders().getContentType());
        assertNothingStored();
    }

    private void assertValueAccepted(String type, String valueJson, String expectedJson) {
        JsonNode json = json(exchange(post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS),
                type(type, valueJson))), 201));
        assertEquals(json(expectedJson), json.path("value"));
    }

    private void assertNothingStored() {
        verify(featureFlags, never()).save(any());
        verify(shareWriter, never()).replace(any(), any());
    }

    private void acceptWrites(UUID... known) {
        knownWorkspaces(known);
        lenient().when(featureFlags.findVisibleNameHolders(anyString(), any(), any(), anyCollection()))
                .thenReturn(Flux.empty());
        lenient().when(featureFlags.save(any(FeatureFlagEntity.class)))
                .thenAnswer(invocation -> Mono.just(saved(invocation.getArgument(0))));
        lenient().when(shareWriter.replace(any(UUID.class), anyList())).thenReturn(Mono.empty());
    }

    private void knownWorkspaces(UUID... ids) {
        Set<UUID> known = new HashSet<>(List.of(ids));
        lenient().when(workspaces.lockAllByIdIn(anyCollection())).thenAnswer(invocation -> {
            Collection<UUID> requested = invocation.getArgument(0);
            return Flux.fromStream(requested.stream().distinct().filter(known::contains)
                    .map(id -> workspace(id, "Workspace " + id)));
        });
    }

    private void clash() {
        lenient().when(featureFlags.findVisibleNameHolders(anyString(), any(), any(), anyCollection()))
                .thenReturn(Flux.just(new VisibleFlag(UNKNOWN, PAYMENTS, PAYMENTS)));
    }

    private void stub(FeatureFlagRow... rows) {
        lenient().when(featureFlags.findFlagRowsById(FLAG_ID)).thenReturn(Flux.fromIterable(List.of(rows)));
    }

    private WebTestClient.RequestHeadersSpec<?> post(String body) {
        return client.post().uri(PATH).contentType(MediaType.APPLICATION_JSON).bodyValue(body);
    }

    private WebTestClient.RequestHeadersSpec<?> put(UUID id, String body, String ifMatch) {
        WebTestClient.RequestBodySpec spec = client.put().uri(PATH + "/" + id)
                .contentType(MediaType.APPLICATION_JSON);
        if (ifMatch != null) {
            spec.header(HttpHeaders.IF_MATCH, ifMatch);
        }
        return spec.bodyValue(body);
    }

    private WebTestClient.RequestHeadersSpec<?> scheduled(String cron) {
        return post(flag(name("payments-api"), DESCRIPTION, owner(PAYMENTS), type("SCHEDULED",
                "{\"cron\":\"" + cron + "\"}")));
    }

    private EntityExchangeResult<byte[]> exchange(WebTestClient.RequestHeadersSpec<?> request, int status) {
        return request.exchange().expectStatus().isEqualTo(status).expectBody().returnResult();
    }

    private JsonNode rejected(WebTestClient.RequestHeadersSpec<?> request, int status) {
        EntityExchangeResult<byte[]> result = exchange(request, status);
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, result.getResponseHeaders().getContentType());
        return json(result);
    }

    private JsonNode json(EntityExchangeResult<byte[]> result) {
        return jsonMapper.readTree(result.getResponseBody());
    }

    private JsonNode json(String text) {
        return jsonMapper.readTree(text);
    }

    private static void assertError(JsonNode problem, String field, String code) {
        for (JsonNode error : problem.path("errors")) {
            if (field.equals(error.path("field").asString()) && code.equals(error.path("code").asString())) {
                return;
            }
        }
        fail("expected " + code + " on " + field + " in " + problem);
    }

    private static void assertErrorOn(JsonNode problem, String field) {
        for (JsonNode error : problem.path("errors")) {
            if (field.equals(error.path("field").asString())) {
                return;
            }
        }
        fail("expected an error on " + field + " in " + problem);
    }

    private static void assertNoErrorOn(JsonNode problem, String field) {
        for (JsonNode error : problem.path("errors")) {
            assertFalse(field.equals(error.path("field").asString()), "no error expected on " + field + ": " + problem);
        }
    }

    private static Set<String> propertyNames(JsonNode json) {
        Set<String> names = new HashSet<>();
        for (String property : json.propertyNames()) {
            names.add(property);
        }
        return names;
    }

    private static List<String> texts(JsonNode array) {
        List<String> values = new ArrayList<>();
        for (JsonNode node : array) {
            values.add(node.asString());
        }
        return values;
    }

    private static List<String> names(JsonNode array) {
        List<String> values = new ArrayList<>();
        for (JsonNode node : array) {
            values.add(node.path("name").asString());
        }
        return values;
    }

    private static List<String> toStrings(UUID[] ids) {
        return Arrays.stream(ids).map(UUID::toString).toList();
    }

    /** Distinct well-formed identifiers, none of them the owner or Global. */
    private static UUID[] ids(int count) {
        return IntStream.rangeClosed(1, count).mapToObj(index -> new UUID(0L, index)).toArray(UUID[]::new);
    }

    private static String flag(String... members) {
        return "{" + String.join(",", members) + "}";
    }

    private static String name(String value) {
        return "\"name\":\"" + value + "\"";
    }

    private static String description(String value) {
        return "\"description\":\"" + value + "\"";
    }

    private static String owner(Object id) {
        return "\"workspaceId\":\"" + id + "\",\"environmentId\":\"" + ENV + "\"";
    }

    private static String shares(Object... ids) {
        return "\"sharedWorkspaces\":" + Arrays.stream(ids)
                .map(id -> "\"" + id + "\"")
                .reduce((left, right) -> left + "," + right)
                .map(joined -> "[" + joined + "]")
                .orElse("[]");
    }

    private static String type(String type, String valueJson) {
        return "\"type\":\"" + type + "\",\"value\":" + valueJson;
    }

    private static FeatureFlagEntity saved(FeatureFlagEntity entity) {
        return new FeatureFlagEntity(entity.id(), entity.workspaceId(), entity.environmentId(), entity.name(), entity.description(),
                entity.type(), entity.value(), entity.status(), entity.createdAt(), entity.updatedAt(),
                entity.version() + 1);
    }

    private static WorkspaceEntity workspace(UUID id, String name) {
        return new WorkspaceEntity(id, name, "description", DEFAULT_WORKFLOW, NOW, NOW, 1L);
    }

    private static FeatureFlagRow row(UUID id, UUID owner, String name, long version, UUID share, Integer position) {
        return new FeatureFlagRow(id, owner, ENV, "Dev", name, "Stored description", "BOOLEAN", Json.of("{\"enabled\":true}"),
                false, version, CREATED, CREATED, share, position);
    }
}
