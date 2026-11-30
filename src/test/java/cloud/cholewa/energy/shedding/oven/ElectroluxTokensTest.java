package cloud.cholewa.energy.shedding.oven;

import cloud.cholewa.commons.notification.NotificationPublisher;
import cloud.cholewa.energy.database.ElectroluxTokenEntity;
import cloud.cholewa.energy.database.ElectroluxTokenRepository;
import cloud.cholewa.energy.shedding.oven.ElectroluxClient.TokenPair;
import cloud.cholewa.energy.shedding.oven.ElectroluxException.Kind;
import cloud.cholewa.energy.solax.SolaxSamples;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.net.URI;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

//the tokens of the Electrolux cloud (HAS-563): the rotating refresh token stored before the new access token is used, the
//secret only while nothing is stored, a refresh 5 min before the access token lapses and once a day, one refresh at a
//time, a refusal alerted once an episode
class ElectroluxTokensTest {

    private static final String SECRET = "secret-refresh";
    private static final TokenPair SECOND = new TokenPair("access-2", "refresh-2", Duration.ofHours(12));
    private static final ElectroluxException REFUSED = new ElectroluxException(Kind.REFUSED, "refused: HTTP 401");

    private final SolaxSamples.MovableClock clock = new SolaxSamples.MovableClock();
    private final ElectroluxClient client = mock(ElectroluxClient.class);
    private final ElectroluxTokenRepository repository = mock(ElectroluxTokenRepository.class);
    private final NotificationPublisher publisher = mock(NotificationPublisher.class);
    private final ElectroluxTokens tokens = new ElectroluxTokens(client, repository,
        new OvenProperties(URI.create("http://localhost:1"), "key", SECRET, "oven"), publisher, clock);

