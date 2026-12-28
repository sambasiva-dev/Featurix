package io.featurix.environment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import io.featurix.environment.entity.EnvironmentEntity;
import io.featurix.environment.repository.EnvironmentRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import io.featurix.PersistenceTestApplication;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Tag("integration")
@SpringBootTest(classes = PersistenceTestApplication.class)
class EnvironmentRepositoryIT {

    private static final Instant SEED_TIME = Instant.parse("2026-12-26T00:00:00Z");

    private static final PostgreSQLContainer POSTGRES = LiquibaseTestSupport.startContainer();

    static {
        try {
            LiquibaseTestSupport.migrate(POSTGRES);
        } catch (Exception exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    @Autowired
    private EnvironmentRepository repository;

    @DynamicPropertySource
    static void r2dbcProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.r2dbc.url", () -> "r2dbc:postgresql://" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(5432) + "/" + POSTGRES.getDatabaseName());
        registry.add("spring.r2dbc.username", POSTGRES::getUsername);
        registry.add("spring.r2dbc.password", POSTGRES::getPassword);
    }

    /**
     * Truncates rather than deleting rows: the seeded Standard Release workflow references the seeded environments, so
     * row deletes on environments are refused by the foreign key.
     *
     * @throws SQLException when the truncate fails
     */
    @BeforeEach
    void cleanTable() throws SQLException {
        LiquibaseTestSupport.truncateAll(POSTGRES);
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    void saveInsertsAndFindByIdMapsEveryColumn() {
        UUID id = UUID.randomUUID();
        EnvironmentEntity entity = new EnvironmentEntity(id, "QA", "Quality assurance", SEED_TIME,
                SEED_TIME.plusSeconds(30), 0L);

        EnvironmentEntity saved = repository.save(entity).block();

        EnvironmentEntity loaded = repository.findById(id).block();
        assertEquals(1L, saved.version());
        assertEquals(saved, loaded);
        assertTrue(repository.existsById(id).block());
    }

    @Test
    void mapsNullableDescriptionToNull() {
        UUID id = UUID.randomUUID();
        EnvironmentEntity entity = new EnvironmentEntity(id, "OnlyName", null, SEED_TIME, SEED_TIME, 0L);

        repository.save(entity).block();

        EnvironmentEntity loaded = repository.findById(id).block();
        assertNull(loaded.description());
        assertEquals("OnlyName", loaded.name());
        assertFalse(repository.existsById(UUID.randomUUID()).block());
    }

    @Test
    void findAllByOrderByNameAscReturnsOrderedRows() {
        repository.save(entity("Stage", "Stage", SEED_TIME)).block();
        repository.save(entity("Dev", "Development", SEED_TIME)).block();
        repository.save(entity("Production", "Production", SEED_TIME)).block();

        List<String> names = repository.findAllByOrderByNameAsc()
                .map(EnvironmentEntity::name)
                .collectList()
                .block();

        assertEquals(List.of("Dev", "Production", "Stage"), names);
    }

    @Test
    void uniqueConstraintIsCaseSensitiveAndPreservesWhitespace() {
        UUID upperId = UUID.randomUUID();
        UUID paddedId = UUID.randomUUID();
        repository.save(new EnvironmentEntity(upperId, "Dev", null, SEED_TIME, SEED_TIME, 0L)).block();
        repository.save(new EnvironmentEntity(paddedId, " dev ", null, SEED_TIME, SEED_TIME, 0L)).block();

        assertEquals("Dev", repository.findById(upperId).block().name());
        assertEquals(" dev ", repository.findById(paddedId).block().name());
        assertEquals(2L, repository.count().block());
    }

    @Test
    void duplicateNameIsReportedAsDuplicateKey() {
        repository.save(entity("Stage", "Stage", SEED_TIME)).block();

        assertThrows(DuplicateKeyException.class,
                () -> repository.save(entity("Stage", "duplicate", SEED_TIME)).block());

        assertEquals(1L, repository.count().block());
    }

    @Test
    void saveOfCurrentVersionUpdatesRowAndIncrementsVersion() {
        EnvironmentEntity created = repository.save(entity("Stage", "Old", SEED_TIME)).block();

        EnvironmentEntity updated = repository.save(new EnvironmentEntity(created.id(), "Production", null,
                SEED_TIME, SEED_TIME.plusSeconds(60), created.version())).block();

        assertEquals(2L, updated.version());
        assertEquals(updated, repository.findById(created.id()).block());
    }

    @Test
    void saveOfStaleVersionFailsAndLeavesRowUnchanged() {
        EnvironmentEntity created = repository.save(entity("Stage", "Stable", SEED_TIME)).block();
        EnvironmentEntity current = repository.save(created).block();

        assertThrows(OptimisticLockingFailureException.class, () -> repository.save(created).block());

        assertEquals(current, repository.findById(created.id()).block());
    }

    @Test
    void deleteByIdAndVersionRemovesOnlyTheMatchingVersion() {
        UUID id = repository.save(entity("QA", "Quality assurance", SEED_TIME)).block().id();

        assertEquals(0L, repository.deleteByIdAndVersion(id, 2L).block());
        assertTrue(repository.existsById(id).block());
        assertEquals(1L, repository.deleteByIdAndVersion(id, 1L).block());
        assertFalse(repository.existsById(id).block());
    }

    @Test
    void removeByIdReportsDeletedRows() {
        UUID id = repository.save(entity("QA", "Quality assurance", SEED_TIME)).block().id();

        assertEquals(1L, repository.removeById(id).block());
        assertEquals(0L, repository.removeById(id).block());
    }

    private static EnvironmentEntity entity(String name, String description, Instant timestamp) {
        return new EnvironmentEntity(UUID.randomUUID(), name, description, timestamp, timestamp, 0L);
    }
}
