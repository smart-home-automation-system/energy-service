package cloud.cholewa.energy.days;

import cloud.cholewa.energy.api.model.DayReply;
import cloud.cholewa.energy.api.model.MonthsReply;
import cloud.cholewa.energy.database.ElicznikRepository;
import cloud.cholewa.energy.database.EnergyDayEntity;
import cloud.cholewa.energy.database.EnergyDayRepository;
import cloud.cholewa.energy.error.EnergyError;
import cloud.cholewa.energy.error.EnergyException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

//the closed days and the billing year (HAS-331): the year from September, every closed day before it counting for the
//credit, the months without a day written out with days 0
class DaysServiceTest {

    private final EnergyDayRepository repository = mock(EnergyDayRepository.class);
    private final ElicznikRepository elicznik = mock(ElicznikRepository.class);
    private final DaysService service = new DaysService(repository, elicznik,
        new SettlementProperties(new BigDecimal("0.7"), 9, null));
    //HAS-562: the storage of the October 2026 invoice of Tauron, 571 kWh
    private final DaysService opened = new DaysService(repository, elicznik,
        new SettlementProperties(new BigDecimal("0.7"), 9, new SettlementProperties.Opening(YearMonth.of(2026, 10),
            List.of(new SettlementProperties.Lot(YearMonth.of(2026, 8), new BigDecimal("188")),
                new SettlementProperties.Lot(YearMonth.of(2026, 9), new BigDecimal("290")),
                new SettlementProperties.Lot(YearMonth.of(2026, 10), new BigDecimal("93"))))));

    @BeforeEach
    void noOperatorDays() {
        when(elicznik.findDays(any(), any())).thenReturn(Flux.empty());
    }

    private static EnergyDayEntity day(final LocalDate day, final Double imported, final Double exported) {
        return settledDay(day, imported, exported, null, null);
    }

    private static EnergyDayEntity settledDay(final LocalDate day, final Double imported, final Double exported,
                                              final Double settledImported, final Double settledExported) {
        return new EnergyDayEntity(day, 4.0, 1.0, 5.0, imported, exported, 1.0, 0.2, 15.4, 1.0, 0.727, null, null, null,
            settledImported, settledExported, day.plusDays(1).atStartOfDay());
    }

    //a day of the portal whose hours took and gave in different hours only - its settled figures are its sums
    private static ElicznikRepository.DayEnergy operatorDay(final LocalDate day, final BigDecimal imported,
                                                            final BigDecimal exported) {
        return new ElicznikRepository.DayEnergy(day, imported, exported, imported, exported);
    }

    private static GridEnergy today(final String imported, final String exported) {
        return new GridEnergy(new BigDecimal(imported), new BigDecimal(exported), new BigDecimal(imported),
            new BigDecimal(exported));
    }

    @Test
    void should_answer_the_closed_days() {
        final LocalDate day = LocalDate.of(2026, 11, 1);
        when(repository.findByDayBetweenOrderByDay(day, day)).thenReturn(Flux.just(day(day, 11.2, 0.0)));

        service.days(day, day).as(StepVerifier::create)
            .expectNext(List.of(new DayReply(day, 4.0, 1.0, 5.0, 11.2, 0.0, null, null, 1.0, 0.2, 15.4, 1.0, 0.727, null, null,
                null, null, null)))
            .verifyComplete();
    }

    //HAS-612: a day closed with its grid balanced hour by hour answers it beside the counters
    @Test
    void should_answer_the_settled_grid_of_a_day() {
        final LocalDate day = LocalDate.of(2026, 12, 11);
        when(repository.findByDayBetweenOrderByDay(day, day)).thenReturn(Flux.just(settledDay(day, 11.2, 0.6, 10.9, 0.3)));

        service.days(day, day).as(StepVerifier::create)
            .assertNext(days -> {
                assertThat(days.getFirst().settledImported()).isEqualTo(10.9);
                assertThat(days.getFirst().settledExported()).isEqualTo(0.3);
            })
            .verifyComplete();
    }

