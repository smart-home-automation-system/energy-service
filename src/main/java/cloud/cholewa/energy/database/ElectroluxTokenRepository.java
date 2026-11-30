package cloud.cholewa.energy.database;

import lombok.RequiredArgsConstructor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;

//electrolux_token (V25, HAS-563): one row, id 1, written as an upsert - the table is empty until the first refresh, and
//Spring Data R2DBC takes a row with an id for an update, so the statements are written here
@Repository
@RequiredArgsConstructor
public class ElectroluxTokenRepository {

    private static final String UPSERT = """
        INSERT INTO electrolux_token (id, refresh_token, access_token, expires_at, refreshed_at)
        VALUES (1, :refreshToken, :accessToken, :expiresAt, :refreshedAt)
        ON CONFLICT (id) DO UPDATE
            SET refresh_token = EXCLUDED.refresh_token,
                access_token  = EXCLUDED.access_token,
                expires_at    = EXCLUDED.expires_at,
                refreshed_at  = EXCLUDED.refreshed_at
        """;
    private static final String ONE = """
        SELECT refresh_token, access_token, expires_at, refreshed_at FROM electrolux_token WHERE id = 1
        """;

    private final DatabaseClient databaseClient;

    public Mono<Void> save(final ElectroluxTokenEntity row) {
        return databaseClient.sql(UPSERT)
            .bind("refreshToken", row.refreshToken())
            .bind("accessToken", row.accessToken())
            .bind("expiresAt", row.expiresAt())
            .bind("refreshedAt", row.refreshedAt())
            .fetch()
            .rowsUpdated()
            .then();
    }

    //the pair stored, empty while no refresh succeeded yet
    public Mono<ElectroluxTokenEntity> find() {
        return databaseClient.sql(ONE)
            .map((row, metadata) -> new ElectroluxTokenEntity(
                row.get("refresh_token", String.class),
                row.get("access_token", String.class),
                row.get("expires_at", LocalDateTime.class),
                row.get("refreshed_at", LocalDateTime.class)))
            .one();
    }
}
