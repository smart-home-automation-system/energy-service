package cloud.cholewa.energy.days;

import cloud.cholewa.energy.api.model.DayReply;
import cloud.cholewa.energy.api.model.MonthsReply;
import cloud.cholewa.energy.database.ElicznikRepository;
import cloud.cholewa.energy.database.EnergyDayEntity;
import cloud.cholewa.energy.database.EnergyDayRepository;
import cloud.cholewa.energy.error.EnergyException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.Month;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

//GET /home/energy/days and /months (HAS-331): the closed days of energy_day and the billing year with its net-metering
//(Settlement). The months read every closed day up to the end of the year asked - the credit of a month depends on every
//month before it; energy_day holds a row a day, a few hundred a year.
//The settlement counts the grid as Tauron settles it (HAS-612): a day by its settled imported / exported - balanced hour by
//hour - and a day closed before them by its imported / exported; the side of the operator by its hours balanced the same
//way
@Service
@RequiredArgsConstructor
public class DaysService {

    static final long MAX_DAYS = 366;
    private static final int MIN_YEAR = 2000;
    private static final int MAX_YEAR = 9999;

    private final EnergyDayRepository energyDayRepository;
    private final ElicznikRepository elicznikRepository;
    private final SettlementProperties settlementProperties;

    //the closed days of [from, to], both included, at most MAX_DAYS
    public Mono<List<DayReply>> days(final LocalDate from, final LocalDate to) {
        return Mono.justOrEmpty(daysViolation(from, to))
            .flatMap(Mono::<List<DayReply>>error)
            .switchIfEmpty(Mono.defer(() -> energyDayRepository.findByDayBetweenOrderByDay(from, to)
                .collectList()
                .zipWhen(days -> elicznikRepository.findDays(from, to)
                    .collectMap(ElicznikRepository.DayEnergy::day, Function.identity()))
                .map(both -> both.getT1().stream()
                    .map(day -> reply(day, both.getT2().get(day.day())))
                    .toList())));
    }

    //the billing year that starts in the month energy.settlement.period-start of "year"
    public Mono<MonthsReply> months(final int year) {
        return Mono.just(year)
            .filter(asked -> asked >= MIN_YEAR && asked < MAX_YEAR)
            .switchIfEmpty(Mono.error(() -> EnergyException.invalidRange(
                "year must be within " + MIN_YEAR + " to " + (MAX_YEAR - 1))))
            .flatMap(this::billingYear);
    }

    private Mono<MonthsReply> billingYear(final int year) {
        final YearMonth first = YearMonth.of(year, settlementProperties.periodStart());
        final YearMonth last = first.plusMonths(11);
        return energyDayRepository.findByDayLessThanEqualOrderByDay(last.atEndOfMonth())
            .collectList()
            .zipWhen(days -> operatorDays(last))
            .map(both -> reply(year, first, last, both.getT1(), both.getT2()));
    }

    private Mono<List<ElicznikRepository.DayEnergy>> operatorDays(final YearMonth last) {
        return elicznikRepository.findDays(LocalDate.of(MIN_YEAR, Month.JANUARY, 1), last.atEndOfMonth()).collectList();
    }

    //The month of "day" as the settlement counts it so far (HAS-562), for the daily summary: every closed day up to the
    //day before - the credit of a month depends on every month before it - with the grid of today added to the month
    //(GridEnergy.NONE when the day going on is not counted): imported / exported to what the month shows, its settled
    //figures to what the settlement counts (HAS-612)
    public Mono<MonthBalance> balance(final LocalDate day, final GridEnergy today) {
        return energyDayRepository.findByDayLessThanEqualOrderByDay(day.minusDays(1))
            .collectList()
            .map(days -> balance(YearMonth.from(day), days, today));
    }

    private MonthBalance balance(final YearMonth month, final List<EnergyDayEntity> days, final GridEnergy today) {
        final Map<YearMonth, List<EnergyDayEntity>> byMonth = byMonth(days);
        final List<EnergyDayEntity> ofMonth = byMonth.getOrDefault(month, List.of());
        final BigDecimal imported = scaled(total(ofMonth, EnergyDayEntity::imported).add(today.imported()));
        final BigDecimal exported = scaled(total(ofMonth, EnergyDayEntity::exported).add(today.exported()));
        final List<Settlement.MonthEnergy> energies = energies(firstMonth(days, month), month.minusMonths(1), byMonth);
        energies.add(new Settlement.MonthEnergy(month,
            scaled(total(ofMonth, DaysService::settledImported).add(today.settledImported())),
            scaled(total(ofMonth, DaysService::settledExported).add(today.settledExported()))));
        final Optional<Settlement.MonthSettlement> settlement = Optional.ofNullable(settle(energies).get(month));
        return new MonthBalance(month, ofMonth.size(), imported, exported,
            settlement.map(Settlement.MonthSettlement::drawn).orElse(null),
            settlement.map(Settlement.MonthSettlement::bought).orElse(null),
            settlement.map(Settlement.MonthSettlement::stored).orElse(null));
    }

