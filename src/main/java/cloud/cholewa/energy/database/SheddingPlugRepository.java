package cloud.cholewa.energy.database;

import lombok.RequiredArgsConstructor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;

//shedding_plug (V23, HAS-524): one row a plug, keyed by its name - written as an upsert, which Spring Data R2DBC does not
//do for a key the service gives, so the statements are written here
@Repository
@RequiredArgsConstructor
public class SheddingPlugRepository {

    private static final String UPSERT = """
        INSERT INTO shedding_plug (name, state, changed_at)
        VALUES (:name, :state, :changedAt)
        ON CONFLICT (name) DO UPDATE
            SET state      = EXCLUDED.state,
                changed_at = EXCLUDED.changed_at
        """;
    private static final String ALL = "SELECT name, state, changed_at FROM shedding_plug";

    private final DatabaseClient databaseClient;

    public Mono<Void> save(final SheddingPlugEntity row) {
        return databaseClient.sql(UPSERT)
            .bind("name", row.name())
            .bind("state", row.state())
            .bind("changedAt", row.changedAt())
            .fetch()
            .rowsUpdated()
            .then();
    }

    public Flux<SheddingPlugEntity> findAll() {
        return databaseClient.sql(ALL)
            .map((row, metadata) -> new SheddingPlugEntity(
                row.get("name", String.class),
                row.get("state", String.class),
                row.get("changed_at", LocalDateTime.class)))
            .all();
    }
}
