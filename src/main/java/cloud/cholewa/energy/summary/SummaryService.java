package cloud.cholewa.energy.summary;

import cloud.cholewa.energy.api.model.BatteryReply;
import cloud.cholewa.energy.api.model.FlowsReply;
import cloud.cholewa.energy.api.model.HistoryReply;
import cloud.cholewa.energy.api.model.InverterReply;
import cloud.cholewa.energy.database.SourceAlertEntity;
import cloud.cholewa.energy.database.SourceAlertRepository;
import cloud.cholewa.energy.days.DaysService;
import cloud.cholewa.energy.days.GridEnergy;
import cloud.cholewa.energy.days.GridHours;
import cloud.cholewa.energy.days.MonthBalance;
import cloud.cholewa.energy.days.SettlementProperties;
import cloud.cholewa.energy.flows.FlowsService;
import cloud.cholewa.energy.history.HistoryService;
import cloud.cholewa.energy.inverter.BatteryService;
import cloud.cholewa.energy.inverter.InverterService;
import cloud.cholewa.energy.time.HouseTimes;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

//The numbers of the daily energy summary (HAS-339) at a moment of the house:
//- the day so far: "today" of GET /flows (the daily counters of both inverters, the grid meter since midnight, the
//  daily counters of the battery) and the daily counter of each inverter as GET /inverters answers it - a stale one is
//  not known; the SOC now as GET /battery answers it;
//- the hour of the highest production: the buckets of pv-power since midnight averaged per hour of the house; none
//  without a point above 0, or when the history cannot be read (a WARN - the rest of the summary stands);
//- the silence of a source: its silent episodes of source_alert (the SOLAX dongle, the grid meter - HAS-332) cover more
//  than half of the day so far;
//- the month: as the settlement counts it (DaysService.balance, HAS-562) - its closed days and today when its grid is
//  known, what the storage covered of its imports, what was bought and what the storage still holds - today settled as
//  Tauron settles it, hour by hour since midnight (GridHours, HAS-612), by its counters when its hours are not known.
//One query after the other - the pool has two connections. A database that fails fails the summary (the watch tries
//again)
@Slf4j
@Service
@RequiredArgsConstructor
public class SummaryService {

    static final String SILENT = "silent";
    private static final String SOLAX = "solax";
    private static final String SOFAR = "sofar";
    private static final String METER = "meter";
    private static final String PV_POWER = "pv-power";

    private final FlowsService flowsService;
    private final InverterService inverterService;
    private final BatteryService batteryService;
    private final HistoryService historyService;
    private final SourceAlertRepository sourceAlertRepository;
    private final DaysService daysService;
    private final GridHours gridHours;
    private final SettlementProperties settlementProperties;

    private record Day(FlowsReply.Today today, BigDecimal solax, BigDecimal sofar, BigDecimal soc) {
    }

    public Mono<DaySummary> summary(final LocalDateTime now) {
        final LocalDateTime midnight = now.toLocalDate().atStartOfDay();
        return day()
            .zipWhen(day -> peak(midnight, now))
            .zipWhen(read -> silent(midnight, now))
            .zipWhen(read -> month(now, read.getT1().getT1().today(), read.getT2()))
            .map(read -> {
                final Day day = read.getT1().getT1().getT1();
                final Optional<DaySummary.Peak> peak = read.getT1().getT1().getT2();
                final Collection<String> silent = read.getT1().getT2();
                return summary(now, day, peak.orElse(null), silent, read.getT2().orElse(null));
            });
    }

    private Mono<Day> day() {
        return flowsService.flows()
            .zipWhen(flows -> dailyYield(SOLAX))
            .zipWhen(read -> dailyYield(SOFAR))
            .zipWhen(read -> batteryService.battery())
            .map(read -> new Day(
                Optional.ofNullable(read.getT1().getT1().getT1().today()).orElseGet(SummaryService::nothingToday),
                read.getT1().getT1().getT2().orElse(null),
                read.getT1().getT2().orElse(null),
                soc(read.getT2())));
    }

    private static FlowsReply.Today nothingToday() {
        return new FlowsReply.Today(null, null, null, null, null, null, null, null);
    }

    //the daily counter of an inverter while it is not stale; an inverter not registered, or a registry not known, is
    //not known
    private Mono<Optional<BigDecimal>> dailyYield(final String id) {
        return inverterService.inverter(id)
            .map(reply -> Optional.of(reply).filter(fresh -> !fresh.stale()).map(InverterReply::dailyYield)
                .map(BigDecimal::valueOf))
            .onErrorResume(failure -> Mono.just(Optional.empty()))
            .defaultIfEmpty(Optional.empty());
    }

    private static BigDecimal soc(final BatteryReply battery) {
        return Optional.of(battery).filter(fresh -> !fresh.stale()).map(BatteryReply::soc).map(BigDecimal::valueOf)
            .orElse(null);
    }