    //HAS-340: the same day as the meter of the operator counts it, beside the 3EM
    @Test
    void should_answer_the_day_of_the_operator_beside_the_3em() {
        final LocalDate day = LocalDate.of(2026, 11, 8);
        when(repository.findByDayBetweenOrderByDay(day, day)).thenReturn(Flux.just(day(day, 17.2, 0.6)));
        when(elicznik.findDays(day, day)).thenReturn(Flux.just(operatorDay(day,
            new BigDecimal("17.223"), new BigDecimal("0.598"))));

        service.days(day, day).as(StepVerifier::create)
            .assertNext(days -> {
                assertThat(days.getFirst().elicznikImport()).isEqualByComparingTo("17.223");
                assertThat(days.getFirst().elicznikExport()).isEqualByComparingTo("0.598");
            })
            .verifyComplete();
    }

    //HAS-340: the settlement of the operator from its first month, left out of the months without a day of the portal
    @Test
    void should_settle_the_months_of_the_operator() {
        when(repository.findByDayLessThanEqualOrderByDay(any())).thenReturn(Flux.empty());
        when(elicznik.findDays(any(), any())).thenReturn(Flux.just(
            operatorDay(LocalDate.of(2026, 10, 1), new BigDecimal("10"), new BigDecimal("100")),
            operatorDay(LocalDate.of(2026, 11, 1), new BigDecimal("20"), BigDecimal.ZERO)));

        service.months(2026).as(StepVerifier::create)
            .assertNext(reply -> {
                assertThat(reply.months().getFirst().elicznikCredited()).isNull();
                final MonthsReply.Month october = reply.months().get(1);
                assertThat(october.elicznikImported()).isEqualByComparingTo("10");
                assertThat(october.elicznikExported()).isEqualByComparingTo("100");
                assertThat(october.elicznikCredited()).isEqualByComparingTo("70");
                assertThat(october.elicznikBalance()).isEqualByComparingTo("60");
                assertThat(reply.months().get(2).elicznikBalance()).isEqualByComparingTo("40");
                assertThat(reply.months().get(3).elicznikBalance()).isNull();
            })
            .verifyComplete();
    }

    @Test
    void should_refuse_a_reversed_or_too_long_range() {
        final LocalDate from = LocalDate.of(2026, 1, 1);

        service.days(from, from.minusDays(1)).as(StepVerifier::create)
            .expectErrorSatisfies(failure -> assertThat(((EnergyException) failure).getError())
                .isEqualTo(EnergyError.INVALID_RANGE))
            .verify();
        service.days(from, from.plusDays(366)).as(StepVerifier::create)
            .expectErrorMessage("The range must not be longer than 366 days")
            .verify();
        verify(repository, never()).findByDayBetweenOrderByDay(any(), any());
    }

    //the billing year 2026 is September 2026 to August 2027; the credit of August 2026 carries into it
    @Test
    void should_settle_the_billing_year_from_september() {
        when(repository.findByDayLessThanEqualOrderByDay(LocalDate.of(2027, 8, 31))).thenReturn(Flux.just(
            day(LocalDate.of(2026, 8, 31), 0.0, 100.0),
            day(LocalDate.of(2026, 9, 1), 10.0, 0.0),
            day(LocalDate.of(2026, 9, 2), 5.0, null)));

        service.months(2026).as(StepVerifier::create)
            .assertNext(reply -> {
                assertThat(reply.from()).isEqualTo(YearMonth.of(2026, 9));
                assertThat(reply.to()).isEqualTo(YearMonth.of(2027, 8));
                assertThat(reply.ratio()).isEqualByComparingTo("0.7");
                assertThat(reply.months()).hasSize(12);
                final MonthsReply.Month september = reply.months().getFirst();
                assertThat(september.days()).isEqualTo(2);
                assertThat(september.imported()).isEqualByComparingTo("15");
                assertThat(september.exported()).isEqualByComparingTo("0");
                assertThat(september.production()).isEqualByComparingTo("10");
                assertThat(september.credited()).isEqualByComparingTo("0");
                assertThat(september.drawn()).isEqualByComparingTo("15");
                assertThat(september.stored()).isEqualByComparingTo("55");
                final MonthsReply.Month october = reply.months().get(1);
                assertThat(october.days()).isZero();
                assertThat(october.imported()).isNull();
                assertThat(october.stored()).isEqualByComparingTo("55");
                assertThat(reply.months().getLast().month()).isEqualTo(YearMonth.of(2027, 8));
                assertThat(reply.months().getLast().expired()).isEqualByComparingTo("55");
            })
            .verifyComplete();
    }

