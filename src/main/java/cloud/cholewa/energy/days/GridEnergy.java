package cloud.cholewa.energy.days;

import java.math.BigDecimal;

//The grid of a span of the house (HAS-612), kWh to 2 decimals: imported, exported - as the counters of the grid meter
//count them (the end minus the start); settledImported, settledExported - balanced hour by hour as Tauron settles them
//(HourlyBalance): within an hour only the net of the energy taken and given counts. Of a span read by GridHours
//imported - exported equals settledImported - settledExported; the daily summary pairs the counters of /flows with the
//settled figures of the stored readings, which may lag them by a minute
public record GridEnergy(
    BigDecimal imported,
    BigDecimal exported,
    BigDecimal settledImported,
    BigDecimal settledExported
) {

    public static final GridEnergy NONE = new GridEnergy(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
        BigDecimal.ZERO);
}
