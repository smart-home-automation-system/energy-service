package cloud.cholewa.energy.charge;

import cloud.cholewa.commons.scheduling.ScheduledPass;
import cloud.cholewa.energy.api.model.BatteryReply;
import cloud.cholewa.energy.api.model.GridStateReply;
import cloud.cholewa.energy.database.BatteryChargeRunEntity;
import cloud.cholewa.energy.database.BatteryChargeRunRepository;
import cloud.cholewa.energy.database.EnergyReserveEntity;
import cloud.cholewa.energy.database.SourceAlertRepository;
import cloud.cholewa.energy.error.EnergyError;
import cloud.cholewa.energy.error.EnergyException;
import cloud.cholewa.energy.frequency.FrequencyState;
import cloud.cholewa.energy.inverter.BatteryService;
import cloud.cholewa.energy.outage.GridOutageService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

//The top-up of the battery to its reserve from the grid (HAS-586): every minute the state of charge of the SOLAX
//battery (BatteryService - the dongle, or the SolaX cloud standing for it; never stale) against the reserve, judged by
//ReserveTopUpRules. Once due, a charge of HAS-336 to the level with the source reserve (ChargeService.startTopUp) - in
//the lane of the charges, followed by ChargeWatch, its start and end told on Discord as any charge, its end writing the
//reserve back. A start refused for a moment (a write within the minute, another charge, the target reached meanwhile) is
//tried with the next pass; any other refusal is logged, told once and tried again after retryAfter - as a top-up that
//did not end by its target (the newest run). It reads only besides the start - its queries one after the other, outside the
//lane of the commands. The count and the pause are in memory - a restart counts anew. Bounded at LIMIT
@Slf4j
@Component
@RequiredArgsConstructor
public class ReserveTopUpWatch {

    static final Duration LIMIT = Duration.ofSeconds(50);
    private static final Set<String> WRITTEN = Set.of(ReserveService.SENT, ReserveService.TAKEN);
    private static final Set<EnergyError> FOR_A_MOMENT = Set.of(EnergyError.WRITE_TOO_SOON,
        EnergyError.CHARGE_IN_PROGRESS, EnergyError.TARGET_REACHED);

    private final ReserveService reserveService;
    private final ChargeService chargeService;
    private final BatteryChargeRunRepository runs;
    private final SourceAlertRepository sourceAlertRepository;
    private final BatteryService batteryService;
    private final GridOutageService gridOutageService;
    private final FrequencyState frequencyState;
    private final ReserveSocProperties socProperties;
    private final ReserveTopUpProperties properties;
    private final Clock clock;
    private final AtomicReference<LocalDateTime> since = new AtomicReference<>();
    private final AtomicReference<LocalDateTime> refusedUntil = new AtomicReference<>();

    @Scheduled(initialDelayString = "PT70S", fixedDelayString = "PT1M")
    Mono<Void> check() {
        return ScheduledPass.bounded("battery reserve top-up", LIMIT, () -> Mono.defer(this::checkOnce));
    }

    Mono<Void> checkOnce() {
        final LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        return reserveService.read()
            .flatMap(row -> withRun(row, now))
            .flatMap(seen -> act(seen, now))
            .onErrorResume(failure -> Mono.fromRunnable(() -> log.warn(
                "The top-up of the battery to its reserve could not be judged, tried again with the next pass: {}",
                failure.toString())));
    }

    private Mono<ReserveTopUpRules.Seen> withRun(final EnergyReserveEntity row, final LocalDateTime now) {
        return runs.findFirstByOrderByRequestedAtDesc()
            .map(Optional::of)
            .defaultIfEmpty(Optional.empty())
            .flatMap(last -> withFloor(row, last, now));
    }

    private Mono<ReserveTopUpRules.Seen> withFloor(final EnergyReserveEntity row,
                                                   final Optional<BatteryChargeRunEntity> last,
                                                   final LocalDateTime now) {
        return sourceAlertRepository.findByClosedAtIsNullAndSourceAndKind(ReserveFloorRules.SOURCE,
                ReserveFloorRules.KIND)
            .hasElements()
            .flatMap(floorTold -> withSoc(row, conditions(row, floorTold, now), last, now));
    }

    private Mono<ReserveTopUpRules.Seen> withSoc(final EnergyReserveEntity row,
                                                 final ReserveTopUpRules.Conditions conditions,
                                                 final Optional<BatteryChargeRunEntity> last,
                                                 final LocalDateTime now) {
        return soc().map(soc -> ReserveTopUpRules.see(row.level(), conditions, last, soc, socProperties.tolerance(),
            properties, now));
    }

    private ReserveTopUpRules.Conditions conditions(final EnergyReserveEntity row, final boolean floorTold,
                                                    final LocalDateTime now) {
        return new ReserveTopUpRules.Conditions(ReserveRules.inForce(row.enabled(), row.until(), now),
            WRITTEN.contains(row.writeOutcome()), GridStateReply.PRESENT.equals(gridOutageService.grid().state()),
            frequencyState.off(), floorTold);
    }

    //the state of charge while fresh - a battery not known is no top-up
    private Mono<Optional<Double>> soc() {
        return batteryService.battery()
            .filter(battery -> !battery.stale())
            .mapNotNull(BatteryReply::soc)
            .map(Optional::of)
            .defaultIfEmpty(Optional.empty());
    }

    private Mono<Void> act(final ReserveTopUpRules.Seen seen, final LocalDateTime now) {
        final ReserveTopUpRules.Outcome outcome = ReserveTopUpRules.decide(seen, since.get(), properties, now);
        since.set(outcome.since());
        return Mono.just(outcome)
            .filter(due -> due.due() && !refused(now))
            .flatMap(due -> start(seen, now));
    }

    //a start refused less than retryAfter ago waits
    private boolean refused(final LocalDateTime now) {
        return Optional.ofNullable(refusedUntil.get()).filter(now::isBefore).isPresent();
    }

    private Mono<Void> start(final ReserveTopUpRules.Seen seen, final LocalDateTime now) {
        log.info("The battery at {} % below its reserve of {} % since {} - topped up from the grid", seen.soc(),
            seen.level(), since.get());
        return chargeService.startTopUp(seen.level())
            .doOnNext(run -> {
                since.set(null);
                log.info("The top-up {} of the battery to its reserve of {} % requested", run.id(), seen.level());
            })
            .then()
            .onErrorResume(EnergyException.class, refused -> notStarted(seen, refused, now));
    }

    private Mono<Void> notStarted(final ReserveTopUpRules.Seen seen, final EnergyException refused,
                                  final LocalDateTime now) {
        if (FOR_A_MOMENT.contains(refused.getError())) {
            log.info("The top-up of the battery to its reserve waits for the next pass: {}", refused.getMessage());
            return Mono.empty();
        }
        final LocalDateTime retryAt = now.plus(properties.retryAfter());
        refusedUntil.set(retryAt);
        log.warn("The top-up of the battery to its reserve of {} % was not started, tried again at {}: {}",
            seen.level(), retryAt, refused.getMessage());
        return chargeService.tell(ChargeMessages.topUpNotStarted(seen.level(), seen.soc(), refused.getMessage(),
            retryAt));
    }
}
