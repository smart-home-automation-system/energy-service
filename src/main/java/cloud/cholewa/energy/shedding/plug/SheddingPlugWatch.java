package cloud.cholewa.energy.shedding.plug;

import cloud.cholewa.commons.scheduling.ScheduledPass;
import cloud.cholewa.energy.database.SheddingPlugCommandEntity;
import cloud.cholewa.energy.database.SheddingPlugCommandRepository;
import cloud.cholewa.energy.database.SheddingPlugEntity;
import cloud.cholewa.energy.database.SheddingPlugRepository;
import cloud.cholewa.energy.shedding.LoadSheddingWatch;
import cloud.cholewa.energy.shedding.Shedding;
import cloud.cholewa.energy.solax.FailureLog;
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
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

//Cuts and gives back the plugs of the load shedding (HAS-524): every 30 s, after the watch of the load shedding, the
//plugs of the manifest at once, each its own calls and its own failure; PlugRules decides. Nothing before the load
//shedding is known (LoadSheddingWatch.current) and the states of the plugs were read from shedding_plug - a restart during
//an outage still gives back what it cut. Memory first, as the watch of the grid: a state is held at once and its row
//stored after, a row or a command the database does not take tried again with every pass (in an outage the internet may
//be down with the grid). An off is held as cutting before it is sent, so a pass cut off by its bound in the middle of it
//never takes the plug for off before. The pass is bounded below its delay: a Gen1 read and a command fit in it
@Slf4j
@Component
@RequiredArgsConstructor
public class SheddingPlugWatch {

    static final Duration LIMIT = Duration.ofSeconds(28);
    static final int MAX_UNSAVED_COMMANDS = 500;

    private final PlugsProperties properties;
    private final PlugDriver driver;
    private final LoadSheddingWatch loadSheddingWatch;
    private final SheddingPlugRepository repository;
    private final SheddingPlugCommandRepository commandRepository;
    private final Clock clock;
    private final AtomicBoolean loaded = new AtomicBoolean();
    private final Map<String, PlugHeld> held = new ConcurrentHashMap<>();
    private final Map<String, SheddingPlugEntity> unsaved = new ConcurrentHashMap<>();
    private final ConcurrentLinkedDeque<SheddingPlugCommandEntity> unsavedCommands = new ConcurrentLinkedDeque<>();
    private final Map<String, FailureLog> failures = new ConcurrentHashMap<>();
    private final AtomicReference<LocalDateTime> decidedSince = new AtomicReference<>();
    private final Map<String, LocalDateTime> restored = new ConcurrentHashMap<>();

    public record PlugView(SheddingPlug plug, PlugHeld held) {
    }

    //every plug of the manifest in its order with what is held of it - empty until the states were read after a start
    public Optional<List<PlugView>> plugs() {
        if (!loaded.get()) {
            return Optional.empty();
        }
        return Optional.of(properties.plugs().stream()
            .map(plug -> new PlugView(plug, heldOf(plug)))
            .toList());
    }

    //the start of the episode the last whole pass decided every plug in while the load shedding was on (HAS-525: the
    //start is told once the plugs were decided) - empty before such a pass
    public Optional<LocalDateTime> decidedSince() {
        return Optional.ofNullable(decidedSince.get());
    }

    //the plugs switched on again by the end of an episode since then (HAS-525), in the order of the manifest - in memory,
    //so a restart forgets them
    public List<String> restoredSince(final LocalDateTime since) {
        return properties.plugs().stream()
            .map(SheddingPlug::name)
            .filter(name -> Optional.ofNullable(restored.get(name)).filter(at -> !at.isBefore(since)).isPresent())
            .toList();
    }

    @Scheduled(initialDelayString = "PT30S", fixedDelayString = "PT30S")
    Mono<Void> watch() {
        return ScheduledPass.bounded("Load shedding plugs", LIMIT, () -> Mono.justOrEmpty(loadSheddingWatch.current())
            .filterWhen(shedding -> load())
            .flatMap(this::handleAll)
            .then(Mono.defer(this::store)));
    }

    //every plug of the manifest at once; the pass decided the episode once all of them are through
    private Mono<Void> handleAll(final Shedding shedding) {
        return Flux.fromIterable(properties.plugs())
            .flatMap(plug -> handle(plug, shedding.active()))
            .then(Mono.fromRunnable(() -> decided(shedding)));
    }

    //the stored states, once after a start; a plug without a row is none, a row of a plug no longer in the manifest left
    private Mono<Boolean> load() {
        if (loaded.get()) {
            return Mono.just(true);
        }
        return repository.findAll()
            .collectList()
            .map(rows -> {
                rows.forEach(this::restore);
                loaded.set(true);
                return true;
            })
            .onErrorResume(failure -> Mono.fromSupplier(() -> {
                log.warn("The plugs of the load shedding could not be read, tried again with the next pass: {}",
                    failure.toString());
                return false;
            }));
    }

    private void decided(final Shedding shedding) {
        if (shedding.active()) {
            decidedSince.set(shedding.since());
        }
    }

