package cloud.cholewa.energy.days;

import cloud.cholewa.energy.database.GridHoursRepository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

//The grid balanced hour by hour as Tauron settles it (HAS-612), without I/O - pinned by HourlyBalanceTest. Tauron counts
//the energy taken and given within every hour together ("bilansowanie miedzyfazowe"): only the net of the hour counts -
//net = imported - exported of the hour, the settled import max(net, 0), the settled export max(-net, 0); a span is the
//sum of its hours. The energy of an hour [h, h+1) is the counters at its end minus at its start, each the last reading
//before that boundary - the rule DayCloser closes a day by at midnight. An hour without a reading falls into the next
//known boundary: its energy is netted together with that hour, so the total stays the counter difference of the span and
//only the netting of that stretch is coarser
final class HourlyBalance {

    private static final int SCALE = 2;

    private HourlyBalance() {
    }

    //the points of GridHoursRepository: the one before the span (no hour) and the hours of the span; not known without
    //the point before or without an hour of the span
    static Optional<GridEnergy> of(final List<GridHoursRepository.Point> points) {
        final Optional<GridHoursRepository.Point> before = points.stream().filter(point -> point.hour() == null)
            .findFirst();
        final List<GridHoursRepository.Point> hours = points.stream().filter(point -> point.hour() != null)
            .sorted(Comparator.comparing(GridHoursRepository.Point::hour))
            .toList();
        return before.filter(start -> !hours.isEmpty()).map(start -> balance(start, hours));
    }

    private static GridEnergy balance(final GridHoursRepository.Point start,
                                      final List<GridHoursRepository.Point> hours) {
        BigDecimal settledImported = BigDecimal.ZERO;
        BigDecimal settledExported = BigDecimal.ZERO;
        GridHoursRepository.Point previous = start;
        for (final GridHoursRepository.Point hour : hours) {
            final BigDecimal net = hour.imported().subtract(previous.imported())
                .subtract(hour.exported().subtract(previous.exported()));
            settledImported = settledImported.add(net.max(BigDecimal.ZERO));
            settledExported = settledExported.add(net.negate().max(BigDecimal.ZERO));
            previous = hour;
        }
        return new GridEnergy(scaled(previous.imported().subtract(start.imported())),
            scaled(previous.exported().subtract(start.exported())), scaled(settledImported), scaled(settledExported));
    }

    private static BigDecimal scaled(final BigDecimal value) {
        return value.setScale(SCALE, RoundingMode.HALF_UP);
    }
}
