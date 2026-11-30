package cloud.cholewa.energy.shedding.oven;

import cloud.cholewa.commons.notification.NotificationPublisher;
import cloud.cholewa.commons.scheduling.ScheduledPass;
import cloud.cholewa.energy.database.ElectroluxTokenEntity;
import cloud.cholewa.energy.database.ElectroluxTokenRepository;
import cloud.cholewa.energy.shedding.oven.ElectroluxClient.TokenPair;
import cloud.cholewa.energy.shedding.oven.ElectroluxException.Kind;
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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

//The tokens of the Electrolux cloud (HAS-563). Every refresh gives a new access / refresh pair and the refresh token used
//is dead from then on, so the new pair is held in memory at once and stored in electrolux_token before it is used - a
//pair the database did not take is stored first with the next need, never refreshed over (its refresh token is the only
//live one). The pair is read from the table once after a start; while the table is empty the refresh token of the secret
//is exchanged. The access token is refreshed 5 min before it lapses, and the pair once a day so that the refresh token
//does not lapse between outages. One refresh at a time - two at once would spend the same refresh token twice.
//A refusal of the refresh token held reads the table again first (another instance on the same database may have rotated
//it), then tries the one of the secret once a pod, when it is another one (the owner put a new one there after the alert
//and restarted the pod). A refusal that stays is an alert at most once an episode - an
//episode ends with the next refresh that succeeds; a refresh that got no answer (the internet may be down with the grid)
//is not an alert, only a failed read. No token is ever logged
@Slf4j
@Component
@RequiredArgsConstructor
public class ElectroluxTokens {

    static final Duration REFRESH_BEFORE = Duration.ofMinutes(5);
    static final Duration REFRESH_EVERY = Duration.ofDays(1);
    static final Duration KEEP_LIMIT = Duration.ofSeconds(50);
    static final Duration NOTICE_TIMEOUT = Duration.ofSeconds(30);
    static final String REFUSED_ALERT = "The Electrolux cloud refused the refresh token of energy-service - the oven "
        + "cannot be read during the load shedding until a new token is taken on developer.electrolux.one, its refresh "
        + "token put into the secret energy (electrolux-refresh-token) and energy-service restarted";

    private final ElectroluxClient client;
    private final ElectroluxTokenRepository repository;
    private final OvenProperties properties;
    private final NotificationPublisher notificationPublisher;
    private final Clock clock;
    private final AtomicReference<Held> held = new AtomicReference<>(Held.NOT_LOADED);
    private final AtomicReference<Mono<String>> refreshing = new AtomicReference<>();
    private final AtomicBoolean secretTried = new AtomicBoolean();
    private final AtomicBoolean alerted = new AtomicBoolean();

    //what is held: loaded - the table was read after a start; pair - null while there is none; stored - the pair is in
    //the database
    record Held(boolean loaded, ElectroluxTokenEntity pair, boolean stored) {

        static final Held NOT_LOADED = new Held(false, null, false);

        boolean usable(final LocalDateTime now) {
            return pair != null && stored && pair.expiresAt().minus(REFRESH_BEFORE).isAfter(now);
        }

        boolean due(final LocalDateTime now) {
            return pair == null || !stored || !pair.refreshedAt().plus(REFRESH_EVERY).isAfter(now);
        }
    }

    //an access token valid for 5 more minutes at least - refreshed first when the one held is not
    public Mono<String> accessToken() {
        return held()
            .filter(current -> current.usable(now()))
            .map(current -> current.pair().accessToken())
            .switchIfEmpty(Mono.defer(this::refresh));
    }

    //a new access token - the cloud did not take the one held
    public Mono<String> renewed() {
        return held().then(Mono.defer(this::refresh));
    }

    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT1H")
    Mono<Void> keep() {
        return ScheduledPass.bounded("Electrolux token keeper", KEEP_LIMIT, this::keepAlive);
    }

    //the pair refreshed once a day, or stored when the database did not take it
    Mono<Void> keepAlive() {
        return held()
            .filter(current -> current.due(now()))
            .flatMap(current -> refresh())
            .then()
            .onErrorResume(failure -> Mono.fromRunnable(() -> log.warn(
                "The tokens of the Electrolux cloud could not be refreshed, tried again in an hour: {}",
                failure.getMessage())));
    }

    Held current() {
        return held.get();
    }

    private Mono<Held> held() {
        return Mono.fromSupplier(held::get)
            .filter(Held::loaded)
            .switchIfEmpty(Mono.defer(this::load));
    }

    //the pair stored, once after a start - a failed read fails this need and is tried again with the next one
    private Mono<Held> load() {
        return repository.find()
            .map(row -> new Held(true, row, true))
            .defaultIfEmpty(new Held(true, null, false))
            .map(this::loaded);
    }

    private Held loaded(final Held read) {
        return held.updateAndGet(current -> current.loaded() ? current : read);
    }

    private Mono<String> refresh() {
        return refreshing.updateAndGet(current -> Optional.ofNullable(current).orElseGet(this::shared));
    }

