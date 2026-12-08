package cloud.cholewa.energy.charge;

import jakarta.validation.constraints.NotNull;
import org.hibernate.validator.constraints.time.DurationMax;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.convert.DurationUnit;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.time.temporal.ChronoUnit;

//The top-up of the battery to its reserve from the grid (HAS-586). A bare duration is minutes.
//after - how long the battery is below the level less energy.charge.soc.tolerance before it is charged to the level
//(PT10M; 1 min - 2 h): the inverter holds its floor with a margin, a short dip is no reason to charge
//retryAfter - the pause after a top-up that did not end by its target, or a start that was refused, before the next one
//(PT30M; 5 min - 6 h) - never a start every pass
@Validated
@ConfigurationProperties(prefix = "energy.charge.top-up")
public record ReserveTopUpProperties(
    @NotNull @DurationUnit(ChronoUnit.MINUTES) @DurationMin(minutes = 1) @DurationMax(hours = 2) Duration after,
    @NotNull @DurationUnit(ChronoUnit.MINUTES) @DurationMin(minutes = 5) @DurationMax(hours = 6) Duration retryAfter
) {
}
