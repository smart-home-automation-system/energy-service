package cloud.cholewa.energy.shedding.plug;

import java.time.Duration;

//What a plug answered (HAS-524): its output, and its draw in W - null when it was not asked (an at-once plug of Gen1) or
//the plug did not give a valid one. HAS-568: what switched the output last (source - init after a power-on of a Gen2+,
//null when the plug did not say) and, of a Gen1, the time since it started (uptime - its source reads input after a
//power-on as after its button; null for a Gen2+ or when not sent)
public record PlugReading(boolean on, Double power, String source, Duration uptime) {

    PlugReading(final boolean on, final Double power) {
        this(on, power, null, null);
    }
}
