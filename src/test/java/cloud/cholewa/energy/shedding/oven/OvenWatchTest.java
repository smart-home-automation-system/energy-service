package cloud.cholewa.energy.shedding.oven;

import cloud.cholewa.energy.shedding.LoadSheddingWatch;
import cloud.cholewa.energy.shedding.Shedding;
import cloud.cholewa.energy.shedding.oven.ElectroluxException.Kind;
import cloud.cholewa.energy.shedding.oven.OvenReading.State;
import cloud.cholewa.energy.solax.SolaxSamples;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

//the oven read during the load shedding (HAS-563): only while it is on, a 401 renewed and read once more, a 429 skipping
//the pass, any other failure the oven unknown
class OvenWatchTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final LocalDateTime SINCE = LocalDateTime.of(2026, 11, 30, 12, 0);

    private final SolaxSamples.MovableClock clock = new SolaxSamples.MovableClock();
    private final LoadSheddingWatch loadSheddingWatch = mock(LoadSheddingWatch.class);
    private final ElectroluxTokens tokens = mock(ElectroluxTokens.class);
    private final ElectroluxClient client = mock(ElectroluxClient.class);
    private final OvenWatch watch = new OvenWatch(loadSheddingWatch, tokens, client, clock);

    @BeforeEach
    void setUp() {
        when(loadSheddingWatch.current()).thenReturn(Optional.of(new Shedding(true, SINCE, null)));
        when(tokens.accessToken()).thenReturn(Mono.just("access-1"));
    }

    private static JsonNode state(final String applianceState) {
        return JSON.readTree(ElectroluxClientTest.STATE.formatted(applianceState));
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    @Test
    void should_read_the_oven_while_the_load_shedding_is_on() {
        when(client.state("access-1")).thenReturn(Mono.just(state("RUNNING")));

        watch.pass().as(StepVerifier::create).verifyComplete();

        assertThat(watch.current()).contains(new OvenReading(State.WORKING, now()));
    }

    @Test
    void should_not_call_the_cloud_while_the_load_shedding_is_off_or_not_known() {
        when(loadSheddingWatch.current()).thenReturn(Optional.of(new Shedding(false, null, null)), Optional.empty());

        watch.pass().as(StepVerifier::create).verifyComplete();
        watch.pass().as(StepVerifier::create).verifyComplete();

        verifyNoInteractions(tokens, client);
        assertThat(watch.current()).isEmpty();
    }

    @Test
    void should_read_once_more_with_a_new_access_token_after_a_401() {
        when(client.state("access-1")).thenReturn(Mono.error(new ElectroluxException(Kind.UNAUTHORIZED, "401")));
        when(tokens.renewed()).thenReturn(Mono.just("access-2"));
        when(client.state("access-2")).thenReturn(Mono.just(state("READY_TO_START")));

        watch.pass().as(StepVerifier::create).verifyComplete();

        assertThat(watch.current()).contains(new OvenReading(State.IDLE, now()));
    }

    //the quota used up: the pass skipped, the last reading kept
    @Test
    void should_skip_the_pass_on_a_429_and_keep_the_last_reading() {
        when(client.state("access-1")).thenReturn(Mono.just(state("RUNNING")),
            Mono.error(new ElectroluxException(Kind.TOO_MANY, "429")));
        watch.pass().as(StepVerifier::create).verifyComplete();
        final LocalDateTime first = now();

        clock.moveBy(Duration.ofMinutes(1));
        watch.pass().as(StepVerifier::create).verifyComplete();

        assertThat(watch.current()).contains(new OvenReading(State.WORKING, first));
    }

    //never read as idle: a failed call, a token that could not be taken, a second 401
    @Test
    void should_take_a_failed_read_as_unknown() {
        when(client.state("access-1")).thenReturn(Mono.just(state("RUNNING")),
            Mono.error(new ElectroluxException(Kind.FAILED, "HTTP 500")));
        watch.pass().as(StepVerifier::create).verifyComplete();

        clock.moveBy(Duration.ofMinutes(1));
        watch.pass().as(StepVerifier::create).verifyComplete();

        assertThat(watch.current()).contains(new OvenReading(State.UNKNOWN, now()));
    }

    @Test
    void should_take_a_token_that_could_not_be_taken_as_unknown() {
        when(tokens.accessToken()).thenReturn(Mono.error(new ElectroluxException(Kind.REFUSED, "refused")));

        watch.pass().as(StepVerifier::create).verifyComplete();

        assertThat(watch.current()).contains(new OvenReading(State.UNKNOWN, now()));
        verify(client, never()).state(anyString());
    }

    @Test
    void should_take_a_second_401_as_unknown() {
        when(client.state(anyString())).thenReturn(Mono.error(new ElectroluxException(Kind.UNAUTHORIZED, "401")));
        when(tokens.renewed()).thenReturn(Mono.just("access-2"));

        watch.pass().as(StepVerifier::create).verifyComplete();

        assertThat(watch.current()).contains(new OvenReading(State.UNKNOWN, now()));
    }

    //the reading stays after the end of its episode, and is left out once another one started until the oven is read in it
    @Test
    void should_keep_the_reading_to_its_episode() {
        when(client.state("access-1")).thenReturn(Mono.just(state("RUNNING")), Mono.just(state("OFF")));
        watch.pass().as(StepVerifier::create).verifyComplete();
        final OvenReading first = new OvenReading(State.WORKING, now());

        when(loadSheddingWatch.current()).thenReturn(Optional.of(new Shedding(false, null, null)));
        assertThat(watch.current()).contains(first);

        final LocalDateTime next = SINCE.plusDays(1);
        when(loadSheddingWatch.current()).thenReturn(Optional.of(new Shedding(true, next, null)));
        assertThat(watch.current()).isEmpty();

        clock.moveBy(Duration.ofMinutes(1));
        watch.pass().as(StepVerifier::create).verifyComplete();
        assertThat(watch.current()).contains(new OvenReading(State.IDLE, now()));
    }

    //the pass is bounded below its delay of a minute
    @Test
    void should_bound_the_pass_below_its_delay() {
        assertThat(Duration.ofMinutes(1)).isGreaterThan(OvenWatch.LIMIT);
        when(client.state("access-1")).thenReturn(Mono.never());

        StepVerifier.withVirtualTime(watch::watch)
            .expectSubscription()
            .expectNoEvent(OvenWatch.LIMIT.minusSeconds(1))
            .thenAwait(Duration.ofSeconds(1))
            .verifyComplete();
    }
}
