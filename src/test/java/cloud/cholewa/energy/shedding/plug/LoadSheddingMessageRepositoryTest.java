package cloud.cholewa.energy.shedding.plug;

import cloud.cholewa.energy.database.LoadSheddingEntity;
import cloud.cholewa.energy.database.LoadSheddingMessageEntity;
import cloud.cholewa.energy.database.LoadSheddingMessageRepository;
import cloud.cholewa.energy.database.LoadSheddingRepository;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.r2dbc.test.autoconfigure.DataR2dbcTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import reactor.test.StepVerifier;

import java.time.LocalDateTime;
import java.util.List;

//V24 (HAS-525) in a PostgreSQL in Docker: the messages of the latest episode in their order, the names of the plugs one
//a line, only the four events (cut - V26, HAS-567); the episode of a start found by it. Without a Docker the test fails
@DataR2dbcTest
@Testcontainers
@ActiveProfiles("test")
class LoadSheddingMessageRepositoryTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 29, 12, 0);

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    private LoadSheddingMessageRepository messages;
    @Autowired
    private LoadSheddingRepository episodes;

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
        messages.deleteAll().then(episodes.deleteAll()).as(StepVerifier::create).verifyComplete();
    }

    @Test
    void should_find_nothing_before_the_first_message() {
        messages.findOfLatestEpisode().as(StepVerifier::create).verifyComplete();
    }

    @Test
    void should_find_the_messages_of_the_latest_episode_in_their_order() {
        final LocalDateTime earlier = NOW.minusDays(1);
        messages.save(LoadSheddingMessageEntity.told(earlier, LoadSheddingMessageEntity.STARTED, List.of("IRON"), earlier))
            .then(messages.save(LoadSheddingMessageEntity.told(NOW, LoadSheddingMessageEntity.STARTED,
                List.of("KETTLE", "SAUNA PREHEAT"), NOW)))
            .then(messages.save(LoadSheddingMessageEntity.told(NOW, LoadSheddingMessageEntity.RUNNING, List.of(),
                NOW.plusMinutes(1))))
            .then(messages.save(LoadSheddingMessageEntity.told(NOW, LoadSheddingMessageEntity.CUT, List.of("COFFEE"),
                NOW.plusMinutes(2))))
            .thenMany(messages.findOfLatestEpisode())
            .map(row -> row.event() + " " + row.deviceList())
            .as(StepVerifier::create)
            .expectNext("started [KETTLE, SAUNA PREHEAT]", "running []", "cut [COFFEE]")
            .verifyComplete();
    }

    @Test
    void should_refuse_an_event_not_of_the_load_shedding() {
        messages.save(LoadSheddingMessageEntity.told(NOW, "reminder", List.of(), NOW))
            .as(StepVerifier::create)
            .verifyError(DataIntegrityViolationException.class);
    }

    @Test
    void should_find_the_episode_by_its_start() {
        episodes.save(LoadSheddingEntity.started(NOW.minusHours(2)).ended(NOW.minusHours(1), LoadSheddingEntity.BY_GRID))
            .then(episodes.save(LoadSheddingEntity.started(NOW)))
            .then(episodes.findFirstByStartedAt(NOW.minusHours(2)))
            .map(LoadSheddingEntity::endedAt)
            .as(StepVerifier::create)
            .expectNext(NOW.minusHours(1))
            .verifyComplete();
    }
}
