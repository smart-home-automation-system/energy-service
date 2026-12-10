package cloud.cholewa.energy.database;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

//The backfill of V29 (HAS-612, owner 2026-12-10): the days closed before it settled by their hours as HourlyBalance does,
//in a PostgreSQL in Docker (Testcontainers) - V1-V28 first, the rows of a day closed by 0.33.0, then V29. Without a
//Docker the test fails, it is not skipped
@Testcontainers
class EnergyDaySettledMigrationTest {

    private static final LocalDate SETTLED = LocalDate.of(2026, 11, 30);
    private static final LocalDate WITHOUT_BEFORE = LocalDate.of(2026, 11, 20);
    private static final LocalDate WITHOUT_HOURS = LocalDate.of(2026, 12, 2);

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    private static final Map<LocalDate, BigDecimal[]> SETTLED_DAYS = new HashMap<>();

    @BeforeAll
    static void migrate() throws SQLException {
        flyway("28").migrate();
        try (Connection connection = connection()) {
            day(connection, WITHOUT_BEFORE);
            day(connection, SETTLED);
            day(connection, WITHOUT_HOURS);
            //WITHOUT_BEFORE: readings in the day only
            grid(connection, WITHOUT_BEFORE.atTime(10, 0), 10.0, 5.0);
            grid(connection, WITHOUT_BEFORE.atTime(11, 0), 11.0, 5.0);
            //SETTLED: the point before, then 00:xx (1.00 / 0.40 - net 0.60 in), a reading without counters skipped, 01:xx
            //(0.10 / 2.10 - net 2.00 out), no reading at 02:xx, 03:xx (0.50 / 0.00 with 02:xx - net 0.50 in), two readings
            //at 23:xx - the last one counts (0.30 / 0.00)
            grid(connection, SETTLED.minusDays(1).atTime(23, 58), 100.0, 50.0);
            grid(connection, SETTLED.atTime(0, 30), 100.5, 50.2);
            grid(connection, SETTLED.atTime(0, 59), 101.0, 50.4);
            grid(connection, SETTLED.atTime(1, 10), null, null);
            grid(connection, SETTLED.atTime(1, 40), 101.1, 52.5);
            grid(connection, SETTLED.atTime(3, 20), 101.6, 52.5);
            grid(connection, SETTLED.atTime(23, 10), 101.7, 52.5);
            grid(connection, SETTLED.atTime(23, 50), 101.9, 52.5);
            //the next day starts: not a reading of SETTLED
            grid(connection, SETTLED.plusDays(1).atTime(0, 5), 150.0, 52.5);
        }
        flyway("29").migrate();
        try (Connection connection = connection();
             PreparedStatement statement = connection.prepareStatement(
                 "SELECT day, settled_imported, settled_exported FROM energy_day");
             ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                SETTLED_DAYS.put(rows.getObject("day", LocalDate.class), new BigDecimal[] {
                    rows.getBigDecimal("settled_imported"), rows.getBigDecimal("settled_exported")});
            }
        }
    }

    private static Flyway flyway(final String target) {
        return Flyway.configure()
            .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
            .target(target)
            .load();
    }

    private static Connection connection() throws SQLException {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    private static void day(final Connection connection, final LocalDate day) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
            "INSERT INTO energy_day (day, imported, exported, closed_at) VALUES (?, 1.0, 1.0, ?)")) {
            statement.setObject(1, day);
            statement.setTimestamp(2, Timestamp.valueOf(day.plusDays(1).atTime(0, 20)));
            statement.executeUpdate();
        }
    }

    private static void grid(final Connection connection, final LocalDateTime at, final Double imported,
                             final Double exported) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
            "INSERT INTO grid_reading (measured_at, import_energy, export_energy) VALUES (?, ?, ?)")) {
            statement.setTimestamp(1, Timestamp.valueOf(at));
            statement.setObject(2, imported);
            statement.setObject(3, exported);
            statement.executeUpdate();
        }
    }

    @Test
    void should_settle_a_closed_day_by_its_hours() {
        assertThat(SETTLED_DAYS.get(SETTLED)[0]).isEqualByComparingTo("1.40");
        assertThat(SETTLED_DAYS.get(SETTLED)[1]).isEqualByComparingTo("2.00");
    }

    @Test
    void should_leave_a_day_without_a_reading_before_its_midnight_not_settled() {
        assertThat(SETTLED_DAYS.get(WITHOUT_BEFORE)).containsOnlyNulls();
    }

    @Test
    void should_leave_a_day_without_a_reading_in_it_not_settled() {
        assertThat(SETTLED_DAYS.get(WITHOUT_HOURS)).containsOnlyNulls();
    }
}
