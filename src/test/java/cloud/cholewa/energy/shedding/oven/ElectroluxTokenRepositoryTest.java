package cloud.cholewa.energy.shedding.oven;

import cloud.cholewa.energy.database.ElectroluxTokenEntity;
import cloud.cholewa.energy.database.ElectroluxTokenRepository;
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

//V25 (HAS-563) in a PostgreSQL in Docker: empty until the first refresh, one row only, every later pair replacing it
//whole. Without a Docker the test fails
@DataR2dbcTest
@Testcontainers
@ActiveProfiles("test")
@Import(ElectroluxTokenRepository.class)
class ElectroluxTokenRepositoryTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 30, 12, 0);

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    private ElectroluxTokenRepository repository;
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
        databaseClient.sql("DELETE FROM electrolux_token").fetch().rowsUpdated()
            .as(StepVerifier::create).expectNextCount(1).verifyComplete();
    }

    @Test
    void should_be_empty_until_the_first_refresh() {
        repository.find().as(StepVerifier::create).verifyComplete();
    }

    @Test
    void should_store_the_pair_and_replace_it_with_the_next_one() {
        final ElectroluxTokenEntity first = new ElectroluxTokenEntity("refresh-1", "access-1", NOW.plusHours(12), NOW);
        final ElectroluxTokenEntity second = new ElectroluxTokenEntity("refresh-2", "access-2", NOW.plusHours(13),
            NOW.plusHours(1));

        repository.save(first).as(StepVerifier::create).verifyComplete();
        repository.find().as(StepVerifier::create).expectNext(first).verifyComplete();
        repository.save(second).as(StepVerifier::create).verifyComplete();

        repository.find().as(StepVerifier::create).expectNext(second).verifyComplete();
        databaseClient.sql("SELECT count(*) AS rows FROM electrolux_token")
            .map((row, metadata) -> row.get("rows", Long.class))
            .one()
            .as(StepVerifier::create)
            .expectNext(1L)
            .verifyComplete();
    }

    @Test
    void should_refuse_a_second_row() {
        databaseClient.sql("""
                INSERT INTO electrolux_token (id, refresh_token, access_token, expires_at, refreshed_at)
                VALUES (2, 'r', 'a', now(), now())""")
            .fetch().rowsUpdated()
            .as(StepVerifier::create)
            .expectError(DataIntegrityViolationException.class)
            .verify();
    }

    //the tokens never in a log line that prints the row
    @Test
    void should_never_print_the_tokens() {
        assertThat(new ElectroluxTokenEntity("refresh-1", "access-1", NOW, NOW).toString())
            .doesNotContain("refresh-1").doesNotContain("access-1");
    }
}