    @Test
    void should_answer_a_year_without_a_day() {
        when(repository.findByDayLessThanEqualOrderByDay(any())).thenReturn(Flux.empty());

        service.months(2030).as(StepVerifier::create)
            .assertNext(reply -> assertThat(reply.months()).hasSize(12).allSatisfy(month -> {
                assertThat(month.days()).isZero();
                assertThat(month.stored()).isEqualByComparingTo("0");
            }))
            .verifyComplete();
    }

    //HAS-562: the days of October the service recorded are in the invoice already - October answers the storage of the
    //invoice and no settlement, November draws from it; the operator side starts from the same storage
    @Test
    void should_settle_from_the_month_after_the_opening_balance() {
        when(repository.findByDayLessThanEqualOrderByDay(LocalDate.of(2027, 8, 31))).thenReturn(Flux.just(
            day(LocalDate.of(2026, 10, 27), 20.0, 1.0),
            day(LocalDate.of(2026, 11, 1), 100.0, 10.0)));
        when(elicznik.findDays(any(), any())).thenReturn(Flux.just(
            operatorDay(LocalDate.of(2026, 11, 3), new BigDecimal("50"), BigDecimal.ZERO)));

        opened.months(2026).as(StepVerifier::create)
            .assertNext(reply -> {
                final MonthsReply.Month september = reply.months().getFirst();
                assertThat(september.credited()).isNull();
                assertThat(september.stored()).isNull();
                final MonthsReply.Month october = reply.months().get(1);
                assertThat(october.days()).isEqualTo(1);
                assertThat(october.imported()).isEqualByComparingTo("20");
                assertThat(october.credited()).isNull();
                assertThat(october.drawn()).isNull();
                assertThat(october.bought()).isNull();
                assertThat(october.expired()).isNull();
                assertThat(october.stored()).isEqualByComparingTo("571");
                assertThat(october.elicznikBalance()).isNull();
                final MonthsReply.Month november = reply.months().get(2);
                assertThat(november.credited()).isEqualByComparingTo("7");
                assertThat(november.drawn()).isEqualByComparingTo("100");
                assertThat(november.bought()).isEqualByComparingTo("0");
                assertThat(november.stored()).isEqualByComparingTo("478");
                assertThat(november.elicznikImported()).isEqualByComparingTo("50");
                assertThat(november.elicznikBalance()).isEqualByComparingTo("521");
            })
            .verifyComplete();
    }

    //HAS-612: the settlement counts a day by its grid balanced hour by hour and a day closed before by its counters; the
    //month answers both, settledImported / settledExported only once a day of it was balanced; the side of the operator
    //by its hours balanced the same way
    @Test
    void should_settle_the_grid_balanced_hour_by_hour() {
        when(repository.findByDayLessThanEqualOrderByDay(LocalDate.of(2027, 8, 31))).thenReturn(Flux.just(
            day(LocalDate.of(2026, 10, 27), 20.0, 1.0),
            settledDay(LocalDate.of(2026, 11, 1), 100.0, 10.0, 92.0, 2.0),
            day(LocalDate.of(2026, 11, 2), 50.0, 5.0)));
        when(elicznik.findDays(any(), any())).thenReturn(Flux.just(new ElicznikRepository.DayEnergy(
            LocalDate.of(2026, 11, 3), new BigDecimal("50"), new BigDecimal("10"), new BigDecimal("45"),
            new BigDecimal("5"))));

        opened.months(2026).as(StepVerifier::create)
            .assertNext(reply -> {
                final MonthsReply.Month october = reply.months().get(1);
                assertThat(october.settledImported()).isNull();
                assertThat(october.settledExported()).isNull();
                final MonthsReply.Month november = reply.months().get(2);
                assertThat(november.imported()).isEqualByComparingTo("150");
                assertThat(november.exported()).isEqualByComparingTo("15");
                assertThat(november.settledImported()).isEqualByComparingTo("142");
                assertThat(november.settledExported()).isEqualByComparingTo("7");
                assertThat(november.credited()).isEqualByComparingTo("4.9");
                assertThat(november.drawn()).isEqualByComparingTo("142");
                assertThat(november.stored()).isEqualByComparingTo("433.9");
                assertThat(november.elicznikImported()).isEqualByComparingTo("45");
                assertThat(november.elicznikExported()).isEqualByComparingTo("5");
                assertThat(november.elicznikCredited()).isEqualByComparingTo("3.5");
                assertThat(november.elicznikBalance()).isEqualByComparingTo("529.5");
            })
            .verifyComplete();
    }