    private void restore(final SheddingPlugEntity row) {
        final Optional<PlugState> state = PlugState.of(row.state());
        final boolean known = properties.plugs().stream().anyMatch(plug -> plug.name().equals(row.name()));
        if (state.isEmpty() || !known) {
            log.warn("The stored plug {} ({}) is not a plug of the load shedding, left", row.name(), row.state());
            return;
        }
        if (state.get() != PlugState.NONE) {
            log.info("The plug {} of the load shedding is still {}", row.name(), row.state());
        }
        held.put(row.name(), PlugHeld.stored(state.get(), row.changedAt()));
    }

    private Mono<Void> handle(final SheddingPlug plug, final boolean active) {
        return Mono.defer(() -> {
            final PlugHeld before = heldOf(plug);
            if (!PlugRules.needsRead(before, active)) {
                hold(plug, PlugRules.unread(before, active, now()));
                return Mono.empty();
            }
            return driver.read(plug)
                .doOnNext(reading -> failureLog(plug).succeeded(what(plug)))
                .onErrorResume(failure -> Mono.fromRunnable(() -> {
                    failureLog(plug).failed(what(plug), failure);
                    hold(plug, heldOf(plug).unreachable());
                }))
                .flatMap(reading -> decide(plug, reading, active));
        });
    }

    private Mono<Void> decide(final SheddingPlug plug, final PlugReading reading, final boolean active) {
        final LocalDateTime now = now();
        final PlugRules.Decision decision = PlugRules.decide(plug, heldOf(plug).read(reading, now), reading, active, now,
            properties.commandAgainAfter());
        final PlugRules.Command command = decision.command();
        hold(plug, PlugRules.beforeCommand(decision, now));
        if (command == null) {
            return Mono.empty();
        }
        if (decision.afterPowerOn()) {
            log.info("The plug {} of the load shedding came back on by its own power-on (source {}, uptime {}), "
                + "switched off again", plug.name(), reading.source(), reading.uptime());
        }
        return driver.set(plug, command == PlugRules.Command.ON)
            .then(Mono.fromRunnable(() -> sent(plug, command, null)))
            .onErrorResume(failure -> Mono.fromRunnable(() -> sent(plug, command, failure)))
            .then();
    }

    private void sent(final SheddingPlug plug, final PlugRules.Command command, final Throwable failure) {
        final LocalDateTime now = now();
        final String wire = command == PlugRules.Command.OFF ? SheddingPlugCommandEntity.OFF : SheddingPlugCommandEntity.ON;
        hold(plug, PlugRules.afterCommand(heldOf(plug), command, failure == null, now));
        if (failure == null) {
            log.info("The plug {} took {} of the load shedding", plug.name(), wire);
            command(SheddingPlugCommandEntity.confirmed(now, plug.name(), wire));
        } else {
            log.warn("The plug {} did not confirm {} of the load shedding: {}", plug.name(), wire, failure.toString());
            command(SheddingPlugCommandEntity.notConfirmed(now, plug.name(), wire, failure.toString()));
        }
    }

    //held at once; a new state, or the same state counted anew (HAS-568: off before switched off again), is a row to
    //store - the newest row of a plug replaces one not stored yet
    private void hold(final SheddingPlug plug, final PlugHeld next) {
        final PlugHeld before = held.put(plug.name(), next);
        if (before != null && before.state().ours() && next.state() == PlugState.NONE) {
            restored.put(plug.name(), next.since());
        }
        if (before == null ? next.state() != PlugState.NONE : changed(before, next)) {
            log.info("The plug {} of the load shedding: {}", plug.name(), next.state().wire());
            unsaved.put(plug.name(), new SheddingPlugEntity(plug.name(), next.state().wire(), next.since()));
        }
    }

    private void command(final SheddingPlugCommandEntity row) {
        unsavedCommands.addLast(row);
        while (unsavedCommands.size() > MAX_UNSAVED_COMMANDS) {
            final SheddingPlugCommandEntity dropped = unsavedCommands.pollFirst();
            log.warn("A command of the load shedding was not stored and is dropped: {} {} at {}", dropped.plug(),
                dropped.command(), dropped.sentAt());
        }
    }

    //the states first, then the commands in their order; the first the database does not take ends the store - the rest
    //is tried again with the next pass
    private Mono<Void> store() {
        return Flux.fromIterable(List.copyOf(unsaved.values()))
            .concatMap(row -> repository.save(row).then(Mono.fromRunnable(() -> unsaved.remove(row.name(), row))))
            .thenMany(Flux.defer(() -> Flux.fromIterable(List.copyOf(unsavedCommands))))
            .concatMap(row -> commandRepository.save(row).then(Mono.fromRunnable(() -> unsavedCommands.remove(row))))
            .then()
            .onErrorResume(failure -> Mono.fromRunnable(() -> log.warn(
                "The plugs of the load shedding could not be stored, tried again with the next pass: {}",
                failure.toString())));
    }

    private static boolean changed(final PlugHeld before, final PlugHeld next) {
        return before.state() != next.state() || !Objects.equals(before.since(), next.since());
    }

    private PlugHeld heldOf(final SheddingPlug plug) {
        return held.getOrDefault(plug.name(), PlugHeld.NONE);
    }

    private FailureLog failureLog(final SheddingPlug plug) {
        return failures.computeIfAbsent(plug.name(), name -> new FailureLog(log, clock));
    }

    private static String what(final SheddingPlug plug) {
        return "plug " + plug.name() + " of the load shedding";
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

}
