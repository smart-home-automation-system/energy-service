package cloud.cholewa.energy.shedding.plug;

import cloud.cholewa.commons.notification.NotificationPublisher;
import cloud.cholewa.commons.scheduling.ScheduledPass;
import cloud.cholewa.energy.api.model.GridStateReply;
import cloud.cholewa.energy.database.LoadSheddingEntity;
import cloud.cholewa.energy.database.LoadSheddingMessageEntity;
import cloud.cholewa.energy.database.LoadSheddingMessageRepository;
import cloud.cholewa.energy.database.LoadSheddingRepository;
import cloud.cholewa.energy.outage.GridOutageService;
import cloud.cholewa.energy.registry.Inverter;
import cloud.cholewa.energy.registry.InverterRegistry;
import cloud.cholewa.energy.shedding.LoadSheddingWatch;
import cloud.cholewa.energy.shedding.Shedding;
import cloud.cholewa.home.model.HouseholdNotification;
import cloud.cholewa.home.model.InverterBrand;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

//Tells the household of the load shedding (HAS-525) - the household category of the notification exchange, worded in
//Polish by notification-service >= 0.16.0 (the start and the loads at work texted to the members at home, the end pushed
//only). Every 15 s, after the watches of the load shedding and its plugs: MessageRules on the episode, the plugs and what
//was told of it. The subject is the SOLAX of the registry - the inverter that judges the grid; before the registry was
//read nothing is told and the messages wait. Each message is cut off after NOTICE_TIMEOUT (two fit in the bound) and
//never fails the pass; only what the broker confirmed is told - held in memory at once, its row of load_shedding_message
//stored after, a row the database does not take tried again with every pass. Nothing before the messages of the latest
//episode were read after a start: a restart repeats none, and an end told before the restart is told after it - unless
//the episode ended more than LATE_AFTER ago (the house was down, the household knows)
@Slf4j
@Component
@RequiredArgsConstructor
public class SheddingMessageWatch {

    static final Duration LIMIT = Duration.ofSeconds(14);
    static final Duration NOTICE_TIMEOUT = Duration.ofSeconds(6);
    static final Duration LATE_AFTER = Duration.ofHours(1);

    private final LoadSheddingWatch loadSheddingWatch;
    private final SheddingPlugWatch plugWatch;
    private final InverterRegistry inverterRegistry;
    private final LoadSheddingMessageRepository repository;
    private final LoadSheddingRepository episodes;
    private final GridOutageService gridOutageService;
    private final NotificationPublisher notificationPublisher;
    private final JsonMapper jsonMapper;
    private final Clock clock;
    private final AtomicBoolean loaded = new AtomicBoolean();
    private final AtomicReference<ToldEpisode> episode = new AtomicReference<>();
    private final ConcurrentLinkedDeque<LoadSheddingMessageEntity> unsaved = new ConcurrentLinkedDeque<>();
    private final AtomicBoolean registryWarned = new AtomicBoolean();

    ToldEpisode told() {
        return episode.get();
    }

    @Scheduled(initialDelayString = "PT40S", fixedDelayString = "PT15S")
    Mono<Void> watch() {
        return ScheduledPass.bounded("Load shedding messages", LIMIT, () -> Mono.justOrEmpty(loadSheddingWatch.current())
            .filterWhen(this::load)
            .flatMap(this::step)
            .then(Mono.defer(this::store)));
    }

    //the messages of the latest episode, once after a start - continued while that episode lasts, its end told if the
    //start was and the end was not
    private Mono<Boolean> load(final Shedding shedding) {
        return Mono.just(loaded.get())
            .filter(Boolean::booleanValue)
            .switchIfEmpty(Mono.defer(() -> repository.findOfLatestEpisode()
                .collectList()
                .filter(rows -> !rows.isEmpty())
                .map(ToldEpisode::of)
                .flatMap(told -> resume(told, shedding))
                .doOnNext(episode::set)
                .then(Mono.fromCallable(() -> {
                    loaded.set(true);
                    return true;
                }))
                .onErrorResume(failure -> Mono.fromCallable(() -> {
                    log.warn("The messages of the load shedding could not be read, tried again with the next pass: {}",
                        failure.toString());
                    return false;
                }))));
    }

    private Mono<ToldEpisode> resume(final ToldEpisode told, final Shedding shedding) {
        return Mono.just(told)
            .filter(known -> shedding.active() && known.since().equals(shedding.since()))
            .doOnNext(known -> log.info("The load shedding since {} goes on, told: started {}, running {}",
                known.since(), known.started(), known.running()))
            .switchIfEmpty(Mono.just(told)
                .filter(known -> !shedding.active() && known.started() && !known.over())
                .flatMap(this::ended));
    }

