package cloud.cholewa.energy.shedding.plug;

import cloud.cholewa.energy.database.SheddingPlugCommandEntity;
import cloud.cholewa.energy.database.SheddingPlugCommandRepository;
import cloud.cholewa.energy.database.SheddingPlugEntity;
import cloud.cholewa.energy.database.SheddingPlugRepository;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.r2dbc.test.autoconfigure.DataR2dbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import reactor.test.StepVerifier;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

//V23 (HAS-524) in a PostgreSQL in Docker: a plug is one row, written over by the upsert, and holds only the states of
//PlugState; a command is an off or an on, taken or failed, and a failed one names its cause. Without a Docker the test
//fails
@DataR2dbcTest
@Testcontainers
@ActiveProfiles("test")
@Import(SheddingPlugRepository.class)
class SheddingPlugRepositoryTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 28, 12, 0);

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    private SheddingPlugRepository plugs;
    @Autowired
    private SheddingPlugCommandRepository commands;
    @Autowired
    private DatabaseClient databaseClient;

    @DynamicPropertySource
    static void connectToTheContainer(final DynamicPropertyRegistry registry) {
        registry.add("spring.r2dbc.url", () -> "r2dbc:postgresql://%s:%d/%s".formatted(
            POSTGRES.getHost(), POSTGRES.getMappedPort(5432), POSTGRES.getDatabaseName()));
        registry.add("spring.r2dbc.username", POSTGRES::getUsername);
        registry.add("spring.r2dbc.password", POSTGRES::getPassword);
    }

    @BeforeAll
    static void migrate() {
        Flyway.configure()
            .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
            .load()
            .migrate();
    }

    @BeforeEach
    void clean() {
        databaseClient.sql("DELETE FROM shedding_plug").then().as(StepVerifier::create).verifyComplete();
        commands.deleteAll().as(StepVerifier::create).verifyComplete();
    }

    @Test
    void should_hold_one_row_a_plug_written_over() {
        plugs.save(new SheddingPlugEntity("KETTLE", "cutting", NOW))
            .then(plugs.save(new SheddingPlugEntity("KETTLE", "cut", NOW.plusSeconds(5))))
            .then(plugs.save(new SheddingPlugEntity("COFFEE", "waiting", NOW)))
            .thenMany(plugs.findAll())
            .collectList()
            .as(StepVerifier::create)
            .assertNext(rows -> assertThat(rows).containsExactlyInAnyOrder(
                new SheddingPlugEntity("KETTLE", "cut", NOW.plusSeconds(5)),
                new SheddingPlugEntity("COFFEE", "waiting", NOW)))
            .verifyComplete();
    }

    @Test
    void should_hold_only_the_states_of_a_plug() {
        plugs.save(new SheddingPlugEntity("KETTLE", "off", NOW)).as(StepVerifier::create)
            .expectError(DataIntegrityViolationException.class).verify();
    }

    @Test
    void should_store_a_command_and_refuse_one_out_of_its_rules() {
        commands.save(SheddingPlugCommandEntity.notConfirmed(NOW, "KETTLE", "off", "java.io.IOException: timed out"))
            .map(SheddingPlugCommandEntity::id)
            .as(StepVerifier::create)
            .expectNextCount(1)
            .verifyComplete();

        commands.save(new SheddingPlugCommandEntity(null, NOW, "KETTLE", "toggle", "taken", null))
            .as(StepVerifier::create).expectError(DataIntegrityViolationException.class).verify();
        commands.save(new SheddingPlugCommandEntity(null, NOW, "KETTLE", "off", "failed", null))
            .as(StepVerifier::create).expectError(DataIntegrityViolationException.class).verify();
        commands.save(new SheddingPlugCommandEntity(null, NOW, "KETTLE", "off", "taken", "words"))
            .as(StepVerifier::create).expectError(DataIntegrityViolationException.class).verify();
    }
}