    private Mono<String> shared() {
        return renew().doFinally(signal -> refreshing.set(null)).cache();
    }

    //a pair not stored yet is stored first - its refresh token is the only live one; else a new pair is taken
    private Mono<String> renew() {
        return Mono.fromSupplier(held::get)
            .filter(current -> current.pair() != null && !current.stored())
            .flatMap(this::store)
            .switchIfEmpty(Mono.defer(this::exchange));
    }

    private Mono<String> exchange() {
        return Mono.fromSupplier(this::liveRefreshToken)
            .flatMap(this::pairFor)
            .onErrorResume(ElectroluxTokens::refused, this::afterRefusal);
    }

    //a new pair for this refresh token, held and stored
    private Mono<String> pairFor(final String refreshToken) {
        return client.refresh(refreshToken).flatMap(this::took);
    }

    //a refused refresh token: the pair stored by another instance first (a run outside the cluster on the same database
    //rotates the token under the pod), then the one of the secret, else an alert
    private Mono<String> afterRefusal(final Throwable failure) {
        return reloaded()
            .flatMap(this::fromReloaded)
            .switchIfEmpty(Mono.error(failure))
            .onErrorResume(this::secondChance, refused -> refreshWithSecret())
            .onErrorResume(ElectroluxTokens::refused, this::refusedAlert);
    }

    //the pair of the table when it is not the one held - held from then on; empty when it is the same, none is stored or
    //the table cannot be read
    private Mono<Held> reloaded() {
        return repository.find()
            .filter(this::newer)
            .map(row -> new Held(true, row, true))
            .doOnNext(reloaded -> {
                held.set(reloaded);
                log.info("The tokens of the Electrolux cloud were rotated by another instance - the stored pair is taken");
            })
            .onErrorResume(failure -> Mono.empty());
    }

    //its access token while it is valid - a refresh now would rotate the pair under the other instance again
    private Mono<String> fromReloaded(final Held reloaded) {
        return Mono.just(reloaded)
            .filter(current -> current.usable(now()))
            .map(current -> current.pair().accessToken())
            .switchIfEmpty(Mono.defer(() -> pairFor(reloaded.pair().refreshToken())));
    }

    private boolean newer(final ElectroluxTokenEntity row) {
        final ElectroluxTokenEntity pair = held.get().pair();
        return pair == null || !pair.refreshToken().equals(row.refreshToken());
    }

    //the refresh token stored, or the one of the secret while none is
    private String liveRefreshToken() {
        final ElectroluxTokenEntity pair = held.get().pair();
        if (pair == null) {
            secretTried.set(true);
            return properties.refreshToken();
        }
        return pair.refreshToken();
    }

    //the stored refresh token refused while the secret holds another one not tried yet
    private boolean secondChance(final Throwable failure) {
        final ElectroluxTokenEntity pair = held.get().pair();
        return refused(failure) && pair != null && !properties.refreshToken().equals(pair.refreshToken())
            && !secretTried.get();
    }

    private Mono<String> refreshWithSecret() {
        return Mono.fromRunnable(() -> {
                secretTried.set(true);
                log.warn("The stored refresh token of the Electrolux cloud was refused - the one of the secret is tried");
            })
            .then(Mono.defer(() -> pairFor(properties.refreshToken())));
    }

    private static boolean refused(final Throwable failure) {
        return failure instanceof ElectroluxException electrolux && electrolux.is(Kind.REFUSED);
    }

    private Mono<String> refusedAlert(final Throwable failure) {
        return Mono.fromSupplier(() -> alerted.compareAndSet(false, true))
            .filter(first -> first)
            .flatMap(first -> alert())
            .then(Mono.error(failure));
    }

    private Mono<Void> alert() {
        return notificationPublisher.publishAlert(REFUSED_ALERT)
            .timeout(NOTICE_TIMEOUT)
            .doOnSuccess(sent -> log.info("The alert of the refused Electrolux token published"))
            .onErrorResume(failure -> Mono.fromRunnable(() -> log.error(
                "The alert of the refused Electrolux token was not published: {}", failure.toString())));
    }

    //the new pair held at once - the refresh token used is dead - then stored before its access token is handed out
    private Mono<String> took(final TokenPair pair) {
        final LocalDateTime now = now();
        final Held taken = new Held(true, new ElectroluxTokenEntity(pair.refreshToken(), pair.accessToken(),
            now.plus(pair.expiresIn()), now), false);
        held.set(taken);
        alerted.set(false);
        log.info("A token of the Electrolux cloud taken, valid until {}", taken.pair().expiresAt());
        return store(taken);
    }

    private Mono<String> store(final Held taken) {
        return repository.save(taken.pair())
            .then(Mono.fromSupplier(() -> stored(taken)))
            .onErrorMap(failure -> new ElectroluxException(Kind.FAILED, "The new tokens of the Electrolux cloud could "
                + "not be stored, stored with the next need: " + failure.getClass().getSimpleName()));
    }

    private String stored(final Held taken) {
        held.compareAndSet(taken, new Held(true, taken.pair(), true));
        return taken.pair().accessToken();
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
