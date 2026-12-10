package cloud.cholewa.energy.database;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.r2dbc.test.autoconfigure.DataR2dbcTest;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.Parameter;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

//The counters at the hour boundaries of HAS-612 on the tables of V1-V29, in a PostgreSQL in Docker (Testcontainers): the
//last row before the span, the last row of each hour of it, rows without both counters skipped, an hour without a row
//left out; the settled columns of energy_day stored and read back. Without a Docker the test fails, it is not skipped
@DataR2dbcTest
@Testcontainers
@ActiveProfiles("test")
class GridHoursRepositoryTest {

    private static final LocalDateTime MIDNIGHT = LocalDateTime.of(2026, 12, 10, 0, 0);

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    private DatabaseClient databaseClient;

    @Autowired
    private EnergyDayRepository energyDayRepository;

    private GridHoursRepository sut;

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
        sut = new GridHoursRepository(databaseClient);
        execute("DELETE FROM grid_reading");
        execute("DELETE FROM energy_day");
    }

    private void execute(final String sql) {
        databaseClient.sql(sql).fetch().rowsUpdated().as(StepVerifier::create).expectNextCount(1).verifyComplete();
    }

    private void grid(final LocalDateTime at, final Double imported, final Double exported) {
        databaseClient.sql("INSERT INTO grid_reading (measured_at, import_energy, export_energy) VALUES (:at, :imported, "
                + ":exported)")
            .bind("at", at)
            .bind("imported", imported == null ? Parameter.empty(Double.class) : Parameter.from(imported))
            .bind("exported", exported == null ? Parameter.empty(Double.class) : Parameter.from(exported))
            .fetch().rowsUpdated()
            .as(StepVerifier::create).expectNext(1L).verifyComplete();
    }

    private static void assertPoint(final GridHoursRepository.Point point, final LocalDateTime hour,
                                    final String imported, final String exported) {
        assertThat(point.hour()).isEqualTo(hour);
        assertThat(point.imported()).isEqualByComparingTo(imported);
        assertThat(point.exported()).isEqualByComparingTo(exported);
    }

    @Test
    void should_read_the_counters_at_the_hour_boundaries_of_the_span() {
        grid(MIDNIGHT.minusMinutes(5), 99.5, 50.0);
        grid(MIDNIGHT.minusMinutes(1), 100.0, 50.0);
        grid(MIDNIGHT.plusMinutes(10), 100.4, 50.0);
        grid(MIDNIGHT.plusMinutes(59), 100.6, 50.2);
        grid(MIDNIGHT.plusHours(2).plusMinutes(30), 101.25, 50.75);
        //a row without a counter is no reading of the counters
        grid(MIDNIGHT.plusHours(2).plusMinutes(45), null, 51.0);
        //outside the span
        grid(MIDNIGHT.plusHours(3), 102.0, 51.0);

        sut.findPoints(MIDNIGHT, MIDNIGHT.plusHours(3)).collectList().as(StepVerifier::create)
            .assertNext(points -> {
                assertThat(points).hasSize(3);
                assertPoint(points.get(0), null, "100.0", "50.0");
                assertPoint(points.get(1), MIDNIGHT, "100.6", "50.2");
                assertPoint(points.get(2), MIDNIGHT.plusHours(2), "101.25", "50.75");
            })
            .verifyComplete();
    }

    //the first day of the service: no row before the span
    @Test
    void should_answer_only_the_hours_without_a_reading_before_the_span() {
        grid(MIDNIGHT.plusMinutes(10), 100.4, 50.0);

        sut.findPoints(MIDNIGHT, MIDNIGHT.plusDays(1)).collectList().as(StepVerifier::create)
            .assertNext(points -> {
                assertThat(points).hasSize(1);
                assertThat(points.getFirst().hour()).isEqualTo(MIDNIGHT);
            })
            .verifyComplete();
    }

    @Test
    void should_store_the_settled_grid_of_a_day() {
        final LocalDate day = MIDNIGHT.toLocalDate();
        energyDayRepository.save(new EnergyDayEntity(day, null, null, null, 11.2, 0.6, null, null, null, null, null,
                null, null, null, 10.9, 0.3, MIDNIGHT.plusDays(1)))
            .then(energyDayRepository.findById(day))
            .as(StepVerifier::create)
            .assertNext(row -> {
                assertThat(row.settledImported()).isEqualTo(10.9);
                assertThat(row.settledExported()).isEqualTo(0.3);
            })
            .verifyComplete();
    }
}
