package cloud.cholewa.energy.outage;

import cloud.cholewa.commons.notification.NotificationPublisher;
import cloud.cholewa.commons.scheduling.ScheduledPass;
import cloud.cholewa.energy.database.GridOutageEntity;
import cloud.cholewa.energy.database.GridOutageRepository;
import cloud.cholewa.energy.solax.SolaxProperties;
import cloud.cholewa.energy.solax.SolaxTracker;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

//Watches the grid through the SOLAX (HAS-334): every 15 s the rules of OutageRules on the state of the SOLAX, the
//decision held in memory at once, the notifications sent, then the row of grid_outage stored. The alert does not wait
//for the database (a managed one, outside the house): a row it does not take is tried again with every pass.
//After a start nothing is decided before the open outage is read from the database (a failed read is tried again
//with the next pass): a restart during an outage keeps its row, and the reads of the SOLAX close it when the grid
//is back - a restart while the database cannot be read decides nothing until it can. With no outage open, the latest
//live one is read too: a return not told before the restart is told (HAS-569).
//A notification neither fails nor stalls the pass: each is cut off after 5 s and its failure logged with its text.
//What it tells is marked only once the publisher confirmed it (HAS-569) - one not confirmed is decided again with the
//next pass, so the broker down costs at most two attempts a pass, never a burst once it is back. The pass is bounded
//below its delay
@Slf4j
@Component
@RequiredArgsConstructor
public class GridOutageWatch {

    static final Duration LIMIT = Duration.ofSeconds(14);
    //two notices of one pass (a low battery and the reminder) fit in 10 s, so a broker that takes the connection and
    //never confirms still leaves 4 s of the bound to the store - those two are due again with every pass (HAS-569)
    static final Duration NOTICE_TIMEOUT = Duration.ofSeconds(5);

    private final SolaxTracker solaxTracker;
    private final GridOutageRepository gridOutageRepository;
    private final NotificationPublisher notificationPublisher;
    private final OutageProperties outageProperties;
    private final SolaxProperties solaxProperties;
    private final Clock clock;
    private final AtomicReference<GridWatch> watch = new AtomicReference<>(GridWatch.NOT_LOADED);

    public GridWatch current() {
        return watch.get();
    }

    @Scheduled(initialDelayString = "PT20S", fixedDelayString = "PT15S")
    Mono<Void> watch() {
        return ScheduledPass.bounded("Grid outage watch", LIMIT, () -> load().then(Mono.defer(this::step)));
    }

    private Mono<Void> load() {
        return Mono.fromSupplier(watch::get)
            .filter(held -> !held.loaded())
            .flatMap(held -> loaded())
            .then();
    }

    private Mono<Void> loaded() {
        return gridOutageRepository.findFirstByEndedAtIsNull()
            .doOnNext(open -> log.info("The outage of the grid since {} is still open", open.startedAt()))
            .map(GridWatch::loaded)
            .switchIfEmpty(Mono.defer(this::latestEnd))
            .doOnNext(watch::set)
            .then()
            .onErrorResume(failure -> Mono.fromRunnable(() -> log.warn(
                "The open outage of the grid could not be read, tried again with the next pass: {}",
                failure.toString())));
    }

    //no outage open: the latest live one, held while its return was not told
    private Mono<GridWatch> latestEnd() {
        return gridOutageRepository.findFirstByInferredIsFalseOrderByStartedAtDesc()
            .filter(latest -> latest.endedAt() != null && !latest.endTold())
            .doOnNext(end -> log.info("The return of the grid at {} was not told yet", end.endedAt()))
            .map(end -> GridWatch.loaded(null).withUntoldEnd(end))
            .defaultIfEmpty(GridWatch.loaded(null));
    }

    private Mono<Void> step() {
        return Mono.fromSupplier(watch::get)
            .filter(GridWatch::loaded)
            .flatMap(this::decided);
    }

    //decided in memory and held at once, the notifications sent and what they told marked, then the row stored - the
    //newest row of this pass, or the one an earlier pass could not store
    private Mono<Void> decided(final GridWatch held) {
        final LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        final OutageRules.Decision decision = OutageRules.decide(held, solaxTracker.current(), now, outageProperties,
            solaxProperties.batteryCapacity());
        watch.set(decision.next().withUnsaved(Optional.ofNullable(decision.row()).orElse(held.unsaved())));
        return Flux.fromIterable(decision.notices())
            .concatMap(notice -> send(notice, now))
            .then(Mono.defer(this::store));
    }

    private Mono<Void> store() {
        return Mono.justOrEmpty(watch.get().unsaved())
            .flatMap(this::save);
    }

    //a row the database does not take stays unsaved and is tried again with the next pass; the newest row of an
    //outage replaces an older one not stored yet - it holds everything the older did
    private Mono<Void> save(final GridOutageEntity unsaved) {
        return gridOutageRepository.save(unsaved)
            .doOnNext(saved -> watch.updateAndGet(held -> held.stored(unsaved, saved)))
            .then()
            .onErrorResume(failure -> Mono.fromRunnable(() -> log.warn(
                "The outage of the grid since {} could not be stored, tried again with the next pass: {}",
                unsaved.startedAt(), failure.toString())));
    }

    //published, then what the notice tells marked - one that failed marks nothing and is due again
    private Mono<Void> send(final OutageRules.Notice notice, final LocalDateTime now) {
        final Mono<Void> publish = switch (notice.kind()) {
            case ALERT_SMS -> notificationPublisher.publishAlertSms(notice.text());
            case REMINDER -> notificationPublisher.publishReminder(notice.text());
            case INFO_SMS -> notificationPublisher.publishInfoSms(notice.text());
        };
        return publish
            .timeout(NOTICE_TIMEOUT)
            .then(Mono.fromRunnable(() -> told(notice, now)))
            .then()
            .onErrorResume(failure -> Mono.fromRunnable(() -> log.error(
                "The notification of the outage of the grid was not published, tried again with the next pass - {}: {}",
                failure.toString(), notice.text())));
    }

    private void told(final OutageRules.Notice notice, final LocalDateTime now) {
        log.info("The notification of the outage of the grid was published: {}", notice.text());
        watch.updateAndGet(held -> OutageRules.told(held, notice, now));
    }
}
