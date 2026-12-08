package cloud.cholewa.energy.shedding.plug;

import cloud.cholewa.energy.database.SheddingPlugCommandEntity;
import cloud.cholewa.energy.database.SheddingPlugCommandRepository;
import cloud.cholewa.energy.database.SheddingPlugEntity;
import cloud.cholewa.energy.database.SheddingPlugRepository;
import cloud.cholewa.energy.shedding.LoadSheddingWatch;
import cloud.cholewa.energy.shedding.Shedding;
import cloud.cholewa.energy.solax.SolaxSamples;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.io.IOException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

//the watch of the plugs (HAS-524): nothing before the load shedding and the stored states are known, the plugs cut and
//given back, a restart during an outage gives back what it cut, an off not confirmed never taken for off before, the
//states and the commands stored after - and tried again when the database did not take them
class SheddingPlugWatchTest {

    private static final SheddingPlug KETTLE = new SheddingPlug("KETTLE", "kettle", 2, SheddingPlug.Rule.AT_ONCE,
        null, null);
    private static final SheddingPlug WASHER = new SheddingPlug("WASHING MACHINE", "washer", 1,
        SheddingPlug.Rule.WHEN_IDLE, 5.0, Duration.ofMinutes(15));

    private final SolaxSamples.MovableClock clock = new SolaxSamples.MovableClock();
    private final PlugDriver driver = mock(PlugDriver.class);
    private final LoadSheddingWatch loadSheddingWatch = mock(LoadSheddingWatch.class);
    private final SheddingPlugRepository repository = mock(SheddingPlugRepository.class);
    private final SheddingPlugCommandRepository commands = mock(SheddingPlugCommandRepository.class);
    private final SheddingPlugWatch watch = new SheddingPlugWatch(
        new PlugsProperties(List.of(KETTLE, WASHER), Duration.ofMinutes(1)), driver, loadSheddingWatch, repository,
        commands, clock);

    @BeforeEach
    void setUp() {
        when(repository.findAll()).thenReturn(Flux.empty());
        when(repository.save(any())).thenReturn(Mono.empty());
        when(commands.save(any())).thenAnswer(call -> Mono.just(call.getArgument(0)));
        when(driver.set(any(), anyBoolean())).thenReturn(Mono.empty());
        reads(KETTLE, new PlugReading(true, 0.0));
        reads(WASHER, new PlugReading(true, 2000.0));
    }

    private void reads(final SheddingPlug plug, final PlugReading reading) {
        when(driver.read(plug)).thenReturn(Mono.just(reading));
    }

