package cloud.cholewa.energy.days;

import cloud.cholewa.energy.database.GridHoursRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

//the grid balanced hour by hour as Tauron settles it (HAS-612): of an hour only the net of the energy taken and given
//counts, the span is the sum of its hours, an hour without a reading netted with the next known one
class HourlyBalanceTest {

    private static final LocalDateTime MIDNIGHT = LocalDateTime.of(2026, 11, 1, 0, 0);

    private static GridHoursRepository.Point before(final String imported, final String exported) {
        return new GridHoursRepository.Point(null, new BigDecimal(imported), new BigDecimal(exported));
    }

    private static GridHoursRepository.Point hour(final int hour, final String imported, final String exported) {
        return new GridHoursRepository.Point(MIDNIGHT.plusHours(hour), new BigDecimal(imported), new BigDecimal(exported));
    }

    private static GridEnergy energy(final String imported, final String exported, final String settledImported,
                                     final String settledExported) {
        return new GridEnergy(new BigDecimal(imported), new BigDecimal(exported), new BigDecimal(settledImported),
            new BigDecimal(settledExported));
    }

    //1.0 taken and 0.4 given within one hour: only 0.6 taken counts
    @Test
    void should_net_the_import_and_the_export_of_one_hour() {
        assertThat(HourlyBalance.of(List.of(before("100.000", "50.000"), hour(10, "101.000", "50.400"))))
            .contains(energy("1.00", "0.40", "0.60", "0.00"));
    }

    //taken in one hour and given in another: both count whole
    @Test
    void should_keep_the_import_and_the_export_of_different_hours() {
        assertThat(HourlyBalance.of(List.of(before("100.000", "50.000"), hour(0, "101.000", "50.000"),
            hour(1, "101.000", "50.400"))))
            .contains(energy("1.00", "0.40", "1.00", "0.40"));
    }

    //an hour that gives more than it takes is a settled export
    @Test
    void should_settle_the_export_of_an_hour_that_gives_more_than_it_takes() {
        assertThat(HourlyBalance.of(List.of(before("100.000", "50.000"), hour(12, "100.100", "52.100"))))
            .contains(energy("0.10", "2.10", "0.00", "2.00"));
    }

    //hour 1 without a reading: its energy is netted with hour 2 (0.5 taken, 0.4 given - 0.1 counts), the totals stay the
    //counter difference of the span
    @Test
    void should_net_an_hour_without_a_reading_with_the_next_known_one() {
        assertThat(HourlyBalance.of(List.of(before("100.000", "50.000"), hour(0, "100.500", "50.000"),
            hour(2, "101.000", "50.400"))))
            .contains(energy("1.00", "0.40", "0.60", "0.00"));
    }

    //the hours in any order, as the database may answer them
    @Test
    void should_take_the_hours_in_their_order_of_time() {
        assertThat(HourlyBalance.of(List.of(hour(1, "101.000", "50.400"), before("100.000", "50.000"),
            hour(0, "101.000", "50.000"))))
            .contains(energy("1.00", "0.40", "1.00", "0.40"));
    }

    //the first day of the service has no reading before it; a span without a reading is not known either
    @Test
    void should_not_know_a_span_without_the_reading_before_it_or_without_one_in_it() {
        assertThat(HourlyBalance.of(List.of(hour(0, "101.000", "50.000")))).isEmpty();
        assertThat(HourlyBalance.of(List.of(before("100.000", "50.000")))).isEmpty();
        assertThat(HourlyBalance.of(List.of())).isEmpty();
    }

    //a whole day of 24 hours sums its hours to 2 decimals
    @Test
    void should_sum_the_hours_of_a_day() {
        final List<GridHoursRepository.Point> points = new ArrayList<>(List.of(before("0.000", "0.000")));
        BigDecimal imported = BigDecimal.ZERO;
        BigDecimal exported = BigDecimal.ZERO;
        for (int hour = 0; hour < 24; hour++) {
            //even hours take 0.3 and give 0.1, odd hours give 0.2
            imported = imported.add(hour % 2 == 0 ? new BigDecimal("0.3") : BigDecimal.ZERO);
            exported = exported.add(hour % 2 == 0 ? new BigDecimal("0.1") : new BigDecimal("0.2"));
            points.add(new GridHoursRepository.Point(MIDNIGHT.plusHours(hour), imported, exported));
        }

        assertThat(HourlyBalance.of(points)).contains(energy("3.60", "3.60", "2.40", "2.40"));
    }
}
