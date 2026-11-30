package cloud.cholewa.energy.shedding.oven;

import cloud.cholewa.commons.scheduling.ScheduledPass;
import cloud.cholewa.energy.shedding.LoadSheddingWatch;
import cloud.cholewa.energy.shedding.Shedding;
import cloud.cholewa.energy.shedding.oven.ElectroluxException.Kind;
import cloud.cholewa.energy.shedding.oven.OvenReading.State;
import cloud.cholewa.energy.solax.FailureLog;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

//The oven during the load shedding (HAS-563, epic HAS-520): it has no plug - too much for one - and is read from the
//Electrolux cloud, once a minute and only while the load shedding is on (LoadSheddingWatch.current().active()); the free
//tier allows 5000 calls a day. Read only, never stopped (owner, 2026-11-30): the household is told of a working oven by
//the next task of the epic. A 401 takes a new access token and reads once more; a 429 skips the pass and keeps the last
//reading; any other failure - the token included - is the oven unknown, never idle (one WARN an hour a kind,
//FailureLog). The reading belongs to its episode: it stays after the end, with the time it was taken, and is left out
//once another episode started, until the oven is read in it - never an hours-old "working" at the start of an outage.
//The pass is bounded below its delay
@Slf4j
@Component
public class OvenWatch {

    static final Duration LIMIT = Duration.ofSeconds(50);
    private static final String WHAT = "oven in the Electrolux cloud";

    private final LoadSheddingWatch loadSheddingWatch;
    private final ElectroluxTokens tokens;
    private final ElectroluxClient client;
    private final Clock clock;
    private final FailureLog failureLog;
    private final AtomicReference<Read> reading = new AtomicReference<>();

    public OvenWatch(
        final LoadSheddingWatch loadSheddingWatch,
        final ElectroluxTokens tokens,
        final ElectroluxClient client,
        final Clock clock
    ) {
        this.loadSheddingWatch = loadSheddingWatch;
        this.tokens = tokens;
        this.client = client;
        this.clock = clock;
        this.failureLog = new FailureLog(log, clock);
    }

    //a reading and the start of the episode it was taken in
    private record Read(LocalDateTime episode, OvenReading reading) {
    }

    //the last reading of the latest episode - empty while the oven was not read in it since the start
    public Optional<OvenReading> current() {
        return Optional.ofNullable(reading.get())
            .filter(read -> !ofAnotherEpisode(read))
            .map(Read::reading);
    }

    private boolean ofAnotherEpisode(final Read read) {
        return loadSheddingWatch.current()
            .filter(Shedding::active)
            .map(shedding -> !shedding.since().equals(read.episode()))
            .orElse(false);
    }

    @Scheduled(initialDelayString = "PT55S", fixedDelayString = "PT60S")
    Mono<Void> watch() {
        return ScheduledPass.bounded("Oven watch", LIMIT, this::pass);
    }

    Mono<Void> pass() {
        return Mono.defer(() -> Mono.justOrEmpty(loadSheddingWatch.current()))
            .filter(Shedding::active)
            .flatMap(this::read)
            .then();
    }

    private Mono<OvenReading> read(final Shedding active) {
        return tokens.accessToken()
            .flatMap(this::state)
            .map(answer -> new OvenReading(OvenRules.state(answer), now()))
            .doOnNext(read -> failureLog.succeeded(WHAT))
            .onErrorResume(OvenWatch::tooMany, this::skipped)
            .onErrorResume(this::failed)
            .doOnNext(next -> hold(active.since(), next));
    }

    //once more with a new access token when the cloud did not take the one held
    private Mono<JsonNode> state(final String accessToken) {
        return client.state(accessToken)
            .onErrorResume(OvenWatch::unauthorized, failure -> renewedState());
    }

    private Mono<JsonNode> renewedState() {
        return tokens.renewed().flatMap(client::state);
    }

    private Mono<OvenReading> skipped(final Throwable failure) {
        return Mono.fromRunnable(() -> log.warn("The oven was not read, the pass skipped: {}", failure.getMessage()));
    }

    private Mono<OvenReading> failed(final Throwable failure) {
        return Mono.fromSupplier(() -> {
            failureLog.failed(WHAT, failure);
            return new OvenReading(State.UNKNOWN, now());
        });
    }

    private void hold(final LocalDateTime episode, final OvenReading next) {
        final Read before = reading.getAndSet(new Read(episode, next));
        if (before == null || !before.episode().equals(episode) || before.reading().state() != next.state()) {
            log.info("The oven during the load shedding: {}", next.state().wire());
        }
    }

    private static boolean tooMany(final Throwable failure) {
        return failure instanceof ElectroluxException electrolux && electrolux.is(Kind.TOO_MANY);
    }

    private static boolean unauthorized(final Throwable failure) {
        return failure instanceof ElectroluxException electrolux && electrolux.is(Kind.UNAUTHORIZED);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
