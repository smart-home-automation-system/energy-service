package cloud.cholewa.energy.database;

import lombok.RequiredArgsConstructor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.time.LocalDateTime;

//The counters of the grid meter at the hour boundaries of a range (HAS-612), for the hourly balance Tauron settles by:
//the last row with both counters before the range (a point without "hour"), then the last row with both counters of each
//hour of the range that has one - the counters at the end of that hour. measured_at is the house time, so the night the
//clocks go back its two hours from 02:00 are one hour here. One statement, read through grid_reading_measured_at (a day
//is at most 1440 rows). PostgreSQL only (DISTINCT ON): GridHoursRepositoryTest runs it in Docker
@Repository
@RequiredArgsConstructor
public class GridHoursRepository {

    private static final String POINTS = """
        (SELECT NULL::timestamp AS hour, import_energy::numeric AS imported, export_energy::numeric AS exported
         FROM grid_reading
         WHERE measured_at < :from
           AND import_energy IS NOT NULL
           AND export_energy IS NOT NULL
         ORDER BY measured_at DESC
         LIMIT 1)
        UNION ALL
        (SELECT DISTINCT ON (date_trunc('hour', measured_at)) date_trunc('hour', measured_at) AS hour,
                import_energy::numeric AS imported, export_energy::numeric AS exported
         FROM grid_reading
         WHERE measured_at >= :from
           AND measured_at < :to
           AND import_energy IS NOT NULL
           AND export_energy IS NOT NULL
         ORDER BY date_trunc('hour', measured_at), measured_at DESC)
        """;

    private final DatabaseClient databaseClient;

    //the counters, kWh, at the end of "hour" (the start of the hour of the house); hour null - before the range
    public record Point(LocalDateTime hour, BigDecimal imported, BigDecimal exported) {
    }

    //the point before [from, to) first when there is one, then the hours of the range, oldest first
    public Flux<Point> findPoints(final LocalDateTime from, final LocalDateTime to) {
        return databaseClient.sql(POINTS)
            .bind("from", from)
            .bind("to", to)
            .map((row, metadata) -> new Point(row.get("hour", LocalDateTime.class),
                row.get("imported", BigDecimal.class), row.get("exported", BigDecimal.class)))
            .all();
    }
}
