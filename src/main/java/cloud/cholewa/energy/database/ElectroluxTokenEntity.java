package cloud.cholewa.energy.database;

import java.time.LocalDateTime;

//The one row of electrolux_token (V25, HAS-563): the access / refresh pair of the Electrolux cloud, when the access token
//lapses and when the pair was taken. The tokens are never printed - toString leaves them out
public record ElectroluxTokenEntity(
    String refreshToken,
    String accessToken,
    LocalDateTime expiresAt,
    LocalDateTime refreshedAt
) {

    @Override
    public String toString() {
        return "ElectroluxTokenEntity[expiresAt=" + expiresAt + ", refreshedAt=" + refreshedAt + "]";
    }
}