    private MonthsReply reply(final int year, final YearMonth first, final YearMonth last,
                              final List<EnergyDayEntity> days, final List<ElicznikRepository.DayEnergy> operator) {
        final Map<YearMonth, List<EnergyDayEntity>> byMonth = byMonth(days);
        final Map<YearMonth, Settlement.MonthSettlement> settled = settle(energies(firstMonth(days, first), last,
            byMonth));
        final Map<YearMonth, List<ElicznikRepository.DayEnergy>> operatorByMonth = operator.stream()
            .collect(Collectors.groupingBy(day -> YearMonth.from(day.day())));
        final Map<YearMonth, Settlement.MonthSettlement> operatorSettled = operatorSettlement(operator, operatorByMonth,
            last);
        final List<MonthsReply.Month> months = new ArrayList<>();
        for (YearMonth month = first; !month.isAfter(last); month = month.plusMonths(1)) {
            months.add(month(month, byMonth.getOrDefault(month, List.of()), settled.get(month),
                operatorByMonth.getOrDefault(month, List.of()), operatorSettled.get(month)));
        }
        return new MonthsReply(year, first, last, settlementProperties.ratio(), months);
    }

    //A month of the answer: settlement, byOperator - null for a month that is not settled (HAS-562: the month of the
    //opening balance and those before it), whose settlement is left out; the month of the opening answers the storage
    //of the invoice - on the side of the operator only when the portal served a day of it
    private MonthsReply.Month month(final YearMonth month, final List<EnergyDayEntity> ofMonth,
                                    final Settlement.MonthSettlement settlement,
                                    final List<ElicznikRepository.DayEnergy> ofOperator,
                                    final Settlement.MonthSettlement byOperator) {
        final Optional<Settlement.MonthSettlement> settled = Optional.ofNullable(settlement);
        final Optional<List<ElicznikRepository.DayEnergy>> served = Optional.of(ofOperator)
            .filter(ofPortal -> !ofPortal.isEmpty());
        final Optional<Settlement.MonthSettlement> operatorSettled = served.map(ofPortal -> byOperator);
        return new MonthsReply.Month(month, ofMonth.size(),
            sumOrNull(ofMonth, EnergyDayEntity::production), sumOrNull(ofMonth, EnergyDayEntity::imported),
            sumOrNull(ofMonth, EnergyDayEntity::exported), settledOrNull(ofMonth, DaysService::settledImported),
            settledOrNull(ofMonth, DaysService::settledExported), sumOrNull(ofMonth, EnergyDayEntity::houseLoad),
            settled.map(Settlement.MonthSettlement::credited).orElse(null),
            settled.map(Settlement.MonthSettlement::drawn).orElse(null),
            settled.map(Settlement.MonthSettlement::bought).orElse(null),
            settled.map(Settlement.MonthSettlement::expired).orElse(null),
            settled.map(Settlement.MonthSettlement::stored).or(() -> openingStored(month)).orElse(null),
            served.map(ofPortal -> operatorTotal(ofPortal, ElicznikRepository.DayEnergy::settledImported)).orElse(null),
            served.map(ofPortal -> operatorTotal(ofPortal, ElicznikRepository.DayEnergy::settledExported)).orElse(null),
            operatorSettled.map(Settlement.MonthSettlement::credited).orElse(null),
            operatorSettled.map(Settlement.MonthSettlement::stored)
                .or(() -> served.flatMap(ofPortal -> openingStored(month))).orElse(null));
    }

    //the side of the operator (HAS-340): the months from the first one the portal served a day of, without gaps, to "last"
    private Map<YearMonth, Settlement.MonthSettlement> operatorSettlement(
        final List<ElicznikRepository.DayEnergy> operator,
        final Map<YearMonth, List<ElicznikRepository.DayEnergy>> byMonth, final YearMonth last) {
        if (operator.isEmpty()) {
            return Map.of();
        }
        final List<Settlement.MonthEnergy> energies = new ArrayList<>();
        for (YearMonth month = YearMonth.from(operator.getFirst().day()); !month.isAfter(last); month = month.plusMonths(1)) {
            final List<ElicznikRepository.DayEnergy> ofMonth = byMonth.getOrDefault(month, List.of());
            energies.add(new Settlement.MonthEnergy(month,
                operatorTotal(ofMonth, ElicznikRepository.DayEnergy::settledImported),
                operatorTotal(ofMonth, ElicznikRepository.DayEnergy::settledExported)));
        }
        return settle(energies);
    }

    //The settlement of the months given, in order and without gaps. With an opening balance (HAS-562) only the months
    //after it are settled - the invoice it was read from settled the others, so they are not in the answer - and the
    //credit that invoice left is held before the first of them
    private Map<YearMonth, Settlement.MonthSettlement> settle(final List<Settlement.MonthEnergy> energies) {
        final Optional<SettlementProperties.Opening> opening = settlementProperties.openingBalance();
        final List<Settlement.MonthEnergy> counted = energies.stream()
            .filter(energy -> opening.map(balance -> energy.month().isAfter(balance.asOf())).orElse(true))
            .toList();
        return Settlement.settle(counted, settlementProperties.ratio(),
                opening.map(SettlementProperties.Opening::lots).orElse(List.of())).stream()
            .collect(Collectors.toMap(Settlement.MonthSettlement::month, Function.identity()));
    }