    //the end of an episode told before the restart, from its row - not stored yet: seen now, the grid as it is now
    private Mono<ToldEpisode> ended(final ToldEpisode told) {
        final LocalDateTime now = now();
        return episodes.findFirstByStartedAt(told.since())
            .filter(row -> row.endedAt() != null)
            .map(row -> told.ended(row.endedAt(), LoadSheddingEntity.BY_GRID.equals(row.endedBy())))
            .switchIfEmpty(Mono.fromSupplier(() -> told.ended(now, gridBack())))
            .filter(ended -> now.isBefore(ended.endedAt().plus(LATE_AFTER)))
            .switchIfEmpty(Mono.fromRunnable(() -> log.info(
                "The end of the load shedding since {} is not told: it ended more than {} ago", told.since(),
                LATE_AFTER)));
    }

    private Mono<Void> step(final Shedding shedding) {
        final LocalDateTime now = now();
        final boolean gridBack = gridBack();
        final ToldEpisode current = episode.updateAndGet(held -> follow(held, shedding, gridBack, now));
        final List<SheddingMessage> due = plugWatch.plugs()
            .map(plugs -> MessageRules.due(current, shedding.active(), plugWatch.decidedSince().orElse(null), plugs,
                current == null ? List.of() : plugWatch.restoredSince(current.since()), now))
            .orElse(List.of());
        return Mono.just(due)
            .filter(messages -> !messages.isEmpty())
            .flatMap(messages -> Mono.justOrEmpty(solax())
                .flatMapMany(inverter -> Flux.fromIterable(messages)
                    .concatMap(message -> publish(inverter, current.since(), message))
                    .takeUntil(told -> !told))
                .then());
    }

    //the episode the load shedding is in: a new one forgets what was told of the last; an end is seen once, with the grid
    //as it is then - not back when the switch ended the episode in an outage
    private static ToldEpisode follow(final ToldEpisode held, final Shedding shedding, final boolean gridBack,
                                      final LocalDateTime now) {
        if (shedding.active()) {
            if (held != null && held.since().equals(shedding.since())) {
                return held;
            }
            if (held != null && held.started() && !held.over()) {
                log.info("The end of the load shedding since {} is not told: another one began", held.since());
            }
            return ToldEpisode.of(shedding.since());
        }
        return held != null && held.endedAt() == null ? held.ended(now, gridBack) : held;
    }

    private boolean gridBack() {
        return GridStateReply.PRESENT.equals(gridOutageService.grid().state());
    }

    private Optional<Inverter> solax() {
        final Optional<Inverter> solax = inverterRegistry.of(InverterBrand.SOLAX);
        if (solax.isEmpty() && !registryWarned.getAndSet(true)) {
            log.warn("The household is not told of the load shedding yet: the registry knows no SOLAX");
        }
        solax.ifPresent(known -> registryWarned.set(false));
        return solax;
    }

    //true once the broker confirmed it - held as told at once and its row queued; false when it could not be told (a
    //WARN), never an error
    private Mono<Boolean> publish(final Inverter solax, final LocalDateTime since, final SheddingMessage message) {
        return Mono.fromCallable(() -> jsonMapper.writeValueAsString(HouseholdNotification.builder()
                .event(message.event())
                .subject(solax.name())
                .deviceId(solax.id())
                .occurredAt(message.occurredAt())
                .reminder(0)
                .devices(message.devices())
                .build()))
            .flatMap(notificationPublisher::publishHousehold)
            .timeout(NOTICE_TIMEOUT)
            .then(Mono.fromCallable(() -> {
                told(since, message);
                log.info("The household told: load shedding {} {}", message.wire(), message.devices());
                return true;
            }))
            .onErrorResume(failure -> Mono.fromCallable(() -> {
                log.warn("The household could not be told: load shedding {} {} - {}", message.wire(),
                    message.devices(), failure.toString());
                return false;
            }));
    }

    private void told(final LocalDateTime since, final SheddingMessage message) {
        episode.updateAndGet(held -> held != null && held.since().equals(since) ? held.told(message) : held);
        unsaved.addLast(LoadSheddingMessageEntity.told(since, message.wire(), message.devices(), now()));
    }

    //in their order; the first the database does not take ends the store - the rest is tried again with the next pass
    private Mono<Void> store() {
        return Flux.fromIterable(List.copyOf(unsaved))
            .concatMap(row -> repository.save(row).then(Mono.fromRunnable(() -> unsaved.remove(row))))
            .then()
            .onErrorResume(failure -> Mono.fromRunnable(() -> log.warn(
                "The messages of the load shedding could not be stored, tried again with the next pass: {}",
                failure.toString())));
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
