package cloud.cholewa.energy.days;

import cloud.cholewa.energy.database.GridHoursRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

//the net-metering month by month (HAS-331): an exported kWh credited at 0.7, the credit usable in its month and the
//eleven after, the imports drawing from the oldest credit first
class SettlementTest {

    private static final BigDecimal RATIO = new BigDecimal("0.7");

    private static Settlement.MonthEnergy month(final int year, final int month, final String imported,
                                                final String exported) {
        return new Settlement.MonthEnergy(YearMonth.of(year, month), new BigDecimal(imported), new BigDecimal(exported));
    }

    @Test
    void should_credit_the_export_and_draw_the_import_from_it() {
        final List<Settlement.MonthSettlement> settled = Settlement.settle(List.of(
            month(2026, 6, "100", "500"),
            month(2026, 7, "150", "100")), RATIO);

        assertThat(settled.get(0)).isEqualTo(new Settlement.MonthSettlement(YearMonth.of(2026, 6),
            new BigDecimal("350.00"), new BigDecimal("100.00"), new BigDecimal("0.00"), new BigDecimal("0.00"),
            new BigDecimal("250.00")));
        assertThat(settled.get(1)).isEqualTo(new Settlement.MonthSettlement(YearMonth.of(2026, 7),
            new BigDecimal("70.00"), new BigDecimal("150.00"), new BigDecimal("0.00"), new BigDecimal("0.00"),
            new BigDecimal("170.00")));
    }

    //a winter month imports more than the credit holds: the rest is bought
    @Test
    void should_buy_what_the_credit_does_not_cover() {
        final List<Settlement.MonthSettlement> settled = Settlement.settle(List.of(
            month(2026, 11, "0", "100"),
            month(2026, 12, "400", "10")), RATIO);

        assertThat(settled.get(1).drawn()).isEqualByComparingTo("77");
        assertThat(settled.get(1).bought()).isEqualByComparingTo("323");
        assertThat(settled.get(1).stored()).isEqualByComparingTo("0");
    }

    //the credit of June 2026 may be drawn up to May 2027 and lapses at the start of June 2027
    @Test
    void should_let_the_credit_expire_after_twelve_months() {
        final List<Settlement.MonthEnergy> months = new ArrayList<>();
        months.add(month(2026, 6, "0", "100"));
        for (YearMonth month = YearMonth.of(2026, 7); !month.isAfter(YearMonth.of(2027, 6)); month = month.plusMonths(1)) {
            months.add(new Settlement.MonthEnergy(month, BigDecimal.ZERO, BigDecimal.ZERO));
        }

        final List<Settlement.MonthSettlement> settled = Settlement.settle(months, RATIO);

        assertThat(settled.get(11).month()).isEqualTo(YearMonth.of(2027, 5));
        assertThat(settled.get(11).stored()).isEqualByComparingTo("70");
        assertThat(settled.get(12).month()).isEqualTo(YearMonth.of(2027, 6));
        assertThat(settled.get(12).expired()).isEqualByComparingTo("70");
        assertThat(settled.get(12).stored()).isEqualByComparingTo("0");
    }

    //the oldest credit first: what is drawn in spring is the credit that would lapse first
    @Test
    void should_draw_the_oldest_credit_first() {
        final List<Settlement.MonthEnergy> months = new ArrayList<>();
        months.add(month(2026, 6, "0", "100"));
        months.add(month(2026, 7, "0", "100"));
        for (YearMonth month = YearMonth.of(2026, 8); !month.isAfter(YearMonth.of(2027, 5)); month = month.plusMonths(1)) {
            months.add(new Settlement.MonthEnergy(month, BigDecimal.ZERO, BigDecimal.ZERO));
        }
        months.set(months.size() - 1, month(2027, 5, "50", "0"));
        months.add(month(2027, 6, "0", "0"));

        final List<Settlement.MonthSettlement> settled = Settlement.settle(months, RATIO);

        assertThat(settled.getLast().month()).isEqualTo(YearMonth.of(2027, 6));
        assertThat(settled.getLast().expired()).isEqualByComparingTo("20");
        assertThat(settled.getLast().stored()).isEqualByComparingTo("70");
    }

    //HAS-562, the invoices of Tauron of 2026: 869 kWh in the storage at the end of August, then September (197 in, 414
    //out) left 962 kWh and October (484 in, 133 out) 571 kWh - Tauron rounds a credit to whole kWh, the service to 0.01
    @Test
    void should_follow_the_invoices_of_tauron_from_an_opening_balance() {
        final List<Settlement.MonthSettlement> settled = Settlement.settle(List.of(
                month(2026, 9, "197", "414"),
                month(2026, 10, "484", "133")), RATIO,
            List.of(new SettlementProperties.Lot(YearMonth.of(2026, 8), new BigDecimal("869"))));

        assertThat(settled.get(0).drawn()).isEqualByComparingTo("197");
        assertThat(settled.get(0).bought()).isEqualByComparingTo("0");
        assertThat(settled.get(0).stored()).isCloseTo(new BigDecimal("962"), within(BigDecimal.ONE));
        assertThat(settled.get(1).drawn()).isEqualByComparingTo("484");
        assertThat(settled.get(1).stored()).isCloseTo(new BigDecimal("571"), within(BigDecimal.ONE));
    }