    private Mono<Optional<DaySummary.Peak>> peak(final LocalDateTime midnight, final LocalDateTime now) {
        return historyService.history(PV_POWER, midnight, now)
            .map(history -> peakOf(history.points()))
            .onErrorResume(failure -> Mono.fromRunnable(() -> log.warn(
                    "The production of the day could not be read for the daily summary: {}", failure.toString()))
                .thenReturn(Optional.empty()));
    }

    //the hour with the highest average of its buckets; none without a point above 0
    static Optional<DaySummary.Peak> peakOf(final List<HistoryReply.Point> points) {
        final Map<LocalTime, List<BigDecimal>> byHour = points.stream()
            .filter(point -> point.avg() != null)
            .collect(Collectors.groupingBy(point -> point.at().toLocalTime().truncatedTo(ChronoUnit.HOURS),
                Collectors.mapping(HistoryReply.Point::avg, Collectors.toList())));
        return byHour.entrySet().stream()
            .map(hour -> new DaySummary.Peak(hour.getKey(), average(hour.getValue())))
            .filter(peak -> peak.averageWatts().signum() > 0)
            .max(Comparator.comparing(DaySummary.Peak::averageWatts));
    }

    private static BigDecimal average(final List<BigDecimal> values) {
        return values.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
            .divide(BigDecimal.valueOf(values.size()), 2, RoundingMode.HALF_UP);
    }

    //the sources whose silent episodes cover more than half of [midnight, now)
    private Mono<Collection<String>> silent(final LocalDateTime midnight, final LocalDateTime now) {
        return sourceAlertRepository.findOverlapping(SILENT, midnight, now)
            .collectList()
            .map(episodes -> silentOf(episodes, midnight, now));
    }

    static Collection<String> silentOf(final List<SourceAlertEntity> episodes, final LocalDateTime midnight,
                                       final LocalDateTime now) {
        final Duration half = HouseTimes.between(midnight, now).dividedBy(2);
        return episodes.stream()
            .collect(Collectors.groupingBy(SourceAlertEntity::source,
                Collectors.reducing(Duration.ZERO, episode -> covered(episode, midnight, now), Duration::plus)))
            .entrySet().stream()
            .filter(source -> source.getValue().compareTo(half) > 0)
            .map(Map.Entry::getKey)
            .collect(Collectors.toSet());
    }

    private static Duration covered(final SourceAlertEntity episode, final LocalDateTime midnight,
                                    final LocalDateTime now) {
        final LocalDateTime start = episode.openedAt().isBefore(midnight) ? midnight : episode.openedAt();
        final LocalDateTime end = Optional.ofNullable(episode.closedAt()).filter(closed -> closed.isBefore(now))
            .orElse(now);
        return end.isAfter(start) ? HouseTimes.between(start, end) : Duration.ZERO;
    }

    //the month as the settlement counts it, with today when its grid is known and the meter was not silent for most of
    //it; none for a month without a closed day whose today does not count
    private Mono<Optional<DaySummary.Month>> month(final LocalDateTime now, final FlowsReply.Today today,
                                                   final Collection<String> silent) {
        final boolean withToday = !silent.contains(METER) && today.imported() != null && today.exported() != null;
        return gridToday(now, today, withToday)
            .flatMap(grid -> daysService.balance(now.toLocalDate(), grid))
            .map(balance -> monthOf(balance, withToday));
    }

    //the grid of today the month counts: none when today does not count
    private Mono<GridEnergy> gridToday(final LocalDateTime now, final FlowsReply.Today today, final boolean withToday) {
        return Mono.just(withToday)
            .filter(Boolean::booleanValue)
            .flatMap(counted -> settledToday(now, today))
            .defaultIfEmpty(GridEnergy.NONE);
    }

    //today as /flows counts it, settled by its hours since midnight - by the counters of /flows while the hours are not
    //known
    private Mono<GridEnergy> settledToday(final LocalDateTime now, final FlowsReply.Today today) {
        return gridHours.between(now.toLocalDate().atStartOfDay(), now)
            .map(hours -> new GridEnergy(today.imported(), today.exported(), hours.settledImported(),
                hours.settledExported()))
            .defaultIfEmpty(new GridEnergy(today.imported(), today.exported(), today.imported(), today.exported()));
    }

    private Optional<DaySummary.Month> monthOf(final MonthBalance balance, final boolean withToday) {
        return Optional.of(balance)
            .filter(counted -> counted.days() > 0 || withToday)
            .map(counted -> new DaySummary.Month(counted.month(), counted.imported(), counted.exported(),
                settlementProperties.ratio(), withToday, counted.drawn(), counted.bought(), counted.stored()));
    }

    private DaySummary summary(final LocalDateTime now, final Day day, final DaySummary.Peak peak,
                               final Collection<String> silent, final DaySummary.Month month) {
        final FlowsReply.Today today = day.today();
        return new DaySummary(now, day.solax(), day.sofar(), today.production(), peak, today.houseLoad(),
            today.selfConsumption(), today.imported(), today.exported(), today.charged(), today.discharged(),
            day.soc(), month, silent.contains(SOLAX), silent.contains(METER));
    }
}