    private void shedding(final boolean active) {
        when(loadSheddingWatch.current()).thenReturn(Optional.of(active
            ? new Shedding(true, now(), null) : new Shedding(false, null, null)));
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    //the one Mono the scheduler subscribes to again for every run: nothing of a pass is frozen when it is built
    private Mono<Void> scheduled;

    private void pass() {
        if (scheduled == null) {
            scheduled = watch.watch();
        }
        scheduled.as(StepVerifier::create).verifyComplete();
        clock.moveBy(Duration.ofSeconds(30));
    }

    private PlugState state(final SheddingPlug plug) {
        return watch.plugs().orElseThrow().stream()
            .filter(view -> view.plug().equals(plug))
            .findFirst().orElseThrow().held().state();
    }

    @Test
    void should_do_nothing_before_the_load_shedding_is_known() {
        when(loadSheddingWatch.current()).thenReturn(Optional.empty());

        pass();

        verify(driver, never()).read(any());
        verify(repository, never()).findAll();
        assertThat(watch.plugs()).isEmpty();
    }

    @Test
    void should_decide_nothing_before_the_stored_states_were_read() {
        shedding(true);
        when(repository.findAll()).thenReturn(Flux.error(new IllegalStateException("database down")));

        pass();

        verify(driver, never()).read(any());
        assertThat(watch.plugs()).isEmpty();
    }

    //no outage: nothing read, nothing switched
    @Test
    void should_not_touch_the_plugs_while_it_is_off() {
        shedding(false);

        pass();

        verify(driver, never()).read(any());
        assertThat(state(KETTLE)).isEqualTo(PlugState.NONE);
    }

    @Test
    void should_cut_at_once_wait_for_the_idle_one_and_give_back_after_the_end() {
        shedding(true);
        pass();

        verify(driver).set(KETTLE, false);
        verify(driver, never()).set(eq(WASHER), anyBoolean());
        assertThat(state(KETTLE)).isEqualTo(PlugState.CUT);
        assertThat(state(WASHER)).isEqualTo(PlugState.WAITING);

        reads(KETTLE, new PlugReading(false, 0.0));
        reads(WASHER, new PlugReading(true, 1.0));
        pass();
        clock.moveBy(Duration.ofMinutes(15));
        pass();
        verify(driver).set(WASHER, false);
        assertThat(state(WASHER)).isEqualTo(PlugState.CUT);

        reads(WASHER, new PlugReading(false, 0.0));
        shedding(false);
        pass();

        verify(driver).set(KETTLE, true);
        verify(driver).set(WASHER, true);
        assertThat(state(KETTLE)).isEqualTo(PlugState.NONE);
        assertThat(state(WASHER)).isEqualTo(PlugState.NONE);

        final ArgumentCaptor<SheddingPlugCommandEntity> sent = ArgumentCaptor.forClass(SheddingPlugCommandEntity.class);
        verify(commands, times(4)).save(sent.capture());
        assertThat(sent.getAllValues()).extracting(SheddingPlugCommandEntity::plug, SheddingPlugCommandEntity::command,
                SheddingPlugCommandEntity::outcome)
            .containsExactly(
                tuple("KETTLE", "off", "taken"),
                tuple("WASHING MACHINE", "off", "taken"),
                tuple("KETTLE", "on", "taken"),
                tuple("WASHING MACHINE", "on", "taken"));
    }

    //HAS-525: the start of the episode once a whole pass decided its plugs, and the plugs given back after its end
    @Test
    void should_tell_the_episode_decided_and_the_plugs_given_back() {
        assertThat(watch.decidedSince()).isEmpty();
        final LocalDateTime since = now();
        shedding(true);
        pass();
        assertThat(watch.decidedSince()).contains(since);
        assertThat(watch.restoredSince(since)).isEmpty();

        reads(KETTLE, new PlugReading(false, 0.0));
        shedding(false);
        pass();

        assertThat(watch.decidedSince()).contains(since);
        assertThat(watch.restoredSince(since)).containsExactly("KETTLE");
        assertThat(watch.restoredSince(now())).isEmpty();
    }

    @Test
    void should_leave_a_plug_off_at_the_start_off_after_the_end() {
        reads(KETTLE, new PlugReading(false, 0.0));
        shedding(true);
        pass();
        assertThat(state(KETTLE)).isEqualTo(PlugState.OFF_BEFORE);

        shedding(false);
        pass();

        verify(driver, never()).set(eq(KETTLE), anyBoolean());
        assertThat(state(KETTLE)).isEqualTo(PlugState.NONE);
    }

    //HAS-568: a power loss of the house restarted a cut plug and it came back on by its power-on default - cut again,
    //still the service's to give back; one switched on by hand afterwards is left alone
    @Test
    void should_cut_again_a_cut_plug_that_came_back_on_by_its_own_power_on() {
        shedding(true);
        pass();
        assertThat(state(KETTLE)).isEqualTo(PlugState.CUT);

        reads(KETTLE, new PlugReading(true, 0.0, "init", null));
        pass();
        verify(driver, times(2)).set(KETTLE, false);
        assertThat(state(KETTLE)).isEqualTo(PlugState.CUT);

        reads(KETTLE, new PlugReading(true, 0.0, "button", null));
        pass();
        verify(driver, times(2)).set(KETTLE, false);
        assertThat(state(KETTLE)).isEqualTo(PlugState.BY_HAND);
    }

    //HAS-568: a plug off before that its own power loss switched on is switched off again and stays off before - never
    //given back after the end; its state is stored again, counted from that off
    @Test
    void should_switch_off_again_a_plug_off_before_after_its_own_power_on_and_leave_it_off() {
        reads(KETTLE, new PlugReading(false, 0.0));
        shedding(true);
        pass();
        assertThat(state(KETTLE)).isEqualTo(PlugState.OFF_BEFORE);

        reads(KETTLE, new PlugReading(true, 0.0, "init", null));
        pass();
        verify(driver).set(KETTLE, false);
        assertThat(state(KETTLE)).isEqualTo(PlugState.OFF_BEFORE);

        final ArgumentCaptor<SheddingPlugEntity> rows = ArgumentCaptor.forClass(SheddingPlugEntity.class);
        verify(repository, atLeastOnce()).save(rows.capture());
        assertThat(rows.getAllValues()).extracting(SheddingPlugEntity::name, SheddingPlugEntity::state)
            .containsSubsequence(tuple("KETTLE", "off before"), tuple("KETTLE", "off before"));

        reads(KETTLE, new PlugReading(false, 0.0, "HTTP_in", null));
        shedding(false);
        pass();
        verify(driver, never()).set(KETTLE, true);
        assertThat(state(KETTLE)).isEqualTo(PlugState.NONE);
    }

    //a restart during an outage: the plug it cut is still the service's, given back after the end
    @Test
    void should_give_back_after_a_restart_what_it_cut_before() {
        when(repository.findAll()).thenReturn(Flux.just(
            new SheddingPlugEntity("KETTLE", "cut", now().minusMinutes(20)),
            new SheddingPlugEntity("SOMETHING GONE", "cut", now().minusMinutes(20))));
        reads(KETTLE, new PlugReading(false, 0.0));
        shedding(false);

        pass();

        verify(driver).set(KETTLE, true);
        verify(driver, never()).read(WASHER);
        assertThat(state(KETTLE)).isEqualTo(PlugState.NONE);
    }

    //the off failed but was taken: the next read finds the plug off - cut, never off before
    @Test
    void should_take_an_off_not_confirmed_for_cut_when_the_plug_reads_off() {
        when(driver.set(KETTLE, false)).thenReturn(Mono.error(new IOException("timed out")));
        shedding(true);
        pass();
        assertThat(state(KETTLE)).isEqualTo(PlugState.CUTTING);

        reads(KETTLE, new PlugReading(false, 0.0));
        pass();

        assertThat(state(KETTLE)).isEqualTo(PlugState.CUT);
        verify(driver, times(1)).set(KETTLE, false);
        final ArgumentCaptor<SheddingPlugCommandEntity> sent = ArgumentCaptor.forClass(SheddingPlugCommandEntity.class);
        verify(commands, atLeastOnce()).save(sent.capture());
        assertThat(sent.getAllValues().getFirst().outcome()).isEqualTo("failed");
        assertThat(sent.getAllValues().getFirst().failure()).contains("timed out");
    }

    //a plug that does not answer is not reachable and tried with the next pass; the others go on
    @Test
    void should_go_on_with_the_others_when_a_plug_does_not_answer() {
        when(driver.read(WASHER)).thenReturn(Mono.error(new IOException("no route to host")));
        shedding(true);

        pass();

        verify(driver).set(KETTLE, false);
        final SheddingPlugWatch.PlugView washer = watch.plugs().orElseThrow().get(1);
        assertThat(washer.held().reachable()).isFalse();
        assertThat(washer.held().state()).isEqualTo(PlugState.NONE);
    }

    //the database down in an outage: the plugs are cut all the same, the rows stored once it takes them again
    @Test
    void should_cut_with_the_database_down_and_store_the_rows_later() {
        when(repository.save(any())).thenReturn(Mono.error(new IllegalStateException("database down")));
        shedding(true);
        pass();
        verify(driver).set(KETTLE, false);
        verify(commands, never()).save(any());

        when(repository.save(any())).thenReturn(Mono.empty());
        pass();

        final ArgumentCaptor<SheddingPlugEntity> rows = ArgumentCaptor.forClass(SheddingPlugEntity.class);
        verify(repository, atLeastOnce()).save(rows.capture());
        assertThat(rows.getAllValues()).extracting(SheddingPlugEntity::name, SheddingPlugEntity::state)
            .contains(tuple("KETTLE", "cut"),
                tuple("WASHING MACHINE", "waiting"));
        verify(commands, times(1)).save(any());
    }

    //a plug that hangs: the pass is cut off at its bound and the next one runs
    @Test
    void should_bound_the_pass() {
        when(driver.read(KETTLE)).thenReturn(Mono.never());
        shedding(true);

        StepVerifier.withVirtualTime(watch::watch)
            .expectSubscription()
            .expectNoEvent(SheddingPlugWatch.LIMIT.minusSeconds(1))
            .thenAwait(Duration.ofSeconds(1))
            .verifyComplete();
    }
}