    //what the storage held at the end of the month of the opening balance - the only month it answers
    private Optional<BigDecimal> openingStored(final YearMonth month) {
        return settlementProperties.openingBalance()
            .filter(opening -> opening.asOf().equals(month))
            .map(opening -> scaled(opening.total()));
    }

    private static Map<YearMonth, List<EnergyDayEntity>> byMonth(final List<EnergyDayEntity> days) {
        return days.stream().collect(Collectors.groupingBy(day -> YearMonth.from(day.day())));
    }

    //the month of the first closed day when it is before "first", else "first"
    private static YearMonth firstMonth(final List<EnergyDayEntity> days, final YearMonth first) {
        return days.stream().findFirst().map(day -> YearMonth.from(day.day()))
            .filter(firstDay -> firstDay.isBefore(first)).orElse(first);
    }

    //the energy of every month of [from, to], none for a range that is empty
    private static List<Settlement.MonthEnergy> energies(final YearMonth from, final YearMonth to,
                                                         final Map<YearMonth, List<EnergyDayEntity>> byMonth) {
        final List<Settlement.MonthEnergy> energies = new ArrayList<>();
        for (YearMonth month = from; !month.isAfter(to); month = month.plusMonths(1)) {
            final List<EnergyDayEntity> ofMonth = byMonth.getOrDefault(month, List.of());
            energies.add(new Settlement.MonthEnergy(month, total(ofMonth, DaysService::settledImported),
                total(ofMonth, DaysService::settledExported)));
        }
        return energies;
    }

    //what the settlement counts of a day (HAS-612): its grid balanced hour by hour, its counters on a day closed before
    private static Double settledImported(final EnergyDayEntity day) {
        return Optional.ofNullable(day.settledImported()).orElse(day.imported());
    }

    private static Double settledExported(final EnergyDayEntity day) {
        return Optional.ofNullable(day.settledExported()).orElse(day.exported());
    }

    //what the settlement counts of the days, null while none of them was balanced hour by hour
    private static BigDecimal settledOrNull(final List<EnergyDayEntity> days,
                                            final Function<EnergyDayEntity, Double> value) {
        return days.stream().anyMatch(day -> day.settledImported() != null && day.settledExported() != null)
            ? sumOrNull(days, value) : null;
    }

    private static BigDecimal scaled(final BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal operatorTotal(final List<ElicznikRepository.DayEnergy> days,
                                            final Function<ElicznikRepository.DayEnergy, BigDecimal> value) {
        return days.stream().map(value).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add)
            .setScale(2, RoundingMode.HALF_UP);
    }

    //the sum of the known values of the days, 0 without one - what the settlement counts
    private static BigDecimal total(final List<EnergyDayEntity> days, final Function<EnergyDayEntity, Double> value) {
        return Optional.ofNullable(sumOrNull(days, value)).orElse(BigDecimal.ZERO);
    }

    //the sum of the known values of the days, null when no day knows it
    private static BigDecimal sumOrNull(final List<EnergyDayEntity> days, final Function<EnergyDayEntity, Double> value) {
        final List<BigDecimal> known = days.stream().map(value).filter(Objects::nonNull).map(BigDecimal::valueOf).toList();
        return known.isEmpty() ? null
            : known.stream().reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
    }

    private static Optional<EnergyException> daysViolation(final LocalDate from, final LocalDate to) {
        if (from.getYear() < MIN_YEAR || to.getYear() >= MAX_YEAR) {
            return Optional.of(EnergyException.invalidRange("from and to must be within the years " + MIN_YEAR + " to "
                + (MAX_YEAR - 1)));
        }
        if (to.isBefore(from)) {
            return Optional.of(EnergyException.invalidRange("from must not be after to"));
        }
        if (ChronoUnit.DAYS.between(from, to) >= MAX_DAYS) {
            return Optional.of(EnergyException.invalidRange("The range must not be longer than " + MAX_DAYS + " days"));
        }
        return Optional.empty();
    }

    private static DayReply reply(final EnergyDayEntity day, final ElicznikRepository.DayEnergy operator) {
        final Optional<ElicznikRepository.DayEnergy> byOperator = Optional.ofNullable(operator);
        return new DayReply(day.day(), day.solaxYield(), day.sofarYield(), day.production(), day.imported(),
            day.exported(), day.settledImported(), day.settledExported(), day.charged(), day.discharged(), day.houseLoad(),
            day.selfConsumption(), day.gridShare(),
            day.cloudYield(), day.cloudImported(), day.cloudExported(),
            byOperator.map(ElicznikRepository.DayEnergy::imported).orElse(null),
            byOperator.map(ElicznikRepository.DayEnergy::exported).orElse(null));
    }
}