    @BeforeEach
    void setUp() {
        when(repository.save(any())).thenReturn(Mono.empty());
        when(publisher.publishAlert(anyString())).thenReturn(Mono.empty());
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    private ElectroluxTokenEntity stored(final Duration validFor) {
        return new ElectroluxTokenEntity("refresh-1", "access-1", now().plus(validFor), now());
    }

    //the table empty: the refresh token of the secret exchanged, the new pair stored, then its access token handed out
    @Test
    void should_exchange_the_secret_while_nothing_is_stored_and_store_the_pair_first() {
        when(repository.find()).thenReturn(Mono.empty());
        when(client.refresh(SECRET)).thenReturn(Mono.just(SECOND));

        tokens.accessToken().as(StepVerifier::create).expectNext("access-2").verifyComplete();

        final InOrder order = inOrder(client, repository);
        order.verify(client).refresh(SECRET);
        order.verify(repository).save(new ElectroluxTokenEntity("refresh-2", "access-2", now().plusHours(12), now()));
    }

    @Test
    void should_hand_out_the_stored_access_token_while_it_is_valid() {
        when(repository.find()).thenReturn(Mono.just(stored(Duration.ofHours(1))));

        tokens.accessToken().as(StepVerifier::create).expectNext("access-1").verifyComplete();
        tokens.accessToken().as(StepVerifier::create).expectNext("access-1").verifyComplete();

        verify(client, never()).refresh(anyString());
        verify(repository, times(1)).find();
    }

    //5 min before it lapses the access token is refreshed with the stored refresh token - the secret is not used
    @Test
    void should_refresh_the_access_token_five_minutes_before_it_lapses() {
        when(repository.find()).thenReturn(Mono.just(stored(Duration.ofMinutes(5))));
        when(client.refresh("refresh-1")).thenReturn(Mono.just(SECOND));

        tokens.accessToken().as(StepVerifier::create).expectNext("access-2").verifyComplete();

        verify(client, never()).refresh(SECRET);
    }

    //the refresh token used is dead: a pair the database did not take is not handed out, it is stored with the next need -
    //never refreshed over
    @Test
    void should_store_a_pair_the_database_did_not_take_before_it_is_used() {
        when(repository.find()).thenReturn(Mono.empty());
        when(client.refresh(SECRET)).thenReturn(Mono.just(SECOND));
        when(repository.save(any())).thenReturn(Mono.error(new IllegalStateException("database down")), Mono.empty());

        tokens.accessToken().as(StepVerifier::create)
            .expectErrorSatisfies(failure -> assertThat(failure).hasMessageContaining("could not be stored"))
            .verify();
        assertThat(tokens.current().stored()).isFalse();

        tokens.accessToken().as(StepVerifier::create).expectNext("access-2").verifyComplete();

        verify(client, times(1)).refresh(anyString());
        verify(repository, times(2)).save(any());
        assertThat(tokens.current().stored()).isTrue();
    }

    //two needs at once spend the refresh token once
    @Test
    void should_refresh_once_for_needs_at_the_same_time() {
        when(repository.find()).thenReturn(Mono.empty());
        when(client.refresh(SECRET)).thenReturn(Mono.just(SECOND).delayElement(Duration.ofMillis(100)));

        Mono.zip(tokens.accessToken(), tokens.accessToken()).as(StepVerifier::create)
            .assertNext(both -> assertThat(both.getT1()).isEqualTo("access-2").isEqualTo(both.getT2()))
            .verifyComplete();

        verify(client, times(1)).refresh(anyString());
    }

    //the caller cut off (the bound of its pass) while the cloud answers: the rotated pair is still taken and stored - the
    //refresh token used is dead either way
    @Test
    void should_take_the_new_pair_even_when_the_caller_is_cut_off() {
        when(repository.find()).thenReturn(Mono.empty());
        when(client.refresh(SECRET)).thenReturn(Mono.just(SECOND).delayElement(Duration.ofMillis(300)));

        tokens.accessToken().timeout(Duration.ofMillis(50)).as(StepVerifier::create)
            .expectError(TimeoutException.class)
            .verify();

        tokens.accessToken().as(StepVerifier::create).expectNext("access-2").verifyComplete();

        verify(client, times(1)).refresh(anyString());
        assertThat(tokens.current().stored()).isTrue();
    }

    //after a 401 of a read: a new access token, even with the one held still valid by its time
    @Test
    void should_renew_the_access_token_on_demand() {
        when(repository.find()).thenReturn(Mono.just(stored(Duration.ofHours(1))));
        when(client.refresh("refresh-1")).thenReturn(Mono.just(SECOND));

        tokens.renewed().as(StepVerifier::create).expectNext("access-2").verifyComplete();
    }

    //the owner took a new token after the alert, put it into the secret and restarted the pod
    @Test
    void should_try_the_secret_once_after_the_stored_refresh_token_was_refused() {
        when(repository.find()).thenReturn(Mono.just(stored(Duration.ZERO)));
        when(client.refresh("refresh-1")).thenReturn(Mono.error(REFUSED));
        when(client.refresh(SECRET)).thenReturn(Mono.just(SECOND));

        tokens.accessToken().as(StepVerifier::create).expectNext("access-2").verifyComplete();

        verify(publisher, never()).publishAlert(anyString());
    }

    //another instance on the same database rotated the token under this one: the stored pair is taken - no secret, no alert
    @Test
    void should_take_the_pair_another_instance_stored_after_a_refusal() {
        final ElectroluxTokenEntity rotated = new ElectroluxTokenEntity("refresh-9", "access-9", now(), now());
        when(repository.find()).thenReturn(Mono.just(stored(Duration.ZERO)), Mono.just(rotated));
        when(client.refresh("refresh-1")).thenReturn(Mono.error(REFUSED));
        when(client.refresh("refresh-9")).thenReturn(Mono.just(SECOND));

        tokens.accessToken().as(StepVerifier::create).expectNext("access-2").verifyComplete();

        verify(client, never()).refresh(SECRET);
        verify(publisher, never()).publishAlert(anyString());
        assertThat(tokens.current().pair().refreshToken()).isEqualTo("refresh-2");
    }

    //the pair the other instance stored is still valid: its access token is used, no refresh rotates it again
    @Test
    void should_use_the_valid_access_token_another_instance_stored() {
        final ElectroluxTokenEntity rotated = new ElectroluxTokenEntity("refresh-9", "access-9", now().plusHours(1), now());
        when(repository.find()).thenReturn(Mono.just(stored(Duration.ZERO)), Mono.just(rotated));
        when(client.refresh("refresh-1")).thenReturn(Mono.error(REFUSED));

        tokens.accessToken().as(StepVerifier::create).expectNext("access-9").verifyComplete();

        verify(client, never()).refresh("refresh-9");
        verify(client, never()).refresh(SECRET);
        assertThat(tokens.current()).isEqualTo(new ElectroluxTokens.Held(true, rotated, true));
    }

    //a refusal that stays: an alert once an episode - the next refusal is not told again, a refresh that succeeds ends the
    //episode
    @Test
    void should_alert_a_refusal_once_an_episode() {
        when(repository.find()).thenReturn(Mono.empty());
        when(client.refresh(SECRET)).thenReturn(Mono.error(REFUSED), Mono.error(REFUSED), Mono.just(SECOND));
        when(client.refresh("refresh-2")).thenReturn(Mono.error(REFUSED));

        tokens.accessToken().as(StepVerifier::create).expectError(ElectroluxException.class).verify();
        tokens.accessToken().as(StepVerifier::create).expectError(ElectroluxException.class).verify();
        verify(publisher, times(1)).publishAlert(ElectroluxTokens.REFUSED_ALERT);

        tokens.accessToken().as(StepVerifier::create).expectNext("access-2").verifyComplete();
        tokens.renewed().as(StepVerifier::create).expectError(ElectroluxException.class).verify();

        verify(publisher, times(2)).publishAlert(ElectroluxTokens.REFUSED_ALERT);
    }

    //no answer - the internet may be down with the grid: no alert, only a failed need
    @Test
    void should_not_alert_a_refresh_that_got_no_answer() {
        when(repository.find()).thenReturn(Mono.empty());
        when(client.refresh(SECRET)).thenReturn(Mono.error(new ElectroluxException(Kind.FAILED, "did not answer")));

        tokens.accessToken().as(StepVerifier::create).expectError(ElectroluxException.class).verify();

        verify(publisher, never()).publishAlert(anyString());
    }

    //a published alert that fails or hangs never fails more than the refresh
    @Test
    void should_swallow_an_alert_that_was_not_published() {
        when(repository.find()).thenReturn(Mono.empty());
        when(client.refresh(SECRET)).thenReturn(Mono.error(REFUSED));
        when(publisher.publishAlert(anyString())).thenReturn(Mono.error(new IllegalStateException("broker down")));

        tokens.accessToken().as(StepVerifier::create).expectErrorMatches(failure -> failure == REFUSED).verify();
    }

    //once a day, so that the refresh token does not lapse between outages
    @Test
    void should_refresh_the_pair_once_a_day() {
        when(repository.find()).thenReturn(Mono.just(stored(Duration.ofHours(12))));
        when(client.refresh("refresh-1")).thenReturn(Mono.just(SECOND));

        tokens.keepAlive().as(StepVerifier::create).verifyComplete();
        verify(client, never()).refresh(anyString());

        clock.moveBy(Duration.ofDays(1));
        tokens.keepAlive().as(StepVerifier::create).verifyComplete();

        verify(client, times(1)).refresh("refresh-1");
        assertThat(tokens.current().pair().refreshToken()).isEqualTo("refresh-2");
    }

    @Test
    void should_take_the_first_pair_with_the_keeper_while_nothing_is_stored() {
        when(repository.find()).thenReturn(Mono.empty());
        when(client.refresh(SECRET)).thenReturn(Mono.just(SECOND));

        tokens.keepAlive().as(StepVerifier::create).verifyComplete();

        assertThat(tokens.current().stored()).isTrue();
    }

    //the pass of the keeper is bounded below its delay of an hour
    @Test
    void should_bound_the_keeper() {
        when(repository.find()).thenReturn(Mono.never());

        StepVerifier.withVirtualTime(tokens::keep)
            .expectSubscription()
            .expectNoEvent(ElectroluxTokens.KEEP_LIMIT.minusSeconds(1))
            .thenAwait(Duration.ofSeconds(1))
            .verifyComplete();
    }

    //a failure of the keeper is a WARN, tried again in an hour - never an error out of the scheduled pass
    @Test
    void should_swallow_a_failure_of_the_keeper() {
        when(repository.find()).thenReturn(Mono.error(new IllegalStateException("database down")));

        tokens.keepAlive().as(StepVerifier::create).verifyComplete();
    }
}
