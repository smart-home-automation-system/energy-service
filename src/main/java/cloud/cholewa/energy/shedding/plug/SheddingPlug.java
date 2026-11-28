package cloud.cholewa.energy.shedding.plug;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.hibernate.validator.constraints.time.DurationMax;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.convert.DurationUnit;

import java.time.Duration;
import java.time.temporal.ChronoUnit;

//A plug cut during the load shedding (HAS-524), not a device of the registry, as the plugs of aircon-service. Its name
//is the name of devices.md (up to 50 characters), its address comes from the manifest, its generation is that of the
//Shelly: 1 is read by its relay and meter, 2 and above by switch 0 of the RPC. The rule at once cuts it at the start;
//the rule when idle cuts it once its draw stayed below the idle watts (0.5 to 100) for the idle time (1 to 60 minutes,
//a bare number is minutes) without a break, and only that rule has the two
public record SheddingPlug(
    @NotBlank @Size(max = 50) String name,
    @NotBlank String address,
    @NotNull @Min(1) @Max(4) Integer generation,
    @NotNull Rule rule,
    @DecimalMin("0.5") @DecimalMax("100") Double idleBelowWatts,
    @DurationUnit(ChronoUnit.MINUTES) @DurationMin(minutes = 1) @DurationMax(minutes = 60) Duration idleFor
) {

    public enum Rule {
        AT_ONCE("at once"),
        WHEN_IDLE("when idle");

        private final String wire;

        Rule(final String wire) {
            this.wire = wire;
        }

        public String wire() {
            return wire;
        }
    }

    boolean gen1() {
        return generation == 1;
    }

    @AssertTrue(message = "a when-idle plug needs idle-below-watts and idle-for, an at-once plug neither")
    boolean isIdleGivenForItsRule() {
        if (rule == null) {
            return true;
        }
        final boolean given = idleBelowWatts != null && idleFor != null;
        final boolean none = idleBelowWatts == null && idleFor == null;
        return rule == Rule.WHEN_IDLE ? given : none;
    }
}
