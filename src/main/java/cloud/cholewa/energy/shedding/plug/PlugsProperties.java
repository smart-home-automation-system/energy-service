package cloud.cholewa.energy.shedding.plug;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import org.hibernate.validator.constraints.time.DurationMax;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.convert.DurationUnit;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

//The plugs of the load shedding (HAS-524) - the same prefix as SheddingProperties, each binds its own keys.
//plugs - in the order the API answers them, each name once (the addresses from the manifest).
//commandAgainAfter - a command a plug did not confirm is sent again only once a read shows it was not taken, and not
//before this time (30 s - 10 min, PT1M; a bare number seconds)
@Validated
@ConfigurationProperties(prefix = "energy.shedding")
public record PlugsProperties(
    @NotNull List<@NotNull @Valid SheddingPlug> plugs,
    @NotNull @DurationUnit(ChronoUnit.SECONDS) @DurationMin(seconds = 30) @DurationMax(minutes = 10)
    Duration commandAgainAfter
) {

    public PlugsProperties {
        //a gap in the list binds as null - left to the validator, which names its index
        plugs = plugs == null ? null : Collections.unmodifiableList(new ArrayList<>(plugs));
    }

    @AssertTrue(message = "the names of the plugs must be unique")
    boolean isEveryNameOnce() {
        return plugs == null || plugs.stream()
            .filter(Objects::nonNull)
            .map(SheddingPlug::name)
            .allMatch(new HashSet<>()::add);
    }
}