    //HAS-612: today shows its counters, the settlement counts it balanced hour by hour
    @Test
    void should_balance_today_by_its_settled_grid() {
        when(repository.findByDayLessThanEqualOrderByDay(LocalDate.of(2026, 11, 2))).thenReturn(Flux.just(
            settledDay(LocalDate.of(2026, 11, 2), 100.0, 10.0, 92.0, 2.0)));

        opened.balance(LocalDate.of(2026, 11, 3), new GridEnergy(new BigDecimal("6.1"), new BigDecimal("3.3"),
                new BigDecimal("4.0"), new BigDecimal("1.2"))).as(StepVerifier::create)
            .expectNext(new MonthBalance(YearMonth.of(2026, 11), 1, new BigDecimal("106.10"), new BigDecimal("13.30"),
                new BigDecimal("96.00"), new BigDecimal("0.00"), new BigDecimal("477.24")))
            .verifyComplete();
    }

    //HAS-562: the month of the daily summary - the closed days of every month before today and today itself
    @Test
    void should_balance_the_month_so_far_with_today() {
        when(repository.findByDayLessThanEqualOrderByDay(LocalDate.of(2026, 11, 2))).thenReturn(Flux.just(
            day(LocalDate.of(2026, 10, 27), 20.0, 1.0),
            day(LocalDate.of(2026, 11, 1), 100.0, 10.0),
            day(LocalDate.of(2026, 11, 2), 50.0, null)));

        opened.balance(LocalDate.of(2026, 11, 3), today("6.1", "3.3")).as(StepVerifier::create)
            .expectNext(new MonthBalance(YearMonth.of(2026, 11), 2, new BigDecimal("156.10"), new BigDecimal("13.30"),
                new BigDecimal("156.10"), new BigDecimal("0.00"), new BigDecimal("424.21")))
            .verifyComplete();
    }

    //without an opening the credit of the months before counts; on the first of a month only today is in the month
    @Test
    void should_balance_the_first_day_of_a_month_from_the_credit_of_the_months_before() {
        when(repository.findByDayLessThanEqualOrderByDay(LocalDate.of(2026, 11, 30))).thenReturn(Flux.just(
            day(LocalDate.of(2026, 11, 30), 0.0, 10.0)));

        service.balance(LocalDate.of(2026, 12, 1), today("12", "0")).as(StepVerifier::create)
            .expectNext(new MonthBalance(YearMonth.of(2026, 12), 0, new BigDecimal("12.00"), new BigDecimal("0.00"),
                new BigDecimal("7.00"), new BigDecimal("5.00"), new BigDecimal("0.00")))
            .verifyComplete();
    }

    //a month the opening balance already holds is not settled a second time
    @Test
    void should_leave_the_settlement_out_of_a_month_the_opening_holds() {
        when(repository.findByDayLessThanEqualOrderByDay(any())).thenReturn(Flux.empty());

        opened.balance(LocalDate.of(2026, 10, 30), today("1", "0")).as(StepVerifier::create)
            .expectNext(new MonthBalance(YearMonth.of(2026, 10), 0, new BigDecimal("1.00"), new BigDecimal("0.00"),
                null, null, null))
            .verifyComplete();
    }

    @Test
    void should_refuse_a_year_out_of_the_calendar() {
        service.months(1999).as(StepVerifier::create)
            .expectErrorSatisfies(failure -> assertThat(((EnergyException) failure).getError())
                .isEqualTo(EnergyError.INVALID_RANGE))
            .verify();
    }
}