    //HAS-612, the invoice of Tauron of November 2026: 1017 kWh imported and 12 exported as Tauron settles them, while its
    //excise counts the 1024 kWh its meter took - Tauron balances every hour and only the net of the hour counts. A fixture
    //of hours as its meter counted them (1024 in, 19 out: one hour taking, one taking and giving, one giving) balanced
    //by HourlyBalance and settled from the storage of the October invoice: 8 credited, the 571 of the storage drawn (with
    //the credit of November itself, which Tauron nets against the month), 438 bought, nothing left - Tauron rounds to
    //whole kWh
    @Test
    void should_reproduce_the_november_invoice_of_tauron_from_its_hours() {
        final LocalDateTime midnight = LocalDateTime.of(2026, 11, 1, 0, 0);
        final GridEnergy november = HourlyBalance.of(List.of(
            new GridHoursRepository.Point(null, new BigDecimal("5000.000"), new BigDecimal("2000.000")),
            new GridHoursRepository.Point(midnight, new BigDecimal("6009.000"), new BigDecimal("2000.000")),
            new GridHoursRepository.Point(midnight.plusHours(1), new BigDecimal("6024.000"), new BigDecimal("2007.000")),
            new GridHoursRepository.Point(midnight.plusHours(2), new BigDecimal("6024.000"), new BigDecimal("2019.000"))))
            .orElseThrow();

        final Settlement.MonthSettlement settled = Settlement.settle(List.of(new Settlement.MonthEnergy(
                YearMonth.of(2026, 11), november.settledImported(), november.settledExported())), RATIO,
            List.of(new SettlementProperties.Lot(YearMonth.of(2026, 8), new BigDecimal("188")),
                new SettlementProperties.Lot(YearMonth.of(2026, 9), new BigDecimal("290")),
                new SettlementProperties.Lot(YearMonth.of(2026, 10), new BigDecimal("93")))).getFirst();

        assertThat(november.imported()).isEqualByComparingTo("1024");
        assertThat(november.exported()).isEqualByComparingTo("19");
        assertThat(november.settledImported()).isEqualByComparingTo("1017");
        assertThat(november.settledExported()).isEqualByComparingTo("12");
        assertThat(settled.credited()).isCloseTo(new BigDecimal("8"), within(new BigDecimal("0.5")));
        assertThat(settled.drawn().subtract(settled.credited())).isEqualByComparingTo("571");
        assertThat(settled.bought()).isCloseTo(new BigDecimal("438"), within(new BigDecimal("0.5")));
        assertThat(settled.stored()).isEqualByComparingTo("0");
    }

    //the lots of the opening are drawn the oldest first, in whatever order they are given, before the credit of the
    //month itself; what they do not cover is bought
    @Test
    void should_draw_the_oldest_lot_of_the_opening_first_and_buy_the_rest() {
        final List<SettlementProperties.Lot> opening = List.of(
            new SettlementProperties.Lot(YearMonth.of(2026, 10), new BigDecimal("93")),
            new SettlementProperties.Lot(YearMonth.of(2026, 8), new BigDecimal("188")),
            new SettlementProperties.Lot(YearMonth.of(2026, 9), new BigDecimal("290")));

        final List<Settlement.MonthSettlement> drawn = Settlement.settle(List.of(month(2026, 11, "200", "10")), RATIO,
            opening);
        final List<Settlement.MonthSettlement> bought = Settlement.settle(List.of(month(2026, 11, "700", "10")), RATIO,
            opening);

        assertThat(drawn.getFirst()).isEqualTo(new Settlement.MonthSettlement(YearMonth.of(2026, 11),
            new BigDecimal("7.00"), new BigDecimal("200.00"), new BigDecimal("0.00"), new BigDecimal("0.00"),
            new BigDecimal("378.00")));
        assertThat(bought.getFirst().drawn()).isEqualByComparingTo("578");
        assertThat(bought.getFirst().bought()).isEqualByComparingTo("122");
        assertThat(bought.getFirst().stored()).isEqualByComparingTo("0");
    }

    //a lot of the opening lapses by its own month: the credit of August 2026 at the start of August 2027
    @Test
    void should_let_a_lot_of_the_opening_expire_twelve_months_after_its_month() {
        final List<Settlement.MonthEnergy> months = new ArrayList<>();
        for (YearMonth month = YearMonth.of(2026, 11); !month.isAfter(YearMonth.of(2027, 8)); month = month.plusMonths(1)) {
            months.add(new Settlement.MonthEnergy(month, BigDecimal.ZERO, BigDecimal.ZERO));
        }

        final List<Settlement.MonthSettlement> settled = Settlement.settle(months, RATIO, List.of(
            new SettlementProperties.Lot(YearMonth.of(2026, 8), new BigDecimal("188")),
            new SettlementProperties.Lot(YearMonth.of(2026, 9), new BigDecimal("290"))));

        assertThat(settled.get(8).month()).isEqualTo(YearMonth.of(2027, 7));
        assertThat(settled.get(8).stored()).isEqualByComparingTo("478");
        assertThat(settled.getLast().expired()).isEqualByComparingTo("188");
        assertThat(settled.getLast().stored()).isEqualByComparingTo("290");
    }
}
