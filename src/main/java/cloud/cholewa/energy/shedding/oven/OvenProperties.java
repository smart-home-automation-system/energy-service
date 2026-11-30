package cloud.cholewa.energy.shedding.oven;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.net.URI;

//The oven read from the Electrolux Group Developer API during the load shedding (HAS-563, HAS-528).
//baseUrl - https://api.developer.electrolux.one
//apiKey - the API key of the owner's account (secret energy, no default)
//refreshToken - the first refresh token taken by the owner on the portal (secret energy, no default): used only while
//  electrolux_token is empty, or once after the stored one was refused - the rotated ones live in the database
//applianceId - the oven of the house (the manifest, no default)
//The key and the token are never printed - toString leaves them out
@Validated
@ConfigurationProperties(prefix = "energy.shedding.oven")
public record OvenProperties(
    @NotNull URI baseUrl,
    @NotBlank String apiKey,
    @NotBlank String refreshToken,
    @NotBlank String applianceId
) {

    @Override
    public String toString() {
        return "OvenProperties[baseUrl=" + baseUrl + ", applianceId=" + applianceId + "]";
    }
}
